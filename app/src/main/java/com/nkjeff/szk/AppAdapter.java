package com.nkjeff.szk;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class AppAdapter extends BaseAdapter {
    public interface Listener {
        void onOpen(AppEntry entry);
    }

    private final LayoutInflater inflater;
    private final Listener listener;
    private final List<AppEntry> all = new ArrayList<>();
    private final List<AppEntry> visible = new ArrayList<>();
    private String query = "";

    AppAdapter(Context context, Listener listener) {
        inflater = LayoutInflater.from(context);
        this.listener = listener;
    }

    void setItems(List<AppEntry> items) {
        all.clear();
        all.addAll(items);
        filter(query);
    }

    void filter(String text) {
        query = text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
        visible.clear();
        for (AppEntry item : all) {
            if (query.isEmpty()
                    || item.label.toLowerCase(Locale.ROOT).contains(query)
                    || item.packageName.toLowerCase(Locale.ROOT).contains(query)) {
                visible.add(item);
            }
        }
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return visible.size();
    }

    @Override
    public AppEntry getItem(int position) {
        return visible.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        Holder holder;
        if (convertView == null) {
            convertView = inflater.inflate(R.layout.item_app, parent, false);
            holder = new Holder();
            holder.icon = convertView.findViewById(R.id.imgIcon);
            holder.name = convertView.findViewById(R.id.tvAppName);
            holder.pkg = convertView.findViewById(R.id.tvPackage);
            holder.open = convertView.findViewById(R.id.btnOpen);
            convertView.setTag(holder);
        } else {
            holder = (Holder) convertView.getTag();
        }

        AppEntry item = getItem(position);
        holder.icon.setImageDrawable(item.icon);
        holder.name.setText(item.label);
        String state = item.frozen ? " · 已冻结" : "";
        String kind = item.system ? " · 系统应用" : "";
        holder.pkg.setText(item.packageName + state + kind);
        holder.open.setText(item.frozen ? "解冻并打开" : "打开");
        holder.open.setOnClickListener(v -> listener.onOpen(item));
        return convertView;
    }

    private static final class Holder {
        ImageView icon;
        TextView name;
        TextView pkg;
        Button open;
    }
}
