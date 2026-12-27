package com.h2xstudio.reader.web;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.util.Base64;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ServiceWorkerClient;
import android.webkit.ServiceWorkerController;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Thin native shell around the H2X Reader web app.
 *
 * What the shell adds on top of a plain browser:
 *  - it is listed in "Open with..." for PDFs, so a file tapped in Zalo opens straight in the reader
 *  - it serves those files to the page at https://HOST/__android_file/ID (the page fetches them)
 *  - it lets the page save / share files (WebView cannot download blob: links by itself)
 *  - file chooser, fullscreen (presentation mode) and the Back button
 *
 * The page talks to this class through window.H2XAndroid (see web/src/android.js). The bridge is
 * only meant for our own page: the shell never navigates to other sites (they open in the browser).
 */
public class MainActivity extends Activity {

    private static final String HOST = "h2x-reader-web.vercel.app";
    private static final String SITE = "https://" + HOST + "/";
    private static final String FILE_PATH = "/__android_file/";
    private static final int REQ_CHOOSER = 1;
    private static final int DARK_BG = 0xFF08090A;
    private static final int LIGHT_BG = 0xFFECEEF2;

    private FrameLayout root;
    private WebView web;

    private View customView;
    private WebChromeClient.CustomViewCallback customCb;
    private ValueCallback<Uri[]> chooserCb;

    private boolean lightTheme;
    private SharedPreferences prefs;

    /** Files handed over by other apps: id -> content Uri. */
    private final Map<String, Uri> files = new HashMap<>();
    /** Not yet picked up by the page: {id, name}. */
    private final List<String[]> pending = new ArrayList<>();
    /** Query string of h2xreader://auth?..., not yet picked up by the page. */
    private volatile String pendingAuth;

    // current save/share transfer (one at a time)
    private OutputStream saveOut;
    private Uri saveUri;
    private String saveName;
    private String saveMode;

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("h2x", MODE_PRIVATE);
        lightTheme = prefs.getBoolean("light", false);

        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        getWindow().setAttributes(lp);

        root = new FrameLayout(this);
        web = new WebView(this);
        root.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);

        // keep the page clear of the status bar, navigation bar, notch and keyboard
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int l, t, r, b;
            if (Build.VERSION.SDK_INT >= 30) {
                Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                l = i.left; t = i.top; r = i.right; b = i.bottom;
            } else {
                l = insets.getSystemWindowInsetLeft(); t = insets.getSystemWindowInsetTop();
                r = insets.getSystemWindowInsetRight(); b = insets.getSystemWindowInsetBottom();
            }
            web.setPadding(l, t, r, b);
            return insets;
        });
        applyTheme(lightTheme);
        setupWebView();

        // a recreated activity (after the system killed the process) must not re-open the old file
        boolean fresh = state == null && (getIntent().getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0;
        if (fresh) handleIntent(getIntent());
        web.loadUrl(SITE);
        root.requestApplyInsets();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
        // the page is already running: tell it there is a new file
        web.evaluateJavascript("window.h2xAndroidFile&&window.h2xAndroidFile()", null);
        web.evaluateJavascript("window.h2xAndroidAuth&&window.h2xAndroidAuth()", null);
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
    }

    @Override
    protected void onPause() {
        web.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        closeSave(false);
        if (chooserCb != null) { chooserCb.onReceiveValue(null); chooserCb = null; }
        root.removeAllViews();
        web.destroy();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (customView != null) {
            hideCustomView();
        } else if (web.canGoBack()) {
            web.goBack(); // the page keeps its own history (reader view, presentation, ...)
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == REQ_CHOOSER) {
            if (chooserCb != null) {
                chooserCb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
                chooserCb = null;
            }
            return;
        }
        super.onActivityResult(req, res, data);
    }

    // ---------------------------------------------------------------- web view

    private void setupWebView() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true); // localStorage + IndexedDB (the document library lives here)
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setUserAgentString(s.getUserAgentString() + " H2XReaderApp/1.0");
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            WebView.setWebContentsDebuggingEnabled(true); // chrome://inspect for debug builds
        }
        web.addJavascriptInterface(new Bridge(), "H2XAndroid");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                String scheme = u.getScheme();
                if ("https".equals(scheme) && HOST.equals(u.getHost())) return false;
                if ("https".equals(scheme) || "http".equals(scheme) || "mailto".equals(scheme)) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, u));
                    } catch (ActivityNotFoundException ignored) { }
                }
                return true; // never leave the app inside this WebView (also blocks blob:/data: navigations)
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                WebResourceResponse res = serveFile(r.getUrl());
                return res != null ? res : super.shouldInterceptRequest(v, r);
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                v.evaluateJavascript("window.h2xAndroidFile&&window.h2xAndroidFile()", null);
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (!r.isForMainFrame()) return;
                String html = "<meta name=viewport content='width=device-width,initial-scale=1'>"
                        + "<body style='margin:0;background:#08090a;color:#e8e9ec;font-family:sans-serif;display:flex;"
                        + "min-height:100vh;align-items:center;justify-content:center;text-align:center;padding:24px'>"
                        + "<div><h2>Chưa có mạng</h2><p>Lần mở đầu tiên cần kết nối Internet để tải ứng dụng.<br>"
                        + "Sau đó app dùng được cả khi không có mạng.</p>"
                        + "<p><a href='" + SITE + "' style='color:#7aa7ff;font-size:18px'>Thử lại</a></p></div></body>";
                v.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
            }
        });

        // the page's service worker may also ask for the shared file
        ServiceWorkerController.getInstance().setServiceWorkerClient(new ServiceWorkerClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebResourceRequest r) {
                return serveFile(r.getUrl());
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView w, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (chooserCb != null) chooserCb.onReceiveValue(null);
                chooserCb = cb;
                try {
                    startActivityForResult(params.createIntent(), REQ_CHOOSER);
                } catch (ActivityNotFoundException e) {
                    chooserCb = null;
                    return false;
                }
                return true;
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback cb) {
                if (customView != null) { cb.onCustomViewHidden(); return; }
                customView = view;
                customCb = cb;
                root.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                setSystemBarsHidden(true);
            }

            @Override
            public void onHideCustomView() {
                hideCustomView();
            }
        });
    }

    private void hideCustomView() {
        if (customView == null) return;
        root.removeView(customView);
        customView = null;
        if (customCb != null) { customCb.onCustomViewHidden(); customCb = null; }
        setSystemBarsHidden(false);
    }

    /** Serves https://HOST/__android_file/ID from the content Uri another app gave us. */
    private WebResourceResponse serveFile(Uri u) {
        if (u == null || !HOST.equals(u.getHost()) || u.getPath() == null || !u.getPath().startsWith(FILE_PATH)) return null;
        String id = u.getPath().substring(FILE_PATH.length());
        Uri src;
        synchronized (files) { src = files.get(id); }
        Map<String, String> headers = new HashMap<>();
        headers.put("Cache-Control", "no-store");
        headers.put("Access-Control-Allow-Origin", "*");
        if (src == null) return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", headers, new ByteArrayInputStream(new byte[0]));
        try {
            InputStream in = getContentResolver().openInputStream(src);
            if (in == null) throw new FileNotFoundException();
            return new WebResourceResponse("application/pdf", null, 200, "OK", headers, in);
        } catch (Exception e) {
            return new WebResourceResponse("text/plain", "UTF-8", 500, "Error", headers, new ByteArrayInputStream(new byte[0]));
        }
    }

    // ---------------------------------------------------------------- files from other apps

    @SuppressWarnings("deprecation")
    private void handleIntent(Intent in) {
        if (in == null) return;
        String action = in.getAction();
        Uri data = in.getData();
        if (data != null && "h2xreader".equals(data.getScheme())) { // back from the GHM sign-in page, not a file
            pendingAuth = data.getEncodedQuery();
            return;
        }
        List<Uri> uris = new ArrayList<>();
        if (Intent.ACTION_VIEW.equals(action) && in.getData() != null) {
            uris.add(in.getData());
        } else if (Intent.ACTION_SEND.equals(action)) {
            Uri u = in.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null) uris.add(u);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            ArrayList<Uri> l = in.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (l != null) uris.addAll(l);
        }
        if (uris.isEmpty() && in.getClipData() != null && !Intent.ACTION_MAIN.equals(action)) {
            ClipData cd = in.getClipData();
            for (int i = 0; i < cd.getItemCount(); i++) {
                if (cd.getItemAt(i).getUri() != null) uris.add(cd.getItemAt(i).getUri());
            }
        }
        for (Uri u : uris) {
            String id = UUID.randomUUID().toString();
            synchronized (files) { files.put(id, u); }
            synchronized (pending) { pending.add(new String[]{id, displayName(u)}); }
        }
    }

    private String displayName(Uri u) {
        String name = null;
        try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        } catch (Exception ignored) { }
        if (name == null || name.isEmpty()) name = u.getLastPathSegment();
        if (name == null || name.isEmpty()) name = "document";
        if (!name.toLowerCase(Locale.ROOT).endsWith(".pdf")) name += ".pdf";
        return name;
    }

    // ---------------------------------------------------------------- look & feel

    private void applyTheme(boolean light) {
        lightTheme = light;
        prefs.edit().putBoolean("light", light).apply();
        int bg = light ? LIGHT_BG : DARK_BG;
        root.setBackgroundColor(bg);
        web.setBackgroundColor(bg);
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                c.setSystemBarsAppearance(light ? mask : 0, mask);
            }
        } else {
            getWindow().setStatusBarColor(bg);
            getWindow().setNavigationBarColor(bg);
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
            if (light) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            getWindow().getDecorView().setSystemUiVisibility(flags);
        }
    }

    @SuppressWarnings("deprecation")
    private void setSystemBarsHidden(boolean hide) {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c == null) return;
            if (hide) {
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                c.hide(WindowInsets.Type.systemBars());
            } else {
                c.show(WindowInsets.Type.systemBars());
            }
        } else if (hide) {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        } else {
            applyTheme(lightTheme);
        }
    }

    // ---------------------------------------------------------------- save / share

    private void closeSave(boolean ok) {
        OutputStream o = saveOut;
        Uri u = saveUri;
        String name = saveName;
        String mode = saveMode;
        saveOut = null; saveUri = null; saveName = null; saveMode = null;
        if (o == null && u == null) return;
        try { if (o != null) o.close(); } catch (Exception ignored) { ok = false; }
        if (u == null) return;
        final boolean success = ok;
        if (success) {
            try {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.IS_PENDING, 0);
                getContentResolver().update(u, v, null, null);
            } catch (Exception ignored) { }
        } else {
            try { getContentResolver().delete(u, null, null); } catch (Exception ignored) { }
        }
        final Uri fu = u;
        final String fname = name;
        final String fmode = mode;
        runOnUiThread(() -> {
            if (!success) {
                Toast.makeText(this, "Không lưu được file", Toast.LENGTH_LONG).show();
                return;
            }
            if ("share".equals(fmode)) {
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("application/pdf");
                send.putExtra(Intent.EXTRA_STREAM, fu);
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(send, fname));
            } else {
                Toast.makeText(this, "Đã lưu vào Tải xuống/H2X Reader: " + fname, Toast.LENGTH_LONG).show();
            }
        });
    }

    // ---------------------------------------------------------------- the bridge (window.H2XAndroid)

    private class Bridge {
        @JavascriptInterface
        public String takeAuth() {
            String q = pendingAuth;
            pendingAuth = null;
            return q == null ? "" : q;
        }

        @JavascriptInterface
        public String takePending() {
            JSONArray arr = new JSONArray();
            synchronized (pending) {
                for (String[] p : pending) {
                    try {
                        JSONObject o = new JSONObject();
                        o.put("id", p[0]);
                        o.put("name", p[1]);
                        arr.put(o);
                    } catch (Exception ignored) { }
                }
                pending.clear();
            }
            return arr.toString();
        }

        @JavascriptInterface
        public boolean saveBegin(String name, String mime, String mode) {
            try {
                closeSave(false);
                String safe = (name == null || name.isEmpty() ? "document.pdf" : name).replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, safe);
                v.put(MediaStore.MediaColumns.MIME_TYPE, mime == null || mime.isEmpty() ? "application/octet-stream" : mime);
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/H2X Reader");
                v.put(MediaStore.MediaColumns.IS_PENDING, 1);
                Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (u == null) return false;
                OutputStream o = getContentResolver().openOutputStream(u);
                if (o == null) {
                    getContentResolver().delete(u, null, null);
                    return false;
                }
                saveUri = u; saveOut = o; saveName = safe; saveMode = mode;
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public boolean saveChunk(String base64) {
            try {
                if (saveOut == null) return false;
                saveOut.write(Base64.decode(base64, Base64.DEFAULT));
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public void saveEnd(boolean ok) {
            closeSave(ok);
        }

        @JavascriptInterface
        public void setTheme(String theme) {
            final boolean light = "light".equals(theme);
            runOnUiThread(() -> applyTheme(light));
        }
    }
}
