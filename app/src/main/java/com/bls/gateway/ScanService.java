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
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ScanService extends Service {

    private static final String TAG = "BLS-Scan";
    private static final String CHANNEL_ID = "bls_scan_channel";
    private static final int NOTIFICATION_ID = 1001;
    private static final String SERVER_URL = "http://192.168.1.200:8080";

    private BluetoothAdapter bluetoothAdapter;
    private BluetoothLeScanner bleScanner;
    private ScanCallback scanCallback;
    private ExecutorService executor;
    private PowerManager.WakeLock wakeLock;

    private int scanCount = 0;
    private final Map<String, Long> deviceMap = new ConcurrentHashMap<>();

    @Override
    public void onCreate() {
        super.onCreate();
        Log.d(TAG, "ScanService 创建");

        executor = Executors.newSingleThreadExecutor();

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
        startForeground(NOTIFICATION_ID, buildNotification("BLS 扫描运行中"));
        startBleScan();
        return START_STICKY;
    }

    private void startBleScan() {
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled()) {
            Log.e(TAG, "蓝牙未开启");
            return;
        }
        if (bleScanner == null) {
            Log.e(TAG, "BLE 扫描器不可用");
            return;
        }

        scanCallback = new ScanCallback() {
            @Override
            public void onScanResult(int callbackType, ScanResult result) {
                String address = result.getDevice().getAddress();
                String name = result.getDevice().getName();
                if (name == null) name = "未知设备";
                int rssi = result.getRssi();

                deviceMap.put(address, System.currentTimeMillis());
                scanCount++;

                // 上报到服务端
                executor.execute(() -> reportToServer(address, name, rssi));
            }
        };

        bleScanner.startScan(scanCallback);
        Log.d(TAG, "BLE 扫描已启动");

        // 获取 WakeLock 防止休眠
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BLS:WakeLock");
            wakeLock.acquire(10 * 60 * 1000L); // 10 分钟
        }
    }

    private void reportToServer(String address, String name, int rssi) {
        try {
            java.net.URL url = new java.net.URL(SERVER_URL + "/api/ble/report");
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setDoOutput(true);
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);

            String json = String.format(
                "{\"mac\":\"%s\",\"name\":\"%s\",\"rssi\":%d,\"timestamp\":%d}",
                address, name, rssi, System.currentTimeMillis()
            );
            conn.getOutputStream().write(json.getBytes());
            int code = conn.getResponseCode();
            conn.disconnect();

            Log.d(TAG, "上报结果: " + code + " " + address);
        } catch (Exception e) {
            Log.e(TAG, "上报失败: " + e.getMessage());
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "BLS 扫描服务",
                NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("蓝牙网关扫描服务");
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                nm.createNotificationChannel(channel);
            }
        }
    }

    private Notification buildNotification(String text) {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("BLS 蓝牙网关")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_scan)
            .setOngoing(true)
            .build();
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
        if (executor != null) {
            executor.shutdown();
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}