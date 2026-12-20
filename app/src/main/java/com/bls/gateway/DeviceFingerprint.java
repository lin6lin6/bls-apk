package com.bls.gateway;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.security.MessageDigest;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 设备指纹管理器
 *
 * 核心职责：
 * 1. 从 ScanService 提取的稳定标识（stableId）生成短指纹（8位hex）
 * 2. 持久化指纹↔稳定标识映射，跨重启保持一致
 * 3. 检测载荷变化（同一指纹但 rawData 变了 → 标记 changed）
 * 4. 提供指纹注册表供 UI/服务端查询
 *
 * 指纹生成规则：
 * - SHA-256(stableId) 取前 8 位 hex → 8字符短指纹
 * - 同一 stableId 永远生成同一指纹（确定性）
 * - 不同 stableId 碰撞概率极低（2^-32）
 */
public class DeviceFingerprint {

    private static final String TAG = "BLS-FP";
    private static final String PREFS = "bls_fingerprints";
    private static final String K_PREFIX = "fp_";

    private final SharedPreferences prefs;
    // 运行期缓存：stableId → FingerprintInfo
    private final Map<String, FingerprintInfo> cache = new ConcurrentHashMap<>();

    /** 指纹信息 */
    public static class FingerprintInfo {
        public String fingerprint;   // 8位hex短指纹
        public String stableId;      // 完整稳定标识（广播包提取）
        public String rawMac;        // 原始MAC（随机，仅参考）
        public String name;          // 设备名
        public long firstSeen;       // 首次发现时间戳
        public long lastSeen;        // 最近发现时间戳
        public boolean payloadChanged; // 载荷是否变化（同指纹但 rawData 变了）
        public String lastPayload;   // 上次载荷快照（用于变化检测）
    }

    public DeviceFingerprint(Context ctx) {
        prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        // 启动时从 SharedPreferences 恢复缓存
        restoreCache();
    }

    /** 从稳定标识生成指纹（确定性：同一 stableId → 同一指纹） */
    public static String generate(String stableId) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(stableId.getBytes());
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 4; i++) { // 取前4字节 = 8 hex chars
                sb.append(String.format("%02x", hash[i] & 0xFF));
            }
            return sb.toString();
        } catch (Exception e) {
            // 极端情况：SHA-256 不可用，回退到简单哈希
            return Integer.toHexString(stableId.hashCode()).substring(0, 8);
        }
    }

    /**
     * 注册/更新设备指纹
     * @param stableId  稳定标识（广播包提取）
     * @param rawMac    原始MAC
     * @param name      设备名
     * @param payload   载荷快照（用于变化检测）
     * @return FingerprintInfo
     */
    public FingerprintInfo register(String stableId, String rawMac, String name, String payload) {
        String fp = generate(stableId);

        FingerprintInfo info = cache.get(stableId);
        if (info == null) {
            // 新设备：从持久化恢复或新建
            info = restoreOrCreate(fp, stableId, rawMac, name, payload);
            cache.put(stableId, info);
            Log.d(TAG, "新设备注册: fp=" + fp + " stableId=" + stableId
                + " name=" + name);
        } else {
            // 已有设备：更新时间和载荷变化检测
            info.lastSeen = System.currentTimeMillis();
            if (info.lastPayload != null && !info.lastPayload.equals(payload)) {
                info.payloadChanged = true;
                Log.d(TAG, "载荷变化: fp=" + fp + " old=" + info.lastPayload
                    + " new=" + payload);
            }
            info.lastPayload = payload;
            info.name = name; // 更新名称（可能首次为null后来有值）
            if (rawMac != null) info.rawMac = rawMac;
        }

        // 持久化
        persist(info);
        return info;
    }

    /** 获取指纹信息 */
    public FingerprintInfo get(String stableId) {
        return cache.get(stableId);
    }

    /** 按指纹获取 */
    public FingerprintInfo getByFingerprint(String fingerprint) {
        for (FingerprintInfo info : cache.values()) {
            if (info.fingerprint.equals(fingerprint)) return info;
        }
        return null;
    }

    /** 获取所有已注册设备 */
    public Map<String, FingerprintInfo> getAll() {
        return new ConcurrentHashMap<>(cache);
    }

    /** 清除载荷变化标记 */
    public void clearChanged(String stableId) {
        FingerprintInfo info = cache.get(stableId);
        if (info != null) {
            info.payloadChanged = false;
            persist(info);
        }
    }

    /** 获取指纹列表（供 UI 显示） */
    public java.util.List<FingerprintInfo> getFingerprintList() {
        return new java.util.ArrayList<>(cache.values());
    }

    // ─── 持久化 ───

    private void persist(FingerprintInfo info) {
        String key = K_PREFIX + info.fingerprint;
        prefs.edit()
            .putString(key + "_stableId", info.stableId)
            .putString(key + "_rawMac", info.rawMac != null ? info.rawMac : "")
            .putString(key + "_name", info.name != null ? info.name : "")
            .putLong(key + "_firstSeen", info.firstSeen)
            .putLong(key + "_lastSeen", info.lastSeen)
            .putBoolean(key + "_changed", info.payloadChanged)
            .putString(key + "_payload", info.lastPayload != null ? info.lastPayload : "")
            .apply();
    }

    private FingerprintInfo restoreOrCreate(String fp, String stableId, String rawMac, String name, String payload) {
        String key = K_PREFIX + fp;
        String savedStableId = prefs.getString(key + "_stableId", null);
        if (savedStableId != null) {
            // 从持久化恢复
            FingerprintInfo info = new FingerprintInfo();
            info.fingerprint = fp;
            info.stableId = savedStableId;
            info.rawMac = prefs.getString(key + "_rawMac", "");
            info.name = prefs.getString(key + "_name", name != null ? name : "");
            info.firstSeen = prefs.getLong(key + "_firstSeen", System.currentTimeMillis());
            info.lastSeen = prefs.getLong(key + "_lastSeen", System.currentTimeMillis());
            info.payloadChanged = prefs.getBoolean(key + "_changed", false);
            info.lastPayload = prefs.getString(key + "_payload", payload);
            return info;
        }
        // 新建
        FingerprintInfo info = new FingerprintInfo();
        info.fingerprint = fp;
        info.stableId = stableId;
        info.rawMac = rawMac;
        info.name = name;
        info.firstSeen = System.currentTimeMillis();
        info.lastSeen = System.currentTimeMillis();
        info.payloadChanged = false;
        info.lastPayload = payload;
        return info;
    }

    private void restoreCache() {
        Map<String, ?> all = prefs.getAll();
        for (Map.Entry<String, ?> entry : all.entrySet()) {
            if (entry.getKey().startsWith(K_PREFIX) && entry.getKey().endsWith("_stableId")) {
                String fp = entry.getKey().substring(K_PREFIX.length(), entry.getKey().length() - "_stableId".length());
                String key = K_PREFIX + fp;
                FingerprintInfo info = new FingerprintInfo();
                info.fingerprint = fp;
                info.stableId = (String) entry.getValue();
                info.rawMac = prefs.getString(key + "_rawMac", "");
                info.name = prefs.getString(key + "_name", "");
                info.firstSeen = prefs.getLong(key + "_firstSeen", 0);
                info.lastSeen = prefs.getLong(key + "_lastSeen", 0);
                info.payloadChanged = prefs.getBoolean(key + "_changed", false);
                info.lastPayload = prefs.getString(key + "_payload", "");
                cache.put(info.stableId, info);
            }
        }
        Log.d(TAG, "指纹缓存恢复: " + cache.size() + " 个设备");
    }
}