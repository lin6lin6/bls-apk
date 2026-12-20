package com.bls.gateway;

import java.util.ArrayList;
import java.util.List;

/**
 * ScanService 静态持有者：桥接 UI 与 Service 实例。
 * Service 启动时注册自身，销毁时注销。
 * UI 通过静态方法获取扫描结果列表和标注数据。
 */
public class ScanServiceHolder {

    private static ScanService instance;

    public static void register(ScanService svc) {
        instance = svc;
    }

    public static void unregister() {
        instance = null;
    }

    public static List<ScanAdapter.ScanResult> getResults() {
        if (instance == null) return null;
        List<ScanService.ScanItem> items = instance.getLatestResults();
        if (items == null) return null;
        List<ScanAdapter.ScanResult> results = new ArrayList<>();
        for (ScanService.ScanItem item : items) {
            ScanAdapter.ScanResult r = new ScanAdapter.ScanResult();
            r.mac = item.mac;
            r.rawMac = item.rawMac;
            r.name = item.name;
            r.rssi = item.rssi;
            r.personName = item.personName;
            r.fingerprint = item.fingerprint;
            r.payloadChanged = item.payloadChanged;
            results.add(r);
        }
        return results;
    }

    public static void setLabel(String mac, String personName) {
        if (instance != null) instance.setLabel(mac, personName);
    }

    public static String exportCsv() {
        if (instance == null) return null;
        return instance.exportCsv();
    }
}