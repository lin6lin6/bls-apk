package com.bls.gateway;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

public class ScanAdapter extends RecyclerView.Adapter<ScanAdapter.ViewHolder> {

    public static class ScanResult {
        public String mac;       // 稳定标识（广播包提取）
        public String fingerprint; // 短指纹（8位hex）
        public String rawMac;    // 原始MAC（随机，仅参考）
        public String name;
        public int rssi;
        public String personName; // 标注的人员名，null=未标注
        public boolean payloadChanged; // 载荷是否变化
    }

    private final List<ScanResult> results = new ArrayList<>();
    private final OnItemClickListener listener;
    private int sortMode = 0; // 0=RSSI降序 1=RSSI升序 2=名称A-Z 3=名称Z-A

    public interface OnItemClickListener {
        void onItemClick(ScanResult result, int position);
    }

    public ScanAdapter(OnItemClickListener listener) {
        this.listener = listener;
    }

    public void setSortMode(int mode) {
        this.sortMode = mode;
        notifyDataSetChanged();
    }

    public void updateResults(List<ScanResult> newResults) {
        results.clear();
        results.addAll(newResults);
        sortResults();
        notifyDataSetChanged();
    }

    public void updateLabel(String mac, String personName) {
        for (int i = 0; i < results.size(); i++) {
            if (results.get(i).mac.equals(mac)) {
                results.get(i).personName = personName;
                notifyItemChanged(i);
                return;
            }
        }
    }

    private void sortResults() {
        switch (sortMode) {
            case 0: // RSSI 降序
                results.sort((a, b) -> Integer.compare(b.rssi, a.rssi));
                break;
            case 1: // RSSI 升序
                results.sort((a, b) -> Integer.compare(a.rssi, b.rssi));
                break;
            case 2: // 名称 A-Z
                results.sort((a, b) -> {
                    String na = a.name != null ? a.name : "未知设备";
                    String nb = b.name != null ? b.name : "未知设备";
                    return na.compareToIgnoreCase(nb);
                });
                break;
            case 3: // 名称 Z-A
                results.sort((a, b) -> {
                    String na = a.name != null ? a.name : "未知设备";
                    String nb = b.name != null ? b.name : "未知设备";
                    return nb.compareToIgnoreCase(na);
                });
                break;
        }
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
            .inflate(R.layout.item_scan_result, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        ScanResult r = results.get(position);
        holder.tvName.setText(r.name != null && !r.name.isEmpty() ? r.name : "未知设备");
        // 显示稳定标识 + 指纹，原始MAC作为次要信息
        String macText = r.mac;
        if (r.fingerprint != null && !r.fingerprint.isEmpty()) {
            macText += "  [fp:" + r.fingerprint + "]";
        }
        if (r.rawMac != null && !r.rawMac.isEmpty() && !r.rawMac.equals(r.mac)) {
            macText += "  (raw: " + r.rawMac + ")";
        }
        holder.tvMac.setText(macText);
        holder.tvRssi.setText(r.rssi + " dBm");
        // 载荷变化标记
        if (r.payloadChanged) {
            holder.tvMac.append("  ⚠️载荷变");
            holder.tvMac.setTextColor(0xFFE65100); // 深橙色提示
        } else {
            holder.tvMac.setTextColor(0xFF999999);
        }

        if (r.personName != null && !r.personName.isEmpty()) {
            holder.tvLabel.setVisibility(View.VISIBLE);
            holder.tvLabel.setText(r.personName);
        } else {
            holder.tvLabel.setVisibility(View.GONE);
        }

        holder.itemView.setOnClickListener(v -> listener.onItemClick(r, position));
    }

    @Override
    public int getItemCount() {
        return results.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        TextView tvName, tvMac, tvRssi, tvLabel;
        ViewHolder(View v) {
            super(v);
            tvName = v.findViewById(R.id.tvDeviceName);
            tvMac = v.findViewById(R.id.tvDeviceMac);
            tvRssi = v.findViewById(R.id.tvRssi);
            tvLabel = v.findViewById(R.id.tvLabel);
        }
    }
}