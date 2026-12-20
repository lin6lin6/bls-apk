package com.bls.gateway;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;
import java.util.Map;

/** 已标注人员列表适配器 */
public class BindingAdapter extends RecyclerView.Adapter<BindingAdapter.VH> {

    private List<Map.Entry<String, String>> items;

    BindingAdapter(List<Map.Entry<String, String>> items) {
        this.items = items;
    }

    void updateData(List<Map.Entry<String, String>> newItems) {
        this.items = newItems;
        notifyDataSetChanged();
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
        Map.Entry<String, String> e = items.get(pos);
        h.text1.setText(e.getValue() + " ← " + e.getKey());
        h.text2.setText("已绑定");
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