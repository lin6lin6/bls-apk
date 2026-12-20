package com.bls.gateway;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.AdvertiseCallback;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertiseSettings;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.IBinder;
import android.os.ParcelUuid;
import android.os.PowerManager;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import java.io.File;
import java.io.FileWriter;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class ScanService extends Service {

    private static final String TAG = "BLS-Scan";
    private static final String CHANNEL_ID = "bls_scan_channel";
    private static final int NOTIFICATION_ID = 1001;
    private static final long BATCH_INTERVAL_MS = 3000;
    private static final long HEARTBEAT_INTERVAL_MS = 15000;
    private static final int RSSI_THRESHOLD = -95;      // RSSI 过滤阈值（放宽到-95）
    private static final int STABLE_COUNT = 1;          // 连续N次才稳定（改为1，灵敏度最高）

    private static final String PREFS_NAME = "bls_config";
    private static final String KEY_SERVER_URL = "server_url";
    private static final String KEY_GATEWAY_ID = "gateway_id";
    private static final String KEY_DEVICE_UUID = "device_uuid";
    private static final String KEY_LIST_HIDDEN_THRESHOLD = "list_hidden_threshold";

    private String serverUrl = "http://192.168.1.200:8080";
    private String gatewayId = "gw_android";
    // 列表隐藏阈值：低于该值的设备不在实时列表显示，默认不过滤
    private volatile int listHiddenThreshold = Integer.MIN_VALUE;

    // 动态配置（从 Intent 传入，运行中可改）
    private int rssiThreshold = -95;
    private int stableCount = 1;
    private int classicInterval = 5;
    private int scanMode = 0; // 0=低延迟 1=平衡 2=低功耗
    private boolean classicEnabled = true;
    private boolean bleEnabled = true;

    private BluetoothAdapter bluetoothAdapter;
    private BluetoothLeScanner bleScanner;
    private BluetoothLeAdvertiser bleAdvertiser;
    private AdvertiseCallback advertiseCallback;
    private ScanCallback scanCallback;
    private ScheduledExecutorService scheduler;
    private PowerManager.WakeLock wakeLock;
    private boolean classicDiscoveryStarted = false;

    private int scanCount = 0;
    private int scanRetryCount = 0;
    private static final int MAX_SCAN_RETRIES = 5;

    // 设备指纹管理器（稳定标识 → 短指纹持久化）
    private DeviceFingerprint deviceFingerprint;

    // 设备稳定计数：mac → 连续RSSI达标次数
    private final Map<String, Integer> stableCountMap = new ConcurrentHashMap<>();
    // 批量缓冲：mac → ScanItem
    private final Map<String, ScanItem> batchBuffer = new ConcurrentHashMap<>();
    // 最近扫描结果（供UI轮询）
    private volatile List<ScanItem> latestResults = new ArrayList<>();
    // 标注映射：mac → personName
    private final Map<String, String> labelMap = new ConcurrentHashMap<>();

    private File logFile;

    static class ScanItem {
        String mac;          // 稳定标识（广播包提取，非随机MAC）
        String fingerprint;  // 短指纹（8位hex，用于服务端关联）
        String rawMac;       // 原始MAC（随机，仅参考）
        String name;
        int rssi;
        long ts;
        String personName; // 标注的人员名
        boolean payloadChanged; // 载荷是否变化
        ScanItem(String mac, String fingerprint, String rawMac, String name, int rssi, long ts) {
            this.mac = mac; this.fingerprint = fingerprint; this.rawMac = rawMac; this.name = name; this.rssi = rssi; this.ts = ts;
        }
    }

    private void logToFile(String msg) {
        try {
            if (logFile == null) {
                logFile = new File(getExternalFilesDir(null), "bls_scan.log");
            }
            FileWriter fw = new FileWriter(logFile, true);
            fw.write(new SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(new Date())
                + " " + msg + "\n");
            fw.close();
        } catch (Exception ignored) {}
    }

    @Override
    public void onCreate() {
        super.onCreate();
        Log.d(TAG, "ScanService 创建");
        scheduler = Executors.newScheduledThreadPool(2);
        deviceFingerprint = new DeviceFingerprint(this);

        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        if (bm != null) bluetoothAdapter = bm.getAdapter();
        if (bluetoothAdapter != null) bleScanner = bluetoothAdapter.getBluetoothLeScanner();

        createNotificationChannel();

        // 蓝牙状态变化广播
        IntentFilter btFilter = new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(btStateReceiver, btFilter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(btStateReceiver, btFilter);
        }

        // 经典蓝牙设备发现广播
        IntentFilter classicFilter = new IntentFilter();
        classicFilter.addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED);
        classicFilter.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        classicFilter.addAction(BluetoothDevice.ACTION_FOUND);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(classicDiscoveryReceiver, classicFilter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(classicDiscoveryReceiver, classicFilter);
        }
    }

    private final BroadcastReceiver btStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(intent.getAction())) {
                int state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
                if (state == BluetoothAdapter.STATE_ON) {
                    Log.d(TAG, "蓝牙已开启，恢复扫描");
                    scanRetryCount = 0;
                    startBleScan();
                    startClassicDiscovery();
                }
            }
        }
    };

    /** 经典蓝牙设备发现广播接收器 */
    private final BroadcastReceiver classicDiscoveryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (BluetoothDevice.ACTION_FOUND.equals(action)) {
                BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (device != null) {
                    short rssi = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE);
                    String address = device.getAddress();
                    String name = device.getName();
                    if (name == null) name = "未知设备";
                    // 经典蓝牙 RSSI 通常是 -100~-60，统一用 -85 阈值（与 BLE 一致）
                    if (rssi != Short.MIN_VALUE && rssi >= RSSI_THRESHOLD) {
                        // 经典蓝牙 MAC 稳定，不受随机化影响，直接作为稳定标识
                        processScanResult(address, name, (int) rssi, null);
                    }
                }
            } else if (BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(action)) {
                Log.d(TAG, "经典蓝牙发现完成，" + classicInterval + "s 后重新开始");
                // 经典蓝牙发现是单次性的，周期重启
                scheduler.schedule(() -> startClassicDiscovery(), classicInterval, TimeUnit.SECONDS);
            }
        }
    };

    /** 启动经典蓝牙设备发现（扫经典蓝牙设备：耳机/手环/老设备） */
    private void startClassicDiscovery() {
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled()) return;
        if (bluetoothAdapter.isDiscovering()) return; // 已在发现中
        try {
            boolean started = bluetoothAdapter.startDiscovery();
            classicDiscoveryStarted = started;
            Log.d(TAG, "经典蓝牙发现已启动: " + started);
            if (!started) {
                // 失败则 5s 后重试
                scheduler.schedule(() -> startClassicDiscovery(), 5, TimeUnit.SECONDS);
            }
        } catch (SecurityException e) {
            Log.e(TAG, "经典蓝牙发现权限不足: " + e.getMessage());
            updateNotification("⚠️ 经典蓝牙扫描失败: " + e.getMessage());
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Log.d(TAG, "ScanService 启动");
        ScanServiceHolder.register(this);  // ← 注册静态持有者，供 UI 轮询
        if (intent != null) {
            String newServerUrl = intent.getStringExtra("server_url");
            String newGatewayId = intent.getStringExtra("gateway_id");
            // 持久化配置：只在非空时覆盖
            var prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            if (newServerUrl != null && !newServerUrl.isEmpty()) {
                serverUrl = newServerUrl;
                prefs.edit().putString(KEY_SERVER_URL, serverUrl).apply();
            } else {
                serverUrl = prefs.getString(KEY_SERVER_URL, "http://192.168.1.200:8080");
            }
            if (newGatewayId != null && !newGatewayId.isEmpty()) {
                gatewayId = newGatewayId;
                prefs.edit().putString(KEY_GATEWAY_ID, gatewayId).apply();
            } else {
                // 恢复持久化的 gateway_id，若无则用 UUID 生成
                String savedGid = prefs.getString(KEY_GATEWAY_ID, null);
                if (savedGid != null) {
                    gatewayId = savedGid;
                } else {
                    String uuid = prefs.getString(KEY_DEVICE_UUID, null);
                    if (uuid == null) {
                        uuid = java.util.UUID.randomUUID().toString();
                        prefs.edit().putString(KEY_DEVICE_UUID, uuid).apply();
                    }
                    gatewayId = "gw_" + uuid.substring(0, 8);
                    prefs.edit().putString(KEY_GATEWAY_ID, gatewayId).apply();
                }
            }
            // 标注数据同步
            String labelsJson = intent.getStringExtra("labels");
            if (labelsJson != null) {
                parseLabels(labelsJson);
            }
            // 列表隐藏阈值：RSSI 低于该 dBm 值的设备不在列表显示
            int hiddenThreshold = intent.getIntExtra("list_hidden_threshold", Integer.MIN_VALUE);
            if (hiddenThreshold != Integer.MIN_VALUE) {
                listHiddenThreshold = hiddenThreshold;
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                    .edit().putInt(KEY_LIST_HIDDEN_THRESHOLD, listHiddenThreshold).apply();
            }
        } else {
            // intent==null（系统重建服务）：从持久化恢复
            var prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            serverUrl = prefs.getString(KEY_SERVER_URL, "http://192.168.1.200:8080");
            gatewayId = prefs.getString(KEY_GATEWAY_ID, "gw_android");
            listHiddenThreshold = prefs.getInt(KEY_LIST_HIDDEN_THRESHOLD, Integer.MIN_VALUE);
        }

        // 读取动态配置
        rssiThreshold = intent != null ? intent.getIntExtra("rssi_threshold", -95) : -95;
        stableCount = intent != null ? intent.getIntExtra("stable_count", 1) : 1;
        classicInterval = intent != null ? intent.getIntExtra("classic_interval", 5) : 5;
        scanMode = intent != null ? intent.getIntExtra("scan_mode", 0) : 0;
        classicEnabled = intent != null ? intent.getBooleanExtra("classic_enabled", true) : true;
        bleEnabled = intent != null ? intent.getBooleanExtra("ble_enabled", true) : true;
        Log.d(TAG, "配置: rssi=" + rssiThreshold + " stable=" + stableCount
            + " classicInterval=" + classicInterval + " scanMode=" + scanMode
            + " classicEnabled=" + classicEnabled + " bleEnabled=" + bleEnabled);

        startForeground(NOTIFICATION_ID, buildNotification("BLS 扫描运行中"));
        if (bleEnabled) startBleScan();
        if (classicEnabled) startClassicDiscovery();
        startBatchReport();
        startHeartbeat();

        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "BLS:WakeLock");
            wakeLock.setReferenceCounted(false);
            wakeLock.acquire();
        }

        return START_STICKY;
    }

    /** 解析标注 JSON: {"mac1":"张三","mac2":"李四"} */
    private void parseLabels(String json) {
        try {
            // 简单解析，避免引入 JSON 库
            json = json.trim();
            if (json.startsWith("{")) json = json.substring(1);
            if (json.endsWith("}")) json = json.substring(0, json.length() - 1);
            String[] pairs = json.split(",");
            for (String pair : pairs) {
                String[] kv = pair.split(":", 2);
                if (kv.length == 2) {
                    String mac = kv[0].trim().replace("\"", "");
                    String name = kv[1].trim().replace("\"", "");
                    if (!mac.isEmpty()) labelMap.put(mac, name);
                }
            }
            Log.d(TAG, "标注数据加载: " + labelMap.size() + " 条");
        } catch (Exception e) {
            Log.e(TAG, "解析标注数据失败: " + e.getMessage());
        }
    }

    private void startBleScan() {
        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        if (bm == null) { updateNotification("蓝牙服务不可用"); return; }
        bluetoothAdapter = bm.getAdapter();
        if (bluetoothAdapter == null) { updateNotification("蓝牙适配器不可用"); return; }

        if (!bluetoothAdapter.isEnabled()) {
            updateNotification("⚠️ 请手动开启手机蓝牙，开启后自动恢复扫描");
            return;
        }

        bleScanner = bluetoothAdapter.getBluetoothLeScanner();
        if (bleScanner == null) {
            scanRetryCount++;
            scheduler.schedule(this::startBleScan, 3, TimeUnit.SECONDS);
            return;
        }

        if (scanCallback != null) {
            try { bleScanner.stopScan(scanCallback); } catch (Exception ignored) {}
        }

        scanCallback = new ScanCallback() {
            @Override
            public void onScanResult(int callbackType, ScanResult result) {
                processScanResult(result.getDevice().getAddress(),
                    result.getDevice().getName(), result.getRssi(), result.getScanRecord());
            }

            @Override
            public void onBatchScanResults(List<ScanResult> results) {
                for (ScanResult result : results) {
                    processScanResult(result.getDevice().getAddress(),
                        result.getDevice().getName(), result.getRssi(), result.getScanRecord());
                }
            }

            @Override
            public void onScanFailed(int errorCode) {
                Log.e(TAG, "扫描失败: " + errorCode);
                updateNotification("⚠️ BLE 扫描失败 code=" + errorCode);
                if (scanRetryCount < MAX_SCAN_RETRIES) {
                    scanRetryCount++;
                    scheduler.schedule(() -> {
                        if (bleScanner != null && scanCallback != null) {
                            try { bleScanner.stopScan(scanCallback); } catch (Exception ignored) {}
                        }
                        startBleScan();
                    }, 2000, TimeUnit.MILLISECONDS);
                }
            }
        };

        ScanSettings.Builder settingsBuilder = new ScanSettings.Builder()
            .setReportDelay(0);
        if (scanMode == 0) {
            settingsBuilder.setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY);
        } else if (scanMode == 1) {
            settingsBuilder.setScanMode(ScanSettings.SCAN_MODE_BALANCED);
        } else {
            settingsBuilder.setScanMode(ScanSettings.SCAN_MODE_LOW_POWER);
        }
        ScanSettings settings = settingsBuilder.build();

        try {
            bleScanner.startScan(null, settings, scanCallback);
            scanRetryCount = 0;  // 启动成功，重置重试计数
            Log.d(TAG, "BLE 扫描已启动");
            updateNotification("扫描运行中 · 已发现 " + scanCount + " 个设备");
        } catch (Exception e) {
            Log.e(TAG, "startScan 异常: " + e.getMessage());
            updateNotification("⚠️ BLE 扫描失败: " + e.getMessage());
        }
    }

    /** 处理单条扫描结果：RSSI 过滤 + 稳定性过滤 + 入缓冲 */
    private void processScanResult(String rawMac, String name, int rssi, android.bluetooth.le.ScanRecord scanRecord) {
        if (name == null) name = "未知设备";
        long ts = System.currentTimeMillis();

        // 列表隐藏阈值：低于该 dBm 值的设备直接丢弃（不显示、不上报）
        if (listHiddenThreshold != Integer.MIN_VALUE && rssi < listHiddenThreshold) {
            return;
        }

        // 从广播包提取稳定标识（优先），否则回退到 rawMac
        String stableId = extractStableId(scanRecord, rawMac, name);
        String mac = stableId;  // 上报用稳定标识
        String raw = rawMac;    // 原始MAC保留参考

        // 注册设备指纹（短指纹 + 持久化 + 载荷变化检测）
        String payload = scanRecord != null ? scanRecord.toString() : "";
        DeviceFingerprint.FingerprintInfo fpInfo = deviceFingerprint.register(stableId, raw, name, payload);
        String fingerprint = fpInfo.fingerprint;

        // RSSI 过滤：太弱的信号丢弃
        if (rssi < rssiThreshold) {
            return;
        }

        // 稳定性过滤：连续 stableCount 次达标才接受
        Integer count = stableCountMap.get(mac);
        if (count == null) count = 0;
        count++;
        if (count < stableCount) {
            stableCountMap.put(mac, count);
            return;
        }
        stableCountMap.put(mac, count);

        scanCount++;
        ScanItem item = new ScanItem(mac, fingerprint, raw, name, rssi, ts);
        item.personName = labelMap.get(mac);
        item.payloadChanged = fpInfo.payloadChanged;
        batchBuffer.put(mac, item);

        // 更新最近结果列表（供UI）
        synchronized (latestResults) {
            boolean found = false;
            for (int i = 0; i < latestResults.size(); i++) {
                if (latestResults.get(i).mac.equals(mac)) {
                    latestResults.set(i, item);
                    found = true;
                    break;
                }
            }
            if (!found) latestResults.add(item);
        }

        Log.d(TAG, "扫描到设备: fp=" + fingerprint + " stable=" + mac + " raw=" + raw + " RSSI=" + rssi + " name=" + name
            + (item.personName != null ? " [" + item.personName + "]" : "")
            + (fpInfo.payloadChanged ? " [载荷变化]" : ""));
    }

    /**
     * 从广播包提取稳定标识。
     * 优先级：Manufacturer Data（全量+排序）> Service Data（全量+排序）>
     *         Service UUID（全量+排序）> TX Power + Appearance > 设备名 > rawMac
     *
     * 关键改进：
     * - Manufacturer Data 使用全部字节 + 按 ID 排序，避免不同设备被误判
     *   覆盖 iBeacon(UUID+major+minor)、Eddystone(namespace+instance)、自定义广播等
     * - Service Data 使用完整 payload + UUID key，UUID 和 data 之间用 ":" 分隔
     * - Service UUID 使用全部 UUID（非仅第一个），多 UUID 组合更唯一
     * - TX Power Level + Appearance 作为辅助标识（部分设备无 manufacturer data 但有这两个字段）
     * - 设备名作为兜底（过滤通用名如"未知设备"，比随机 MAC 更稳定，但可能重名）
     * - 所有列表排序后拼接，保证同一设备每次提取结果一致
     */
    private String extractStableId(android.bluetooth.le.ScanRecord scanRecord, String rawMac, String name) {
        if (scanRecord == null) return rawMac;

        // 1. Manufacturer Data — 使用全部字节 + 按 ID 排序（最稳定、最唯一）
        android.util.SparseArray<byte[]> mfrData = scanRecord.getManufacturerSpecificData();
        if (mfrData != null && mfrData.size() > 0) {
            StringBuilder sb = new StringBuilder("MFR:");
            // 按 manufacturer ID 排序，保证确定性
            int[] keys = new int[mfrData.size()];
            for (int i = 0; i < mfrData.size(); i++) keys[i] = mfrData.keyAt(i);
            java.util.Arrays.sort(keys);
            for (int key : keys) {
                byte[] data = mfrData.get(key);
                sb.append(String.format("%04x", key));
                if (data != null) {
                    for (byte b : data) {
                        sb.append(String.format("%02x", b & 0xFF));
                    }
                }
                sb.append(":");  // 分隔符，避免不同 manufacturer data 混淆
            }
            return sb.toString();
        }

        // 2. Service Data — 使用完整 payload + UUID key，UUID 和 data 之间用 ":" 分隔
        Map<ParcelUuid, byte[]> serviceData = scanRecord.getServiceData();
        if (serviceData != null && !serviceData.isEmpty()) {
            StringBuilder sb = new StringBuilder("SD:");
            List<ParcelUuid> keys = new ArrayList<>(serviceData.keySet());
            keys.sort((a, b) -> a.getUuid().compareTo(b.getUuid()));
            for (ParcelUuid key : keys) {
                sb.append(key.getUuid().toString().replace("-", ""));
                sb.append(":");  // UUID 和 data 之间用 ":" 分隔
                byte[] data = serviceData.get(key);
                if (data != null) {
                    for (byte b : data) {
                        sb.append(String.format("%02x", b & 0xFF));
                    }
                }
                sb.append("|");  // 不同 service 之间用 "|" 分隔
            }
            return sb.toString();
        }

        // 3. Service UUID — 使用全部 UUID（非仅第一个），排序保证确定性
        if (scanRecord.getServiceUuids() != null && !scanRecord.getServiceUuids().isEmpty()) {
            List<ParcelUuid> uuids = new ArrayList<>(scanRecord.getServiceUuids());
            uuids.sort((a, b) -> a.getUuid().compareTo(b.getUuid()));
            StringBuilder sb = new StringBuilder("UUID:");
            for (ParcelUuid uuid : uuids) {
                sb.append(uuid.getUuid().toString().replace("-", ""));
                sb.append("|");
            }
            return sb.toString();
        }

        // 4. TX Power + 可用字段组合（部分设备无 manufacturer data 但有 TX Power）
        //    单独 TX Power 太弱（很多设备默认 0x00 会误判），组合 Service UUID /
        //    Appearance / 设备名，提高唯一性；仍不足时回退设备名
        int txPower = scanRecord.getTxPowerLevel();
        if (txPower != Integer.MIN_VALUE) {
            StringBuilder sb = new StringBuilder("TX:");
            sb.append(String.format("%04x", txPower));
            // 附带 Service UUID（若有），增强区分度
            if (scanRecord.getServiceUuids() != null && !scanRecord.getServiceUuids().isEmpty()) {
                List<ParcelUuid> uuids = new ArrayList<>(scanRecord.getServiceUuids());
                uuids.sort((a, b) -> a.getUuid().compareTo(b.getUuid()));
                sb.append("|UUID:");
                for (ParcelUuid uuid : uuids) {
                    sb.append(uuid.getUuid().toString().replace("-", "")).append(",");
                }
            }
            // 附带设备名（若非通用名），进一步区分
            if (name != null && !name.isEmpty() && !isGenericName(name)) {
                sb.append("|NAME:").append(name);
            }
            return sb.toString();
        }

        // 5. 设备名作为兜底（过滤通用名，比随机 MAC 更稳定，但可能重名）
        if (name != null && !name.isEmpty() && !isGenericName(name)) {
            return "NAME:" + name;
        }

        // 6. 回退到 rawMac（安卓 6+ 为随机地址，仅作兜底）
        return rawMac;
    }

    /** 判断是否为通用设备名（不应作为稳定标识） */
    private boolean isGenericName(String name) {
        if (name == null || name.isEmpty()) return true;
        String lower = name.toLowerCase(Locale.getDefault());
        return lower.equals("未知设备") || lower.equals("unknown device")
            || lower.equals("未命名设备") || lower.equals("unnamed device")
            || lower.equals("android") || lower.equals("设备")
            || lower.equals("device") || lower.equals("ble device")
            || lower.equals("bluetooth device") || lower.equals("ble")
            || lower.equals("蓝牙设备") || lower.equals("未知");
    }

    /** 供 UI 轮询获取最近扫描结果（已按列表隐藏阈值过滤显示，按 RSSI 降序排序） */
    public List<ScanItem> getLatestResults() {
        synchronized (latestResults) {
            List<ScanItem> visible = new ArrayList<>();
            for (ScanItem item : latestResults) {
                if (item.rssi >= listHiddenThreshold) visible.add(item);
            }
            // 按 RSSI 降序排序（信号强的排前面）
            visible.sort((a, b) -> Integer.compare(b.rssi, a.rssi));
            return visible;
        }
    }

    /** 获取列表隐藏阈值（供 UI 显示当前设置） */
    public int getListHiddenThreshold() {
        return listHiddenThreshold;
    }

    /** 设置标注 */
    public void setLabel(String mac, String personName) {
        labelMap.put(mac, personName);
        // 更新已缓存的 ScanItem
        synchronized (latestResults) {
            for (ScanItem item : latestResults) {
                if (item.mac.equals(mac)) {
                    item.personName = personName;
                    break;
                }
            }
        }
        Log.d(TAG, "标注: " + mac + " → " + personName);
        // 同步标注到服务端（信标↔人员绑定）
        if (personName != null && !personName.isEmpty()) {
            syncLabelToServer(mac, personName);
        }
    }

    /** 同步标注到服务端 /api/beacon/bind */
    private void syncLabelToServer(String mac, String personName) {
        scheduler.execute(() -> {
            try {
                URL url = new URL(serverUrl + "/api/beacon/bind");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setDoOutput(true);
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                // person_id 用 mac 后 4 位生成，保证同一设备绑定到同一人员
                String pid = "person_" + mac.replace(":", "").substring(mac.length() - 4);
                String json = String.format("{\"mac\":\"%s\",\"person_id\":\"%s\",\"person_name\":\"%s\"}",
                    mac, pid, personName);
                OutputStream os = conn.getOutputStream();
                os.write(json.getBytes());
                os.flush();
                os.close();
                int code = conn.getResponseCode();
                conn.disconnect();
                Log.d(TAG, "标注同步服务端: " + mac + " → " + personName + " HTTP " + code);
            } catch (Exception e) {
                Log.e(TAG, "标注同步失败: " + e.getMessage());
            }
        });
    }

    /** 导出扫描数据为 CSV */
    public String exportCsv() {
        StringBuilder sb = new StringBuilder();
        sb.append("稳定标识,指纹,原始MAC,名称,RSSI,时间戳,标注,载荷变化\n");
        synchronized (latestResults) {
            for (ScanItem item : latestResults) {
                sb.append(item.mac).append(",")
                  .append(item.fingerprint).append(",")
                  .append(item.rawMac != null ? item.rawMac : "").append(",")
                  .append(item.name != null ? item.name.replace(",", " ") : "").append(",")
                  .append(item.rssi).append(",")
                  .append(item.ts).append(",")
                  .append(item.personName != null ? item.personName : "").append(",")
                  .append(item.payloadChanged ? "是" : "否").append("\n");
            }
        }
        // 同时追加写入日志文件（持久化备份）
        try {
            File dir = getExternalFilesDir(null);
            if (dir == null) dir = getFilesDir();
            File csvFile = new File(dir, "bls_scan_export.csv");
            java.io.BufferedWriter writer = new java.io.BufferedWriter(new java.io.FileWriter(csvFile, true));
            writer.write(sb.toString());
            writer.flush();
            writer.close();
        } catch (Exception ignored) {}
        return sb.toString();
    }

    private void startBatchReport() {
        scheduler.scheduleAtFixedRate(() -> {
            List<ScanItem> items;
            synchronized (batchBuffer) {
                if (batchBuffer.isEmpty()) return;
                items = new ArrayList<>(batchBuffer.values());
                batchBuffer.clear();
            }
            reportBatch(items);
        }, BATCH_INTERVAL_MS, BATCH_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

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
                String json = String.format("{\"gateway_id\":\"%s\",\"name\":\"%s\"}",
                    gatewayId, "安卓网关-" + gatewayId);
                conn.getOutputStream().write(json.getBytes());
                conn.getResponseCode();
                conn.disconnect();
            } catch (Exception e) {
                Log.e(TAG, "心跳失败: " + e.getMessage());
            }
        }, 2000, HEARTBEAT_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    private void reportBatch(List<ScanItem> items) {
        try {
            URL url = new URL(serverUrl + "/api/scan");
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setDoOutput(true);
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);

            StringBuilder sb = new StringBuilder();
            sb.append("{\"gateway_id\":\"").append(gatewayId).append("\",\"items\":[");
            for (int i = 0; i < items.size(); i++) {
                ScanItem it = items.get(i);
                if (i > 0) sb.append(",");
                sb.append("{\"mac\":\"").append(it.mac)
                  .append("\",\"fingerprint\":\"").append(it.fingerprint)
                  .append("\",\"rssi\":").append(it.rssi)
                  .append(",\"ts\":").append(it.ts)
                  .append(",\"payload_changed\":").append(it.payloadChanged).append("}");
            }
            sb.append("]}");

            OutputStream os = conn.getOutputStream();
            os.write(sb.toString().getBytes());
            os.flush();
            os.close();
            conn.getResponseCode();
            conn.disconnect();
            Log.d(TAG, "批量上报 " + items.size() + " 条");
            updateNotification("扫描运行中 · 已发现 " + scanCount + " 个设备 · 上报 " + items.size() + " 条");
        } catch (Exception e) {
            Log.e(TAG, "批量上报失败: " + e.getMessage());
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "BLS 扫描服务", NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription("蓝牙网关扫描服务");
            channel.enableVibration(false);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification(String text) {
        Intent notifIntent = new Intent(this, MainActivity.class);
        notifIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pendingIntent = PendingIntent.getActivity(
            this, 0, notifIntent,
            PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? PendingIntent.FLAG_IMMUTABLE : 0));
        return new NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("BLS 蓝牙网关")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .build();
    }

    private void updateNotification(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTIFICATION_ID, buildNotification(text));
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        ScanServiceHolder.unregister();  // ← 注销静态持有者
        try { unregisterReceiver(btStateReceiver); } catch (Exception ignored) {}
        try { unregisterReceiver(classicDiscoveryReceiver); } catch (Exception ignored) {}
        if (bluetoothAdapter != null && bluetoothAdapter.isDiscovering()) {
            bluetoothAdapter.cancelDiscovery();
        }
        if (bleScanner != null && scanCallback != null) bleScanner.stopScan(scanCallback);
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        if (scheduler != null) scheduler.shutdownNow();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}