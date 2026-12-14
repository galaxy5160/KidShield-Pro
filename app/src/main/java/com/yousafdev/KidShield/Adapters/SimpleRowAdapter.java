package com.yousafdev.KidShield.Adapters;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.yousafdev.KidShield.R;

import java.util.List;

public class SimpleRowAdapter extends RecyclerView.Adapter<SimpleRowAdapter.VH> {

    public static class RowItem {
        public final String id;
        public final String title;
        public final String subtitle;

        public RowItem(String id, String title, String subtitle) {
            this.id = id;
            this.title = title;
            this.subtitle = subtitle;
        }
    }

    public interface OnRowClickListener {
        void onRowClick(RowItem item);
    }

    private final List<RowItem> items;
    private final OnRowClickListener listener;

    public SimpleRowAdapter(List<RowItem> items, OnRowClickListener listener) {
        this.items = items;
        this.listener = listener;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_simple_row, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        RowItem item = items.get(position);
        holder.title.setText(item.title);
        holder.subtitle.setText(item.subtitle);
        holder.itemView.setOnClickListener(v -> {
            if (listener != null) listener.onRowClick(item);
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final TextView title, subtitle;

        VH(View itemView) {
            super(itemView);
            title = itemView.findViewById(R.id.textView_row_title);
            subtitle = itemView.findViewById(R.id.textView_row_subtitle);
        }
    }
}
