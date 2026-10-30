package com.artifex.mupdf.viewer.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.PorterDuff;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.util.LruCache;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import com.artifex.mupdf.viewer.DocumentActivity;
import com.artifex.mupdf.viewer.H2XAuthUi;
import com.artifex.mupdf.viewer.H2XFonts;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class LibraryActivity extends Activity {
    private static final int FILE_REQUEST = 42;
    private static final String PREFS = "h2x_reader_library";
    private static final String KEY_RECENTS = "recent_documents";
    private static final int ACCENT = Color.rgb(255, 106, 0);
    private static final int MUTED = Color.rgb(155, 157, 163);
    private static final int TEXT = Color.rgb(245, 245, 245);
    private static final int ACCENT_TEXT = Color.rgb(255, 138, 61);
    private static final int CHIP_TEXT = Color.rgb(201, 203, 208);

    private final ArrayList<RecentDocument> allDocuments = new ArrayList<>();
    private final ArrayList<RecentDocument> visibleDocuments = new ArrayList<>();
    private DocumentAdapter adapter;
    private ListView documentList;
    private GridView documentGrid;
    private View emptyState;
    private EditText searchField;
    private TextView emptyTitle, emptySubtitle, homeTitle, homeCount, avatarButton;
    private TextView chipAll, chipRecent, chipFavorites;
    private ImageButton sortButton, viewToggle;
    private ImageView navLibraryIcon, navRecentIcon, navFavoritesIcon, navAccountIcon;
    private TextView navLibraryText, navRecentText, navFavoritesText, navAccountText;
    private View navLibraryPill, navRecentPill, navFavoritesPill, navAccountPill;
    private String filter = "all";
    private String sortMode = "recent";
    private boolean gridMode = false;
    private final ExecutorService thumbnailExecutor = Executors.newFixedThreadPool(2);
    private final LruCache<String, Bitmap> thumbnailCache = new LruCache<String, Bitmap>(16 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) {
            return value == null ? 0 : value.getByteCount() / 1024;
        }
    };

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.rgb(8, 9, 10));
        getWindow().setNavigationBarColor(Color.rgb(8, 9, 10));
        setContentView(R.layout.library_activity);

        documentList = findViewById(R.id.documentList);
        documentGrid = findViewById(R.id.documentGrid);
        emptyState = findViewById(R.id.emptyState);
        emptyTitle = findViewById(R.id.emptyTitle);
        emptySubtitle = findViewById(R.id.emptySubtitle);
        searchField = findViewById(R.id.searchField);
        navLibraryIcon = findViewById(R.id.navLibraryIcon);
        navRecentIcon = findViewById(R.id.navRecentIcon);
        navFavoritesIcon = findViewById(R.id.navFavoritesIcon);
        navAccountIcon = findViewById(R.id.navAccountIcon);
        navLibraryText = findViewById(R.id.navLibraryText);
        navRecentText = findViewById(R.id.navRecentText);
        navFavoritesText = findViewById(R.id.navFavoritesText);
        navAccountText = findViewById(R.id.navAccountText);
        navLibraryPill = findViewById(R.id.navLibraryPill);
        navRecentPill = findViewById(R.id.navRecentPill);
        navFavoritesPill = findViewById(R.id.navFavoritesPill);
        navAccountPill = findViewById(R.id.navAccountPill);
        homeTitle = findViewById(R.id.homeTitle);
        homeCount = findViewById(R.id.homeCount);
        avatarButton = findViewById(R.id.avatarButton);
        chipAll = findViewById(R.id.chipAll);
        chipRecent = findViewById(R.id.chipRecent);
        chipFavorites = findViewById(R.id.chipFavorites);
        sortButton = findViewById(R.id.sortButton);
        viewToggle = findViewById(R.id.viewToggle);

        adapter = new DocumentAdapter(this, visibleDocuments);
        documentList.setAdapter(adapter);
        documentGrid.setAdapter(adapter);
        documentList.setItemsCanFocus(false);

        findViewById(R.id.openButton).setOnClickListener(v -> pickDocument());
        findViewById(R.id.h2xLogoBadge).setOnClickListener(this::showMainMenu);
        avatarButton.setOnClickListener(v -> H2XAuthUi.showAccount(this));
        chipAll.setOnClickListener(v -> setFilter("all"));
        chipRecent.setOnClickListener(v -> setFilter("recent"));
        chipFavorites.setOnClickListener(v -> setFilter("favorites"));
        findViewById(R.id.searchButtonHome).setOnClickListener(v -> toggleSearch());
        sortButton.setOnClickListener(this::showSortMenu);
        viewToggle.setOnClickListener(v -> toggleViewMode());

        findViewById(R.id.navLibrary).setOnClickListener(v -> setFilter("all"));
        findViewById(R.id.navRecent).setOnClickListener(v -> setFilter("recent"));
        findViewById(R.id.navFavorites).setOnClickListener(v -> setFilter("favorites"));
        findViewById(R.id.navAccount).setOnClickListener(v -> H2XAuthUi.showAccount(this));

        // Typography: one family (Montserrat). Headline = Light, capitals, wide tracking.
        H2XFonts.apply(findViewById(android.R.id.content));
        H2XFonts.headline(homeTitle, 0.12f);

        searchField.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) { applyFilter(); }
            public void afterTextChanged(Editable s) {}
        });

        documentList.setOnItemClickListener((parent, view, position, id) -> { RecentDocument d = adapter.docAt(position); if (d != null) openDocument(d); });
        documentList.setOnItemLongClickListener((parent, view, position, id) -> {
            RecentDocument d = adapter.docAt(position);
            if (d == null) return false;
            showDocumentMenu(view, d);
            return true;
        });
        documentGrid.setOnItemClickListener((parent, view, position, id) -> { RecentDocument d = adapter.docAt(position); if (d != null) openDocument(d); });
        documentGrid.setOnItemLongClickListener((parent, view, position, id) -> {
            RecentDocument d = adapter.docAt(position);
            if (d == null) return false;
            showDocumentMenu(view, d);
            return true;
        });

        loadRecents();
        updateSelectedState();
    }

    @Override protected void onResume() {
        super.onResume();
        loadRecents();
    }

    private void toggleSearch() {
        boolean show = searchField.getVisibility() != View.VISIBLE;
        searchField.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            searchField.requestFocus();
        } else {
            searchField.setText("");
        }
    }

    private void showMainMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("Mở PDF");
        menu.getMenu().add("Xóa danh sách gần đây");
        menu.getMenu().add("Tài khoản GHM");
        menu.getMenu().add("Cài đặt");
        menu.getMenu().add("Giới thiệu H2X Reader");
        menu.setOnMenuItemClickListener(item -> {
            String title = item.getTitle().toString();
            if ("Tài khoản GHM".equals(title)) { H2XAuthUi.showAccount(this); return true; }
            if ("Cài đặt".equals(title)) { showSettings(); return true; }
            if ("Mở PDF".equals(title)) { pickDocument(); return true; }
            if ("Xóa danh sách gần đây".equals(title)) { confirmClearRecents(); return true; }
            if ("Giới thiệu H2X Reader".equals(title)) {
                new AlertDialog.Builder(this)
                        .setTitle("H2X Reader")
                        .setMessage("PDF Reader offline • MuPDF engine\nH2X Reader v0.3")
                        .setPositiveButton("OK", null)
                        .show();
                return true;
            }
            return false;
        });
        menu.show();
    }

    private void showDocumentMenu(View anchor, RecentDocument doc) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(doc.favorite ? "Bỏ yêu thích" : "Thêm vào yêu thích");
        menu.getMenu().add("Chia sẻ");
        menu.getMenu().add("Mở bằng ứng dụng khác");
        menu.getMenu().add("Xóa khỏi gần đây");
        menu.setOnMenuItemClickListener(item -> {
            String title = item.getTitle().toString();
            if (title.contains("yêu thích")) {
                toggleFavorite(doc);
                return true;
            }
            if ("Chia sẻ".equals(title)) { shareDocument(doc); return true; }
            if ("Mở bằng ứng dụng khác".equals(title)) { openDocumentExternally(doc); return true; }
            if ("Xóa khỏi gần đây".equals(title)) {
                removeDocument(doc);
                return true;
            }
            return false;
        });
        menu.show();
    }

    private void showSortMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("Gần đây nhất");
        menu.getMenu().add("Tên A → Z");
        menu.getMenu().add("Dung lượng lớn nhất");
        menu.setOnMenuItemClickListener(item -> {
            String title = item.getTitle().toString();
            if ("Tên A → Z".equals(title)) sortMode = "name";
            else if ("Dung lượng lớn nhất".equals(title)) sortMode = "size";
            else sortMode = "recent";
            updateSortLabel();
            applyFilter();
            return true;
        });
        menu.show();
    }

    private void updateSortLabel() {
        // Sorting is shown by the list itself now; the old text line is gone.
    }

    private void toggleViewMode() {
        gridMode = !gridMode;
        documentList.setVisibility(gridMode ? View.GONE : View.VISIBLE);
        documentGrid.setVisibility(gridMode ? View.VISIBLE : View.GONE);
        viewToggle.setImageResource(gridMode ? R.drawable.ic_list_h2x : R.drawable.ic_grid_h2x);
        adapter.rebuildRows();
        adapter.notifyDataSetChanged();
    }

    private void shareDocument(RecentDocument doc) {
        try {
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("application/pdf");
            share.putExtra(Intent.EXTRA_STREAM, Uri.parse(doc.uri));
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(share, "Chia sẻ PDF"));
        } catch (Exception e) {
            Toast.makeText(this, "Không thể chia sẻ tài liệu", Toast.LENGTH_SHORT).show();
        }
    }

    private void openDocumentExternally(RecentDocument doc) {
        try {
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(Uri.parse(doc.uri), "application/pdf");
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(view, "Mở bằng ứng dụng khác"));
        } catch (Exception e) {
            Toast.makeText(this, "Không tìm thấy ứng dụng phù hợp", Toast.LENGTH_SHORT).show();
        }
    }

    private void showSettings() {
        new AlertDialog.Builder(this)
                .setTitle("Cài đặt")
                .setItems(new String[]{"Tài khoản GHM", "Giao diện: Tối", "Engine: MuPDF", "Phiên bản: H2X Reader v0.3"}, (d, which) -> {
                    if (which == 0) H2XAuthUi.showAccount(this);
                })
                .setPositiveButton("Đóng", null)
                .show();
    }

    private void confirmClearRecents() {
        new AlertDialog.Builder(this)
                .setTitle("Xóa danh sách gần đây?")
                .setMessage("File PDF trên thiết bị sẽ không bị xóa.")
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Xóa", (d, w) -> {
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(KEY_RECENTS).apply();
                    loadRecents();
                }).show();
    }

    private void pickDocument() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/pdf");
        startActivityForResult(intent, FILE_REQUEST);
    }

    @Override public void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == FILE_REQUEST && result == Activity.RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try {
                int flags = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                getContentResolver().takePersistableUriPermission(uri, flags);
            } catch (Exception ignored) {}
            RecentDocument doc = rememberDocument(uri, data.getType());
            openDocument(doc);
        }
    }

    private RecentDocument rememberDocument(Uri uri, String mime) {
        String name = queryDisplayName(uri);
        if (name == null || name.trim().isEmpty()) name = uri.getLastPathSegment() == null ? "Document.pdf" : uri.getLastPathSegment();
        RecentDocument doc = new RecentDocument(uri.toString(), name, mime == null ? "application/pdf" : mime, System.currentTimeMillis(), false, querySize(uri));
        for (RecentDocument old : allDocuments) if (old.uri.equals(doc.uri)) doc.favorite = old.favorite;
        saveDocument(doc);
        loadRecents();
        return doc;
    }

    private void openDocument(RecentDocument doc) {
        try {
            Uri uri = Uri.parse(doc.uri);
            // Verify that the persisted SAF Uri is still readable before launching.
            // This also gives a friendly error instead of a blank viewer if Android revoked access.
            if ("content".equalsIgnoreCase(uri.getScheme())) {
                ParcelFileDescriptor probe = null;
                try {
                    probe = getContentResolver().openFileDescriptor(uri, "r");
                    if (probe == null) throw new Exception("Cannot open document");
                } finally {
                    if (probe != null) try { probe.close(); } catch (Exception ignored) {}
                }
            }
            doc.lastOpened = System.currentTimeMillis();
            saveDocument(doc);
            Intent intent = new Intent(this, DocumentActivity.class);
            intent.setAction(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, doc.mime == null ? "application/pdf" : doc.mime);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "Không thể mở file. Hãy chọn lại file PDF để cấp quyền truy cập.", Toast.LENGTH_LONG).show();
        }
    }

    private String queryDisplayName(Uri uri) {
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (cursor != null && cursor.moveToFirst()) return cursor.getString(0);
        } catch (Exception ignored) {}
        finally { if (cursor != null) cursor.close(); }
        return null;
    }

    private long querySize(Uri uri) {
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(uri, new String[]{OpenableColumns.SIZE}, null, null, null);
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getLong(0);
        } catch (Exception ignored) {}
        finally { if (cursor != null) cursor.close(); }
        return -1L;
    }

    private void setFilter(String value) {
        filter = value;
        updateSelectedState();
        applyFilter();
    }

    private void updateSelectedState() {
        boolean library = "all".equals(filter);
        boolean recent = "recent".equals(filter);
        boolean favorites = "favorites".equals(filter);
        tintNav(navLibraryPill, navLibraryIcon, navLibraryText, library);
        tintNav(navRecentPill, navRecentIcon, navRecentText, recent);
        tintNav(navFavoritesPill, navFavoritesIcon, navFavoritesText, favorites);
        tintNav(navAccountPill, navAccountIcon, navAccountText, false);
        styleChip(chipAll, library);
        styleChip(chipRecent, recent);
        styleChip(chipFavorites, favorites);
        if (homeTitle != null) homeTitle.setText(library ? "Thư viện" : recent ? "Gần đây" : "Yêu thích");
    }

    private void styleChip(TextView chip, boolean selected) {
        chip.setBackgroundResource(selected ? R.drawable.chip_on : R.drawable.chip_off);
        chip.setTextColor(selected ? ACCENT_TEXT : CHIP_TEXT);
        chip.setTypeface(selected ? H2XFonts.medium(this) : H2XFonts.regular(this));
    }

    private void tintNav(View pill, ImageView icon, TextView label, boolean selected) {
        int color = selected ? ACCENT_TEXT : MUTED;
        icon.setColorFilter(color, PorterDuff.Mode.SRC_IN);
        icon.setAlpha(1f);
        pill.setBackgroundResource(selected ? R.drawable.nav_pill : 0);
        label.setTextColor(color);
        label.setTypeface(selected ? H2XFonts.semiBold(this) : H2XFonts.regular(this));
    }

    private void loadRecents() {
        allDocuments.clear();
        Set<String> rows = getSharedPreferences(PREFS, MODE_PRIVATE).getStringSet(KEY_RECENTS, new HashSet<>());
        for (String row : rows) {
            RecentDocument d = RecentDocument.decode(row);
            if (d != null) {
                if (d.size < 0) d.size = querySize(Uri.parse(d.uri));
                allDocuments.add(d);
            }
        }
        applyFilter();
    }

    private void applyFilter() {
        visibleDocuments.clear();
        String q = searchField == null ? "" : searchField.getText().toString().trim().toLowerCase(Locale.ROOT);
        for (RecentDocument d : allDocuments) {
            boolean include = true;
            if ("favorites".equals(filter)) include = d.favorite;
            if (include && !q.isEmpty()) include = d.name.toLowerCase(Locale.ROOT).contains(q);
            if (include) visibleDocuments.add(d);
        }
        if ("name".equals(sortMode)) {
            Collections.sort(visibleDocuments, (a, b) -> a.name.compareToIgnoreCase(b.name));
        } else if ("size".equals(sortMode)) {
            Collections.sort(visibleDocuments, (a, b) -> Long.compare(b.size, a.size));
        } else {
            Collections.sort(visibleDocuments, (a, b) -> Long.compare(b.lastOpened, a.lastOpened));
        }
        if (adapter != null) {
            adapter.rebuildRows();
            adapter.notifyDataSetChanged();
        }
        if (homeCount != null) homeCount.setText(visibleDocuments.size() + " tài liệu");
        boolean empty = visibleDocuments.isEmpty();
        if (emptyState != null) emptyState.setVisibility(empty ? View.VISIBLE : View.GONE);
        if (empty) updateEmptyCopy();
    }

    private void updateEmptyCopy() {
        if ("favorites".equals(filter)) {
            emptyTitle.setText("Chưa có tài liệu yêu thích");
            emptySubtitle.setText("Nhấn ☆ cạnh tài liệu để thêm vào yêu thích.");
        } else if ("recent".equals(filter)) {
            emptyTitle.setText("Chưa có tài liệu gần đây");
            emptySubtitle.setText("Mở một file PDF để bắt đầu.");
        } else {
            emptyTitle.setText("Thư viện đang trống");
            emptySubtitle.setText("Nhấn “Mở PDF” để thêm tài liệu.");
        }
    }

    private void saveDocument(RecentDocument doc) {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        Set<String> old = new HashSet<>(prefs.getStringSet(KEY_RECENTS, new HashSet<>()));
        Set<String> next = new HashSet<>();
        for (String row : old) {
            RecentDocument d = RecentDocument.decode(row);
            if (d != null && !d.uri.equals(doc.uri)) next.add(row);
        }
        next.add(doc.encode());
        prefs.edit().putStringSet(KEY_RECENTS, next).apply();
    }

    private void removeDocument(RecentDocument doc) {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        Set<String> rows = new HashSet<>(prefs.getStringSet(KEY_RECENTS, new HashSet<>()));
        Set<String> next = new HashSet<>();
        for (String row : rows) {
            RecentDocument d = RecentDocument.decode(row);
            if (d != null && !d.uri.equals(doc.uri)) next.add(row);
        }
        prefs.edit().putStringSet(KEY_RECENTS, next).apply();
        loadRecents();
    }

    private void toggleFavorite(RecentDocument doc) {
        doc.favorite = !doc.favorite;
        saveDocument(doc);
        loadRecents();
    }

    private static class RecentDocument {
        String uri, name, mime; long lastOpened; boolean favorite; long size;
        RecentDocument(String uri, String name, String mime, long lastOpened, boolean favorite, long size) {
            this.uri=uri; this.name=name; this.mime=mime; this.lastOpened=lastOpened; this.favorite=favorite; this.size=size;
        }
        String encode() {
            return Uri.encode(uri) + "|" + Uri.encode(name) + "|" + Uri.encode(mime) + "|" + lastOpened + "|" + (favorite ? "1" : "0") + "|" + size;
        }
        static RecentDocument decode(String s) {
            try {
                String[] p=s.split("\\|", -1);
                if (p.length<5) return null;
                long size = p.length >= 6 ? Long.parseLong(p[5]) : -1L;
                return new RecentDocument(Uri.decode(p[0]), Uri.decode(p[1]), Uri.decode(p[2]), Long.parseLong(p[3]), "1".equals(p[4]), size);
            } catch(Exception e) { return null; }
        }
    }

    private String formatSize(long bytes) {
        if (bytes <= 0) return "";
        double mb = bytes / (1024.0 * 1024.0);
        if (mb >= 1.0) return String.format(Locale.getDefault(), "%.1f MB", mb);
        double kb = bytes / 1024.0;
        return String.format(Locale.getDefault(), "%.0f KB", kb);
    }

    private class DocumentAdapter extends BaseAdapter {
        private final LayoutInflater inflater;
        private final ArrayList<RecentDocument> data;
        // Rows are either a RecentDocument or a String (a date heading such as "HÔM NAY").
        private final ArrayList<Object> rows = new ArrayList<>();
        DocumentAdapter(Context c, ArrayList<RecentDocument> data) { inflater=LayoutInflater.from(c); this.data=data; rebuildRows(); }

        void rebuildRows() {
            rows.clear();
            boolean grouped = !gridMode && "recent".equals(sortMode);
            String last = null;
            for (RecentDocument d : data) {
                if (grouped) {
                    String label = dayLabel(d.lastOpened);
                    if (!label.equals(last)) { rows.add(label); last = label; }
                }
                rows.add(d);
            }
        }

        RecentDocument docAt(int position) {
            if (position < 0 || position >= rows.size()) return null;
            Object o = rows.get(position);
            return o instanceof RecentDocument ? (RecentDocument) o : null;
        }

        public int getCount(){ return rows.size(); }
        public Object getItem(int p){ return rows.get(p); }
        public long getItemId(int p){ return p; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int position) { return docAt(position) != null; }

        public View getView(int position, View convertView, ViewGroup parent) {
            Object item = rows.get(position);
            if (item instanceof String) {
                TextView header = (TextView) inflater.inflate(R.layout.item_section_header, parent, false);
                header.setText((String) item);
                H2XFonts.apply(header);
                return header;
            }
            // The same adapter is attached to both ListView and GridView. Always inflate the
            // correct row type so a recycled grid row can never become a broken list row.
            View v = inflater.inflate(gridMode ? R.layout.item_grid_document : R.layout.item_recent_document, parent, false);
            TextView title=v.findViewById(R.id.docTitle), meta=v.findViewById(R.id.docMeta), star=v.findViewById(R.id.docFavorite);
            RecentDocument d=(RecentDocument) item;
            title.setText(d.name);
            String sizeText = d.size > 0 ? formatSize(d.size) + "  •  " : "";
            meta.setText((gridMode ? "PDF  •  " : "") + sizeText + whenLabel(d.lastOpened));
            star.setText(d.favorite ? "★" : "☆");
            star.setTextColor(d.favorite ? ACCENT : MUTED);
            star.setFocusable(false);
            star.setOnClickListener(x -> toggleFavorite(d));
            H2XFonts.apply(v);
            View box = v.findViewById(R.id.docThumbBox);
            if (box != null) box.setClipToOutline(true);

            // Explicit row click fixes ListView rows that previously lost clicks to the
            // favorite child view. Grid and List now use the exact same open path.
            v.setOnClickListener(x -> openDocument(d));
            v.setOnLongClickListener(x -> { showDocumentMenu(v, d); return true; });

            bindThumbnail(v, d);
            return v;
        }
    }

    private static boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }

    private String dayLabel(long millis) {
        Calendar now = Calendar.getInstance();
        Calendar then = Calendar.getInstance();
        then.setTimeInMillis(millis);
        if (sameDay(now, then)) return "HÔM NAY";
        now.add(Calendar.DAY_OF_YEAR, -1);
        if (sameDay(now, then)) return "HÔM QUA";
        return "CŨ HƠN";
    }

    private String whenLabel(long millis) {
        String label = dayLabel(millis);
        if ("CŨ HƠN".equals(label)) return new SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(new Date(millis));
        String time = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(millis));
        return "HÔM NAY".equals(label) ? time : "Hôm qua " + time;
    }

    private void bindThumbnail(View row, RecentDocument doc) {
        ImageView preview = row.findViewById(R.id.docPreview);
        TextView placeholder = row.findViewById(R.id.docPlaceholder);
        if (preview == null) return;
        preview.setTag(doc.uri);
        Bitmap cached = thumbnailCache.get(doc.uri);
        if (cached != null && !cached.isRecycled()) {
            preview.setImageBitmap(cached);
            preview.setVisibility(View.VISIBLE);
            if (placeholder != null) placeholder.setVisibility(View.GONE);
            return;
        }
        preview.setImageDrawable(null);
        preview.setVisibility(View.INVISIBLE);
        if (placeholder != null) placeholder.setVisibility(View.VISIBLE);
        thumbnailExecutor.execute(() -> {
            Bitmap bmp = renderFirstPageThumbnail(Uri.parse(doc.uri));
            if (bmp == null) return;
            thumbnailCache.put(doc.uri, bmp);
            runOnUiThread(() -> {
                Object tag = preview.getTag();
                if (tag != null && doc.uri.equals(tag.toString())) {
                    preview.setImageBitmap(bmp);
                    preview.setVisibility(View.VISIBLE);
                    if (placeholder != null) placeholder.setVisibility(View.GONE);
                }
            });
        });
    }

    private Bitmap renderFirstPageThumbnail(Uri uri) {
        ParcelFileDescriptor fd = null;
        PdfRenderer renderer = null;
        PdfRenderer.Page page = null;
        try {
            fd = getContentResolver().openFileDescriptor(uri, "r");
            if (fd == null) return null;
            renderer = new PdfRenderer(fd);
            if (renderer.getPageCount() <= 0) return null;
            page = renderer.openPage(0);
            int width = 420;
            int height = Math.max(120, Math.round(width * (page.getHeight() / (float)Math.max(1, page.getWidth()))));
            height = Math.min(height, 560);
            Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(Color.WHITE);
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            return bitmap;
        } catch (Exception ignored) {
            return null; // Password protected/unsupported files keep the PDF placeholder.
        } finally {
            if (page != null) try { page.close(); } catch (Exception ignored) {}
            if (renderer != null) try { renderer.close(); } catch (Exception ignored) {}
            if (fd != null) try { fd.close(); } catch (Exception ignored) {}
        }
    }

    @Override protected void onDestroy() {
        thumbnailExecutor.shutdownNow();
        super.onDestroy();
    }

}