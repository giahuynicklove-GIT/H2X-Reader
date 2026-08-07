package com.artifex.mupdf.viewer;

import android.app.ListActivity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;
import android.view.ViewGroup;
import android.content.Context;

import java.io.Serializable;
import java.util.ArrayList;

public class OutlineActivity extends ListActivity {
    public static class Item implements Serializable {
        public String title; public int page;
        public Item(String title, int page) { this.title=title; this.page=page; }
        public String toString(){ return title; }
    }
    protected ArrayAdapter<Item> adapter;
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.rgb(8,9,10));
        getWindow().setNavigationBarColor(Color.rgb(8,9,10));
        getListView().setBackgroundColor(Color.rgb(8,9,10));
        getListView().setDividerHeight(1);
        adapter = new ArrayAdapter<Item>(this, android.R.layout.simple_list_item_1) {
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                tv.setTextColor(Color.rgb(245,245,245));
                tv.setTextSize(15);
                tv.setPadding(24,20,24,20);
                tv.setBackgroundColor(Color.rgb(17,18,20));
                return tv;
            }
        };
        setListAdapter(adapter);
        int idx=getIntent().getIntExtra("PALLETBUNDLE",-1); Bundle bundle=Pallet.receiveBundle(idx);
        if(bundle!=null){ int currentPage=bundle.getInt("POSITION"); ArrayList<Item> outline=(ArrayList<Item>)bundle.getSerializable("OUTLINE"); int found=-1; for(int i=0;i<outline.size();++i){ Item item=outline.get(i); if(found<0&&item.page>=currentPage) found=i; adapter.add(item);} if(found>=0)setSelection(found); }
    }
    protected void onListItemClick(ListView l, View v, int position, long id){ Item item=adapter.getItem(position); setResult(RESULT_FIRST_USER+item.page); finish(); }
}
