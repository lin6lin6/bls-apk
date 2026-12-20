package com.bls.gateway;

import android.Manifest;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Log;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private static final int PERMISSION_REQUEST = 100;
    private static final String PREFS_NAME = "bls_config";
    private static final String KEY_SERVER_URL = "server_url";
    private static final String KEY_GATEWAY_ID = "gateway_id";
    private static final String KEY_DEVICE_UUID = "device_uuid";
    private static final String KEY_LABELS = "labels";
    private static final String KEY_LIST_HIDDEN_THRESHOLD = "list_hidden_threshold";

    private TextView tvStatus;
    private EditText etServerUrl, etGatewayId, etHiddenThreshold;
    private Button btnStart, btnStop, btnSaveConfig, btnExport;
    private RecyclerView rvScanResults;
    private ScanAdapter adapter;
    private java.util.Timer pollTimer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvStatus = findViewById(R.id.tvStatus);
        etServerUrl = findViewById(R.id.etServerUrl);
        etGatewayId = findViewById(R.id.etGatewayId);
        etHiddenThreshold = findViewById(R.id.etHiddenThreshold);
        btnStart = findViewById(R.id.btnStart);
        btnStop = findViewById(R.id.btnStop);
        btnSaveConfig = findViewById(R.id.btnSaveConfig);
        btnExport = findViewById(R.id.btnExport);
        rvScanResults = findViewById(R.id.rvScanResults);

        // RecyclerView 初始化
        adapter = new ScanAdapter((result, position) -> {
            // 点击设备 → 弹出标注对话框
            showLabelDialog(result);
        });
        rvScanResults.setLayoutManager(new LinearLayoutManager(this));
        rvScanResults.setAdapter(adapter);

        loadConfig();

        btnSaveConfig.setOnClickListener(v -> {
            String url = etServerUrl.getText().toString().trim();
            String gid = etGatewayId.getText().toString().trim();
            if (TextUtils.isEmpty(url)) { Toast.makeText(this, "服务器地址不能为空", Toast.LENGTH_SHORT).show(); return; }
            if (TextUtils.isEmpty(gid)) { Toast.makeText(this, "网关 ID 不能为空", Toast.LENGTH_SHORT).show(); return; }
            saveConfig(url, gid);
            Toast.makeText(this, "配置已保存", Toast.LENGTH_SHORT).show();
        });

        btnStart.setOnClickListener(v -> {
            if (checkPermissions()) startScanService();
        });

        btnStop.setOnClickListener(v -> stopScanService());

        btnExport.setOnClickListener(v -> exportScanData());

        updateStatus("就绪，点击「开始扫描」");
    }

    private void loadConfig() {
        var prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        // 稳定标识：首次启动自动生成 UUID，重装/重启不丢
        String uuid = prefs.getString(KEY_DEVICE_UUID, null);
        if (uuid == null) {
            uuid = java.util.UUID.randomUUID().toString();
            prefs.edit().putString(KEY_DEVICE_UUID, uuid).apply();
        }
        String url = prefs.getString(KEY_SERVER_URL, "http://192.168.1.200:8080");
        // 默认网关 ID 用 UUID，用户可手动覆盖
        String gid = prefs.getString(KEY_GATEWAY_ID, "gw_" + uuid.substring(0, 8));
        etServerUrl.setText(url);
        etGatewayId.setText(gid);
        // 列表隐藏阈值：留空 = 不隐藏
        String hidden = prefs.getString(KEY_LIST_HIDDEN_THRESHOLD, "");
        etHiddenThreshold.setText(hidden);
    }

    private void saveConfig(String url, String gid) {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .edit()
            .putString(KEY_SERVER_URL, url)
            .putString(KEY_GATEWAY_ID, gid)
            .apply();
    }

    /** 读取列表隐藏阈值：留空返回 Integer.MIN_VALUE（不过滤），否则解析为 dBm 值 */
    private int getHiddenThreshold() {
        String text = etHiddenThreshold.getText().toString().trim();
        if (text.isEmpty()) return Integer.MIN_VALUE;
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            return Integer.MIN_VALUE;
        }
    }

    private boolean checkPermissions() {
        String[] perms;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms = new String[]{
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.POST_NOTIFICATIONS
            };
        } else {
            perms = new String[]{ Manifest.permission.ACCESS_FINE_LOCATION };
        }
        for (String p : perms) {
            if (ContextCompat.checkSelfPermission(this, p) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, perms, PERMISSION_REQUEST);
                return false;
            }
        }
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_REQUEST) {
            boolean allGranted = true;
            for (int r : grantResults) {
                if (r != PackageManager.PERMISSION_GRANTED) { allGranted = false; break; }
            }
            if (allGranted) startScanService();
            else updateStatus("权限被拒绝，无法扫描");
        }
    }

    private void startScanService() {
        String url = etServerUrl.getText().toString().trim();
        String gid = etGatewayId.getText().toString().trim();
        if (TextUtils.isEmpty(url) || TextUtils.isEmpty(gid)) {
            Toast.makeText(this, "请先填写服务器地址和网关 ID", Toast.LENGTH_SHORT).show();
            return;
        }
        saveConfig(url, gid);

        // 传递标注数据给 Service
        String labelsJson = getLabelsJson();
        Intent intent = new Intent(this, ScanService.class);
        intent.putExtra("server_url", url);
        intent.putExtra("gateway_id", gid);
        intent.putExtra("labels", labelsJson);
        intent.putExtra("list_hidden_threshold", getHiddenThreshold());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
        updateStatus("扫描服务已启动");
        btnStart.setEnabled(false);
        btnStop.setEnabled(true);
        startScanResultPolling();
    }

    private void stopScanService() {
        stopService(new Intent(this, ScanService.class));
        updateStatus("扫描服务已停止");
        btnStart.setEnabled(true);
        btnStop.setEnabled(false);
        if (pollTimer != null) { pollTimer.cancel(); pollTimer = null; }
    }

    /** 轮询 Service 获取最新扫描结果，更新 RecyclerView */
    private void startScanResultPolling() {
        pollTimer = new java.util.Timer();
        pollTimer.scheduleAtFixedRate(new java.util.TimerTask() {
            @Override
            public void run() {
                runOnUiThread(() -> {
                    List<ScanAdapter.ScanResult> results = ScanServiceHolder.getResults();
                    if (results != null) {
                        adapter.updateResults(results);
                        TextView tvCount = findViewById(R.id.tvScanCount);
                        if (tvCount != null) tvCount.setText("已发现: " + results.size() + " 个设备");
                    }
                });
            }
        }, 1000, 1000);
    }

    /** 标注对话框：给扫描到的设备绑定人员名称 */
    private void showLabelDialog(ScanAdapter.ScanResult result) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("标注设备");
        builder.setMessage("MAC: " + result.mac + "\n名称: " + (result.name != null ? result.name : "未知"));

        final EditText input = new EditText(this);
        input.setHint("输入人员名称（如：张三）");
        input.setText(result.personName != null ? result.personName : "");
        builder.setView(input);

        builder.setPositiveButton("保存", (dialog, which) -> {
            String name = input.getText().toString().trim();
            if (!name.isEmpty()) {
                ScanServiceHolder.setLabel(result.mac, name);
                saveLabel(result.mac, name);
                adapter.updateLabel(result.mac, name);
                Toast.makeText(this, "已标注: " + name, Toast.LENGTH_SHORT).show();
            }
        });
        builder.setNegativeButton("清除", (dialog, which) -> {
            ScanServiceHolder.setLabel(result.mac, "");
            removeLabel(result.mac);
            adapter.updateLabel(result.mac, null);
            Toast.makeText(this, "已清除标注", Toast.LENGTH_SHORT).show();
        });
        builder.setNeutralButton("取消", null);
        builder.show();
    }

    /** 导出扫描数据为 CSV 文件 */
    private void exportScanData() {
        String csv = ScanServiceHolder.exportCsv();
        if (csv == null || csv.trim().isEmpty()) {
            Toast.makeText(this, "无扫描数据可导出", Toast.LENGTH_SHORT).show();
            return;
        }
        File file = null;
        try {
            File dir = getExternalFilesDir(null);
            if (dir == null) dir = getFilesDir();
            String fileName = "bls_scan_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date()) + ".csv";
            file = new File(dir, fileName);
            FileWriter fw = new FileWriter(file);
            fw.write(csv);
            fw.close();

            Toast.makeText(this, "已导出: " + file.getAbsolutePath(), Toast.LENGTH_LONG).show();

            // 用 FileProvider 生成 content:// URI（Android 7+ 必须）
            android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(
                this, getPackageName() + ".fileprovider", file);

            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.setType("text/csv");
            shareIntent.putExtra(Intent.EXTRA_STREAM, uri);
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(shareIntent, "分享扫描数据"));
        } catch (Exception e) {
            Toast.makeText(this, "导出失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            Log.e("BLS-Export", "导出异常", e);
        }
    }

    /** 保存标注到 SharedPreferences */
    private void saveLabel(String mac, String name) {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
            .putString("label_" + mac, name).apply();
    }

    private void removeLabel(String mac) {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
            .remove("label_" + mac).apply();
    }

    /** 读取所有标注，构建 JSON 字符串传给 Service */
    private String getLabelsJson() {
        var prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        var all = prefs.getAll();
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (var entry : all.entrySet()) {
            if (entry.getKey().toString().startsWith("label_")) {
                if (!first) sb.append(",");
                sb.append("\"").append(entry.getKey().toString().substring(6)).append("\":\"")
                  .append(entry.getValue()).append("\"");
                first = false;
            }
        }
        sb.append("}");
        return sb.toString();
    }

    private void updateStatus(String msg) {
        tvStatus.setText(msg);
    }
}