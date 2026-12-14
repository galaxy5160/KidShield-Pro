package com.yousafdev.KidShield.Adapters;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.yousafdev.KidShield.Models.AppUsageEntry;
import com.yousafdev.KidShield.R;

import java.util.List;

public class AppUsageAdapter extends RecyclerView.Adapter<AppUsageAdapter.VH> {

    public interface OnSetLimitListener {
        void onSetLimit(AppUsageEntry entry);
    }

    private final List<AppUsageEntry> list;
    private final OnSetLimitListener listener;

    public AppUsageAdapter(List<AppUsageEntry> list, OnSetLimitListener listener) {
        this.list = list;
        this.listener = listener;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_app_usage, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        AppUsageEntry entry = list.get(position);
        holder.appName.setText(entry.appName != null ? entry.appName : entry.packageName);
        String limitStr = entry.limitMinutes > 0 ? (entry.limitMinutes + " min") : "None";
        holder.details.setText("Used today: " + entry.usageMinutes + " min | Limit: " + limitStr);
        holder.limitBtn.setOnClickListener(v -> listener.onSetLimit(entry));
    }

    @Override
    public int getItemCount() {
        return list.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final TextView appName, details;
        final Button limitBtn;

        VH(View itemView) {
            super(itemView);
            appName = itemView.findViewById(R.id.textView_usage_app_name);
            details = itemView.findViewById(R.id.textView_usage_details);
            limitBtn = itemView.findViewById(R.id.button_set_app_limit);
        }
    }
}
