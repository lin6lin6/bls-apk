package com.bls.gateway;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 扫描配置管理器
 * 所有可调参数集中管理，默认值经过推荐调优，用户可在 App 内自定义。
 * 配置存 SharedPreferences，修改后立即生效（Service 每次读取）。
 */
public class BlsConfig {

    private static final String PREFS = "bls_config";

    // 配置项 key
    public static final String K_RSSI_THRESHOLD = "rssi_threshold";
    public static final String K_STABLE_COUNT = "stable_count";
    public static final String K_CLASSIC_INTERVAL = "classic_interval";
    public static final String K_SCAN_MODE = "scan_mode";
    public static final String K_CLASSIC_ENABLED = "classic_enabled";
    public static final String K_BLE_ENABLED = "ble_enabled";

    // 默认值（推荐）
    public static final int DEF_RSSI_THRESHOLD = -85;
    public static final int DEF_STABLE_COUNT = 1;
    public static final int DEF_CLASSIC_INTERVAL = 5;
    public static final int DEF_SCAN_MODE = 0; // 0=低延迟 1=平衡 2=低功耗
    public static final boolean DEF_CLASSIC_ENABLED = true;
    public static final boolean DEF_BLE_ENABLED = true;

    private final SharedPreferences prefs;

    public BlsConfig(Context ctx) {
        prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public int getRssiThreshold() {
        return prefs.getInt(K_RSSI_THRESHOLD, DEF_RSSI_THRESHOLD);
    }

    public int getStableCount() {
        return prefs.getInt(K_STABLE_COUNT, DEF_STABLE_COUNT);
    }

    public int getClassicInterval() {
        return prefs.getInt(K_CLASSIC_INTERVAL, DEF_CLASSIC_INTERVAL);
    }

    public int getScanMode() {
        return prefs.getInt(K_SCAN_MODE, DEF_SCAN_MODE);
    }

    public boolean isClassicEnabled() {
        return prefs.getBoolean(K_CLASSIC_ENABLED, DEF_CLASSIC_ENABLED);
    }

    public boolean isBleEnabled() {
        return prefs.getBoolean(K_BLE_ENABLED, DEF_BLE_ENABLED);
    }

    /** 保存全部配置 */
    public void save(int rssiThreshold, int stableCount, int classicInterval,
                     int scanMode, boolean classicEnabled, boolean bleEnabled) {
        prefs.edit()
            .putInt(K_RSSI_THRESHOLD, rssiThreshold)
            .putInt(K_STABLE_COUNT, stableCount)
            .putInt(K_CLASSIC_INTERVAL, classicInterval)
            .putInt(K_SCAN_MODE, scanMode)
            .putBoolean(K_CLASSIC_ENABLED, classicEnabled)
            .putBoolean(K_BLE_ENABLED, bleEnabled)
            .apply();
    }

    /** 恢复默认 */
    public void reset() {
        prefs.edit()
            .putInt(K_RSSI_THRESHOLD, DEF_RSSI_THRESHOLD)
            .putInt(K_STABLE_COUNT, DEF_STABLE_COUNT)
            .putInt(K_CLASSIC_INTERVAL, DEF_CLASSIC_INTERVAL)
            .putInt(K_SCAN_MODE, DEF_SCAN_MODE)
            .putBoolean(K_CLASSIC_ENABLED, DEF_CLASSIC_ENABLED)
            .putBoolean(K_BLE_ENABLED, DEF_BLE_ENABLED)
            .apply();
    }

    public static String scanModeName(int mode) {
        switch (mode) {
            case 0: return "低延迟（最灵敏）";
            case 1: return "平衡";
            case 2: return "低功耗（省电）";
            default: return "未知";
        }
    }
}