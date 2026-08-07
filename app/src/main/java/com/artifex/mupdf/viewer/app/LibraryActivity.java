package com.artifex.mupdf.viewer.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.artifex.mupdf.viewer.DocumentActivity;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public class LibraryActivity extends Activity {
    private static final int FILE_REQUEST = 42;
    private static final String PREFS = "h2x_reader_library";
    private static final String KEY_RECENTS = "recent_documents";

    private final ArrayList<RecentDocument> allDocuments = new ArrayList<>();
    private final ArrayList<RecentDocument> visibleDocuments = new ArrayList<>();
    private DocumentAdapter adapter;
    private ListView documentList;
    private View emptyState;
    private EditText searchField;
    private String filter = "all";

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.library_activity);

        documentList = findViewById(R.id.documentList);
        emptyState = findViewById(R.id.emptyState);
        searchField = findViewById(R.id.searchField);
        adapter = new DocumentAdapter(this, visibleDocuments);
        documentList.setAdapter(adapter);

        findViewById(R.id.openButton).setOnClickListener(v -> pickDocument());
        findViewById(R.id.menuButton).setOnClickListener(v -> Toast.makeText(this, "H2X Reader", Toast.LENGTH_SHORT).show());
        findViewById(R.id.searchButtonHome).setOnClickListener(v -> {
            searchField.setVisibility(searchField.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
            if (searchField.getVisibility() == View.VISIBLE) searchField.requestFocus();
        });

        findViewById(R.id.filterAll).setOnClickListener(v -> setFilter("all"));
        findViewById(R.id.filterPdf).setOnClickListener(v -> setFilter("pdf"));
        findViewById(R.id.filterFavorites).setOnClickListener(v -> setFilter("favorites"));
        findViewById(R.id.filterRecent).setOnClickListener(v -> setFilter("recent"));
        findViewById(R.id.navLibrary).setOnClickListener(v -> setFilter("all"));
        findViewById(R.id.navRecent).setOnClickListener(v -> setFilter("recent"));
        findViewById(R.id.navFavorites).setOnClickListener(v -> setFilter("favorites"));
        findViewById(R.id.navSettings).setOnClickListener(v -> Toast.makeText(this, "Cài đặt sẽ được mở rộng ở bản tiếp theo", Toast.LENGTH_SHORT).show());

        searchField.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) { applyFilter(); }
            public void afterTextChanged(Editable s) {}
        });

        documentList.setOnItemClickListener((parent, view, position, id) -> openDocument(visibleDocuments.get(position)));
        loadRecents();
    }

    @Override protected void onResume() {
        super.onResume();
        loadRecents();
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
        RecentDocument doc = new RecentDocument(uri.toString(), name, mime == null ? "application/pdf" : mime, System.currentTimeMillis(), false);
        for (RecentDocument old : allDocuments) if (old.uri.equals(doc.uri)) doc.favorite = old.favorite;
        saveDocument(doc);
        loadRecents();
        return doc;
    }

    private void openDocument(RecentDocument doc) {
        doc.lastOpened = System.currentTimeMillis();
        saveDocument(doc);
        Intent intent = new Intent(this, DocumentActivity.class);
        intent.setAction(Intent.ACTION_VIEW);
        intent.setDataAndType(Uri.parse(doc.uri), doc.mime);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(intent);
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

    private void setFilter(String value) {
        filter = value;
        applyFilter();
    }

    private void loadRecents() {
        allDocuments.clear();
        Set<String> rows = getSharedPreferences(PREFS, MODE_PRIVATE).getStringSet(KEY_RECENTS, new HashSet<>());
        for (String row : rows) {
            RecentDocument d = RecentDocument.decode(row);
            if (d != null) allDocuments.add(d);
        }
        Collections.sort(allDocuments, (a, b) -> Long.compare(b.lastOpened, a.lastOpened));
        applyFilter();
    }

    private void applyFilter() {
        visibleDocuments.clear();
        String q = searchField == null ? "" : searchField.getText().toString().trim().toLowerCase(Locale.ROOT);
        for (RecentDocument d : allDocuments) {
            boolean include = !"favorites".equals(filter) || d.favorite;
            if (include && !q.isEmpty()) include = d.name.toLowerCase(Locale.ROOT).contains(q);
            if (include) visibleDocuments.add(d);
        }
        if (adapter != null) adapter.notifyDataSetChanged();
        if (emptyState != null) emptyState.setVisibility(visibleDocuments.isEmpty() ? View.VISIBLE : View.GONE);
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

    private void toggleFavorite(RecentDocument doc) {
        doc.favorite = !doc.favorite;
        saveDocument(doc);
        loadRecents();
    }

    private static class RecentDocument {
        String uri, name, mime; long lastOpened; boolean favorite;
        RecentDocument(String uri, String name, String mime, long lastOpened, boolean favorite) { this.uri=uri; this.name=name; this.mime=mime; this.lastOpened=lastOpened; this.favorite=favorite; }
        String encode() { return Uri.encode(uri) + "|" + Uri.encode(name) + "|" + Uri.encode(mime) + "|" + lastOpened + "|" + (favorite ? "1" : "0"); }
        static RecentDocument decode(String s) {
            try { String[] p=s.split("\\|", -1); if (p.length<5) return null; return new RecentDocument(Uri.decode(p[0]), Uri.decode(p[1]), Uri.decode(p[2]), Long.parseLong(p[3]), "1".equals(p[4])); } catch(Exception e) { return null; }
        }
    }

    private class DocumentAdapter extends BaseAdapter {
        private final LayoutInflater inflater; private final ArrayList<RecentDocument> data;
        DocumentAdapter(Context c, ArrayList<RecentDocument> data) { inflater=LayoutInflater.from(c); this.data=data; }
        public int getCount(){ return data.size(); }
        public RecentDocument getItem(int p){ return data.get(p); }
        public long getItemId(int p){ return p; }
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView == null ? inflater.inflate(R.layout.item_recent_document, parent, false) : convertView;
            TextView title=v.findViewById(R.id.docTitle), meta=v.findViewById(R.id.docMeta), star=v.findViewById(R.id.docFavorite);
            RecentDocument d=getItem(position);
            title.setText(d.name);
            meta.setText(new SimpleDateFormat("dd/MM/yyyy  HH:mm", Locale.getDefault()).format(new Date(d.lastOpened)));
            star.setText(d.favorite ? "★" : "☆");
            star.setTextColor(d.favorite ? 0xFFFF6A00 : 0xFF9B9DA3);
            star.setOnClickListener(x -> toggleFavorite(d));
            return v;
        }
    }
}
