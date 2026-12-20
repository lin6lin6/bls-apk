package com.bls.gateway;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

public class MainActivity extends AppCompatActivity {

    private static final int PERMISSION_REQUEST = 100;
    private static final String PREFS_NAME = "bls_config";
    private static final String KEY_SERVER_URL = "server_url";
    private static final String KEY_GATEWAY_ID = "gateway_id";

    private TextView tvStatus, tvScanCount, tvScanResults;
    private EditText etServerUrl, etGatewayId;
    private Button btnStart, btnStop, btnSaveConfig, btnBroadcast;
    private java.util.Timer updateTimer;
    private boolean broadcasting = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvStatus = findViewById(R.id.tvStatus);
        tvScanCount = findViewById(R.id.tvScanCount);
        tvScanResults = findViewById(R.id.tvScanResults);
        etServerUrl = findViewById(R.id.etServerUrl);
        etGatewayId = findViewById(R.id.etGatewayId);
        btnStart = findViewById(R.id.btnStart);
        btnStop = findViewById(R.id.btnStop);
        btnSaveConfig = findViewById(R.id.btnSaveConfig);

        // 加载已保存配置
        loadConfig();

        btnSaveConfig.setOnClickListener(v -> {
            String url = etServerUrl.getText().toString().trim();
            String gid = etGatewayId.getText().toString().trim();
            if (TextUtils.isEmpty(url)) {
                Toast.makeText(this, "服务器地址不能为空", Toast.LENGTH_SHORT).show();
                return;
            }
            if (TextUtils.isEmpty(gid)) {
                Toast.makeText(this, "网关 ID 不能为空", Toast.LENGTH_SHORT).show();
                return;
            }
            saveConfig(url, gid);
            Toast.makeText(this, "配置已保存", Toast.LENGTH_SHORT).show();
        });

        btnStart.setOnClickListener(v -> {
            if (checkPermissions()) {
                startScanService();
            }
        });

        btnStop.setOnClickListener(v -> stopScanService());

        updateStatus("就绪，点击「开始扫描」");
    }

    private void loadConfig() {
        String url = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .getString(KEY_SERVER_URL, "http://192.168.1.200:8080");
        String gid = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .getString(KEY_GATEWAY_ID, "gw_android");
        etServerUrl.setText(url);
        etGatewayId.setText(gid);
    }

    private void saveConfig(String url, String gid) {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .edit()
            .putString(KEY_SERVER_URL, url)
            .putString(KEY_GATEWAY_ID, gid)
            .apply();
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
            perms = new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION
            };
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

        Intent intent = new Intent(this, ScanService.class);
        intent.putExtra("server_url", url);
        intent.putExtra("gateway_id", gid);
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
    }

    private void updateStatus(String msg) {
        tvStatus.setText(msg);
    }
}