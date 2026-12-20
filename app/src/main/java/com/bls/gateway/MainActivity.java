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
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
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
    private Button btnStart, btnStop, btnSaveConfig, btnExport, btnSettings;
    private RecyclerView rvScanResults;
    private ScanAdapter adapter;
    private java.util.Timer pollTimer;
    private BlsConfig blsConfig;
    private android.widget.Spinner spSortMode;
    private static final String[] SORT_LABELS = {"RSSI 降序", "RSSI 升序", "名称 A-Z", "名称 Z-A"};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Log.d("BLS-MAIN", "onCreate 开始");
        setContentView(R.layout.activity_main);
        Log.d("BLS-MAIN", "setContentView 完成");

        tvStatus = findViewById(R.id.tvStatus);
        etServerUrl = findViewById(R.id.etServerUrl);
        etGatewayId = findViewById(R.id.etGatewayId);
        etHiddenThreshold = findViewById(R.id.etHiddenThreshold);
        btnStart = findViewById(R.id.btnStart);
        btnStop = findViewById(R.id.btnStop);
        btnSaveConfig = findViewById(R.id.btnSaveConfig);
        btnExport = findViewById(R.id.btnExport);
        btnSettings = findViewById(R.id.btnSettings);
        rvScanResults = findViewById(R.id.rvScanResults);
        Log.d("BLS-MAIN", "findViewById 完成");

        // 排序模式下拉框
        spSortMode = findViewById(R.id.spSortMode);
        android.widget.ArrayAdapter<String> sortAdapter = new android.widget.ArrayAdapter<>(this,
            android.R.layout.simple_spinner_dropdown_item, SORT_LABELS);
        spSortMode.setAdapter(sortAdapter);
        spSortMode.setSelection(0); // 默认 RSSI 降序
        spSortMode.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                adapter.setSortMode(position);
            }
            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        Log.d("BLS-MAIN", "排序模式初始化完成");

        // RecyclerView 初始化
        blsConfig = new BlsConfig(this);
        adapter = new ScanAdapter((result, position) -> {
            // 点击设备 → 弹出标注对话框
            showLabelDialog(result);
        });
        rvScanResults.setLayoutManager(new LinearLayoutManager(this));
        rvScanResults.setAdapter(adapter);
        Log.d("BLS-MAIN", "RecyclerView 初始化完成");

        loadConfig();
        Log.d("BLS-MAIN", "loadConfig 完成");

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

        btnSettings.setOnClickListener(v -> showSettingsDialog());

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

        // 传递扫描配置
        intent.putExtra("rssi_threshold", blsConfig.getRssiThreshold());
        intent.putExtra("stable_count", blsConfig.getStableCount());
        intent.putExtra("classic_interval", blsConfig.getClassicInterval());
        intent.putExtra("scan_mode", blsConfig.getScanMode());
        intent.putExtra("classic_enabled", blsConfig.isClassicEnabled());
        intent.putExtra("ble_enabled", blsConfig.isBleEnabled());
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
        StringBuilder msg = new StringBuilder();
        msg.append("稳定标识: ").append(result.mac).append("\n");
        msg.append("指纹: ").append(result.fingerprint != null ? result.fingerprint : "无").append("\n");
        msg.append("名称: ").append(result.name != null ? result.name : "未知");
        if (result.rawMac != null && !result.rawMac.equals(result.mac)) {
            msg.append("\n原始MAC: ").append(result.rawMac).append("（随机地址，仅参考）");
        }
        if (result.payloadChanged) {
            msg.append("\n⚠️ 载荷已变化（设备广播数据已改变）");
        }
        builder.setMessage(msg.toString());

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
            Toast.makeText(this, "无扫描数据可导出，请先开始扫描", Toast.LENGTH_SHORT).show();
            return;
        }
        File file = null;
        try {
            // 优先用外部存储目录，失败则用内部存储
            File dir = getExternalFilesDir(null);
            if (dir == null) dir = getFilesDir();
            if (dir == null) {
                Toast.makeText(this, "存储目录不可用", Toast.LENGTH_SHORT).show();
                return;
            }
            String fileName = "bls_scan_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date()) + ".csv";
            file = new File(dir, fileName);
            // 用 BufferedWriter 确保写入完成并正确关闭
            java.io.BufferedWriter writer = new java.io.BufferedWriter(new java.io.FileWriter(file));
            writer.write(csv);
            writer.flush();
            writer.close();

            Toast.makeText(this, "已导出: " + file.getAbsolutePath(), Toast.LENGTH_LONG).show();
            Log.d("BLS-Export", "导出成功: " + file.getAbsolutePath() + " size=" + file.length());

            // 用 FileProvider 生成 content:// URI（Android 7+ 必须）
            android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(
                this, getPackageName() + ".fileprovider", file);

            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.setType("text/csv");
            shareIntent.putExtra(Intent.EXTRA_STREAM, uri);
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(shareIntent, "分享扫描数据"));
        } catch (Exception e) {
            Log.e("BLS-Export", "导出异常: " + e.getMessage(), e);
            Toast.makeText(this, "导出失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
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

    /** 高级设置对话框：扫描参数自定义 */
    private void showSettingsDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("高级设置");

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(40, 20, 40, 20);

        // RSSI 阈值
        TextView tvRssi = new TextView(this);
        tvRssi.setText("RSSI 阈值（越低越灵敏，-100~-50）");
        tvRssi.setTextSize(13f);
        layout.addView(tvRssi);
        final EditText etRssi = new EditText(this);
        etRssi.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        etRssi.setText(String.valueOf(blsConfig.getRssiThreshold()));
        etRssi.setHint("-85");
        layout.addView(etRssi);

        // 稳定计数
        TextView tvStable = new TextView(this);
        tvStable.setText("稳定计数（1~10，越大越稳）");
        tvStable.setTextSize(13f);
        layout.addView(tvStable);
        final EditText etStable = new EditText(this);
        etStable.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        etStable.setText(String.valueOf(blsConfig.getStableCount()));
        etStable.setHint("1");
        layout.addView(etStable);

        // 经典发现间隔
        TextView tvClassic = new TextView(this);
        tvClassic.setText("经典蓝牙发现间隔（秒，2~30）");
        tvClassic.setTextSize(13f);
        layout.addView(tvClassic);
        final EditText etClassic = new EditText(this);
        etClassic.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        etClassic.setText(String.valueOf(blsConfig.getClassicInterval()));
        etClassic.setHint("5");
        layout.addView(etClassic);

        // 扫描模式
        TextView tvMode = new TextView(this);
        tvMode.setText("BLE 扫描模式");
        tvMode.setTextSize(13f);
        layout.addView(tvMode);
        final android.widget.Spinner spMode = new android.widget.Spinner(this);
        String[] modes = {"低延迟（最灵敏）", "平衡", "低功耗（省电）"};
        android.widget.ArrayAdapter<String> modeAdapter = new android.widget.ArrayAdapter<>(this,
            android.R.layout.simple_spinner_dropdown_item, modes);
        spMode.setAdapter(modeAdapter);
        spMode.setSelection(blsConfig.getScanMode());
        layout.addView(spMode);

        // 经典蓝牙开关
        final android.widget.CheckBox cbClassic = new android.widget.CheckBox(this);
        cbClassic.setText("启用经典蓝牙发现");
        cbClassic.setChecked(blsConfig.isClassicEnabled());
        layout.addView(cbClassic);

        // BLE 开关
        final android.widget.CheckBox cbBle = new android.widget.CheckBox(this);
        cbBle.setText("启用 BLE 扫描");
        cbBle.setChecked(blsConfig.isBleEnabled());
        layout.addView(cbBle);

        builder.setView(layout);
        builder.setPositiveButton("保存", (dialog, which) -> {
            try {
                int rssi = Integer.parseInt(etRssi.getText().toString().trim());
                int stable = Integer.parseInt(etStable.getText().toString().trim());
                int classic = Integer.parseInt(etClassic.getText().toString().trim());
                int mode = spMode.getSelectedItemPosition();
                blsConfig.save(rssi, stable, classic, mode,
                    cbClassic.isChecked(), cbBle.isChecked());
                Toast.makeText(this, "配置已保存", Toast.LENGTH_SHORT).show();
                // 如果服务在运行，重启以应用新配置
                if (btnStop.isEnabled()) {
                    stopScanService();
                    startScanService();
                    Toast.makeText(this, "服务已重启以应用新配置", Toast.LENGTH_SHORT).show();
                }
            } catch (Exception e) {
                Toast.makeText(this, "参数错误: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });
        builder.setNeutralButton("恢复默认", (dialog, which) -> {
            blsConfig.reset();
            Toast.makeText(this, "已恢复默认配置", Toast.LENGTH_SHORT).show();
            showSettingsDialog(); // 刷新对话框
        });
        builder.setNegativeButton("取消", null);
        builder.show();
    }
}