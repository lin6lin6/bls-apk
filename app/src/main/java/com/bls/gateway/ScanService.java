package com.bls.gateway;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.Intent;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class ScanService extends Service {

    private static final String TAG = "BLS-Scan";
    private static final String CHANNEL_ID = "bls_scan_channel";
    private static final int NOTIFICATION_ID = 1001;
    private static final long BATCH_INTERVAL_MS = 3000;   // 批量上报间隔 3s
    private static final long HEARTBEAT_INTERVAL_MS = 15000; // 心跳 15s

    private String serverUrl = "http://192.168.1.200:8080";
    private String gatewayId = "gw_android";

    private BluetoothAdapter bluetoothAdapter;
    private BluetoothLeScanner bleScanner;
    private ScanCallback scanCallback;
    private ScheduledExecutorService scheduler;
    private PowerManager.WakeLock wakeLock;

    private int scanCount = 0;
    private int scanRetryCount = 0;
    private static final int MAX_SCAN_RETRIES = 5;
    private final Map<String, Long> deviceMap = new ConcurrentHashMap<>();
    // 批量缓冲：mac → ScanItem
    private final Map<String, ScanItem> batchBuffer = new ConcurrentHashMap<>();

    static class ScanItem {
        String mac;
        String name;
        int rssi;
        long ts;
        ScanItem(String mac, String name, int rssi, long ts) {
            this.mac = mac; this.name = name; this.rssi = rssi; this.ts = ts;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        Log.d(TAG, "ScanService 创建");

        scheduler = Executors.newScheduledThreadPool(2);

        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        if (bm != null) {
            bluetoothAdapter = bm.getAdapter();
        }
        if (bluetoothAdapter != null) {
            bleScanner = bluetoothAdapter.getBluetoothLeScanner();
        }

        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Log.d(TAG, "ScanService 启动");
        if (intent != null) {
            serverUrl = intent.getStringExtra("server_url");
            gatewayId = intent.getStringExtra("gateway_id");
        }
        if (serverUrl == null || serverUrl.isEmpty()) serverUrl = "http://192.168.1.200:8080";
        if (gatewayId == null || gatewayId.isEmpty()) gatewayId = "gw_android";

        startForeground(NOTIFICATION_ID, buildNotification("BLS 扫描运行中"));
        startBleScan();
        startBatchReport();
        startHeartbeat();

        // 持续 WakeLock，防止休眠
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BLS:WakeLock");
            wakeLock.setReferenceCounted(false);
            wakeLock.acquire(); // 持续持有
        }

        return START_STICKY;
    }

    private void startBleScan() {
        // 每次启动重新获取适配器，避免 onCreate 时蓝牙未就绪
        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        if (bm == null) {
            Log.e(TAG, "BluetoothManager 不可用");
            updateNotification("蓝牙服务不可用，请检查系统蓝牙");
            return;
        }
        bluetoothAdapter = bm.getAdapter();
        if (bluetoothAdapter == null) {
            Log.e(TAG, "蓝牙适配器不可用");
            updateNotification("蓝牙适配器不可用，请检查蓝牙硬件");
            return;
        }
        Log.d(TAG, "蓝牙适配器状态: enabled=" + bluetoothAdapter.isEnabled()
            + " state=" + bluetoothAdapter.getState());

        if (!bluetoothAdapter.isEnabled()) {
            Log.e(TAG, "蓝牙未开启，尝试启用...");
            // 尝试启用蓝牙
            Intent enableBtIntent = new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE);
            enableBtIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(enableBtIntent);
            // 延迟重试
            scanRetryCount++;
            scheduler.schedule(this::startBleScan, 3, TimeUnit.SECONDS);
            return;
        }

        bleScanner = bluetoothAdapter.getBluetoothLeScanner();
        if (bleScanner == null) {
            Log.e(TAG, "BLE 扫描器不可用（可能蓝牙未完全就绪）");
            updateNotification("BLE 扫描器不可用，3s 后重试...");
            scanRetryCount++;
            scheduler.schedule(this::startBleScan, 3, TimeUnit.SECONDS);
            return;
        }

        // 先停掉旧回调再启动新扫描
        if (scanCallback != null) {
            try { bleScanner.stopScan(scanCallback); } catch (Exception ignored) {}
        }

        scanCallback = new ScanCallback() {
            @Override
            public void onScanResult(int callbackType, ScanResult result) {
                String address = result.getDevice().getAddress();
                String name = result.getDevice().getName();
                if (name == null) name = "未知设备";
                int rssi = result.getRssi();
                long ts = System.currentTimeMillis();

                deviceMap.put(address, ts);
                scanCount++;

                // 放入批量缓冲（同 mac 取最新）
                batchBuffer.put(address, new ScanItem(address, name, rssi, ts));

                Log.d(TAG, "扫描到设备: " + address + " RSSI=" + rssi + " name=" + name);
            }

            @Override
            public void onBatchScanResults(List<ScanResult> results) {
                Log.d(TAG, "批量扫描结果: " + results.size() + " 个设备");
                for (ScanResult result : results) {
                    String address = result.getDevice().getAddress();
                    String name = result.getDevice().getName();
                    if (name == null) name = "未知设备";
                    int rssi = result.getRssi();
                    long ts = System.currentTimeMillis();

                    deviceMap.put(address, ts);
                    scanCount++;
                    batchBuffer.put(address, new ScanItem(address, name, rssi, ts));

                    Log.d(TAG, "批量扫描到设备: " + address + " RSSI=" + rssi + " name=" + name);
                }
            }

            @Override
            public void onScanFailed(int errorCode) {
                Log.e(TAG, "扫描失败，错误码: " + errorCode + "，重试 " + scanRetryCount + "/" + MAX_SCAN_RETRIES);
                updateNotification("扫描失败，错误码: " + errorCode + "，重试中...");
                // 自动重试扫描
                if (scanRetryCount < MAX_SCAN_RETRIES) {
                    scanRetryCount++;
                    scheduler.schedule(() -> {
                        if (bleScanner != null && scanCallback != null) {
                            try { bleScanner.stopScan(scanCallback); } catch (Exception ignored) {}
                        }
                        startBleScan();
                    }, 2000, TimeUnit.MILLISECONDS);
                } else {
                    updateNotification("扫描失败已达最大重试次数，请重启应用");
                }
            }
        };

        // 设置扫描参数：低延迟模式，不设过滤器（扫所有BLE设备）
        ScanSettings settings = new ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setReportDelay(0)  // 立即回调，不批量延迟
            .build();

        try {
            bleScanner.startScan(null, settings, scanCallback);
            Log.d(TAG, "BLE 扫描已启动 (scanMode=LOW_LATENCY, reportDelay=0)");
            updateNotification("扫描运行中 · 已发现 " + scanCount + " 个设备");
        } catch (Exception e) {
            Log.e(TAG, "startScan 异常: " + e.getMessage(), e);
            updateNotification("扫描启动异常: " + e.getMessage());
        }
    }

    /** 批量上报：每 3s 将缓冲区数据打包 POST /api/scan */
    private void startBatchReport() {
        scheduler.scheduleAtFixedRate(() -> {
            if (batchBuffer.isEmpty()) return;
            List<ScanItem> items = new ArrayList<>(batchBuffer.values());
            batchBuffer.clear();
            reportBatch(items);
        }, BATCH_INTERVAL_MS, BATCH_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    /** 心跳：每 15s POST /api/gateway/register */
    private void startHeartbeat() {
        scheduler.scheduleAtFixedRate(() -> {
            try {
                URL url = new URL(serverUrl + "/api/gateway/register");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setDoOutput(true);
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                String json = String.format(
                    "{\"gateway_id\":\"%s\",\"name\":\"%s\"}",
                    gatewayId, "安卓网关-" + gatewayId
                );
                conn.getOutputStream().write(json.getBytes());
                int code = conn.getResponseCode();
                conn.disconnect();
                Log.d(TAG, "心跳: " + code);
            } catch (Exception e) {
                Log.e(TAG, "心跳失败: " + e.getMessage());
            }
        }, 2000, HEARTBEAT_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    /** 批量上报到 /api/scan */
    private void reportBatch(List<ScanItem> items) {
        try {
            URL url = new URL(serverUrl + "/api/scan");
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setDoOutput(true);
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);

            // 构建批量 JSON: {gateway_id, items:[{mac,rssi,ts}]}
            StringBuilder sb = new StringBuilder();
            sb.append("{\"gateway_id\":\"").append(gatewayId).append("\",\"items\":[");
            for (int i = 0; i < items.size(); i++) {
                ScanItem it = items.get(i);
                if (i > 0) sb.append(",");
                sb.append("{\"mac\":\"").append(it.mac)
                  .append("\",\"rssi\":").append(it.rssi)
                  .append(",\"ts\":").append(it.ts).append("}");
            }
            sb.append("]}");

            OutputStream os = conn.getOutputStream();
            os.write(sb.toString().getBytes());
            os.flush();
            os.close();

            int code = conn.getResponseCode();
            conn.disconnect();
            Log.d(TAG, "批量上报 " + items.size() + " 条: " + code);
            updateNotification("扫描运行中 · 已发现 " + scanCount + " 个设备 · 上报 " + items.size() + " 条");
        } catch (Exception e) {
            Log.e(TAG, "批量上报失败: " + e.getMessage());
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "BLS 扫描服务", NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("蓝牙网关扫描服务");
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification(String text) {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("BLS 蓝牙网关")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .build();
    }

    private void updateNotification(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIFICATION_ID, buildNotification(text));
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        Log.d(TAG, "ScanService 销毁");
        if (bleScanner != null && scanCallback != null) {
            bleScanner.stopScan(scanCallback);
        }
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}