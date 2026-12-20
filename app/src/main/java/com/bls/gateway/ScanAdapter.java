package com.bls.gateway;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 扫描结果适配器：显示 MAC / RSSI / 标注人员，点击可标注 */
public class ScanAdapter extends RecyclerView.Adapter<ScanAdapter.VH> {

    public interface OnItemClick {
        void onClick(MainActivity.ScanItem item);
    }

    private final List<MainActivity.ScanItem> items;
    private final OnItemClick click;

    ScanAdapter(List<MainActivity.ScanItem> items, OnItemClick click) {
        this.items = items;
        this.click = click;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext())
            .inflate(android.R.layout.simple_list_item_2, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int pos) {
        MainActivity.ScanItem item = items.get(pos);
        String person = item.personName != null ? item.personName : "未标注";
        String time = new SimpleDateFormat("HH:mm:ss", Locale.getDefault())
            .format(new Date(item.ts));
        h.text1.setText(item.mac + "  [" + item.rssi + "dBm]  " + person);
        h.text2.setText(item.name + " · " + time);
        h.itemView.setOnClickListener(v -> click.onClick(item));
    }

    @Override
    public int getItemCount() { return items.size(); }

    static class VH extends RecyclerView.ViewHolder {
        TextView text1, text2;
        VH(View v) {
            super(v);
            text1 = v.findViewById(android.R.id.text1);
            text2 = v.findViewById(android.R.id.text2);
        }
    }
}