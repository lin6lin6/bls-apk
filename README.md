# BLS Gateway APK — 室内蓝牙定位网关

原生安卓 APK，替代 Web 网关方案（方案 B）。

## 功能
- BLE 扫描周边信标（前台 Service 保活）
- 批量上报扫描数据到 C 机（`http://192.168.1.200:8080/api/scan`）
- 网关注册/心跳
- 常驻通知栏显示扫描状态

## 编译
本机无 JDK/Android SDK，通过 GitHub Actions 云端编译：
- 推送代码到 `main` 分支触发 `.github/workflows/build-apk.yml`
- 产物：`app-debug.apk`（Artifacts 下载）

## 配置
| 项 | 位置 | 默认值 |
|----|------|--------|
| 服务器地址 | `ScanService.SERVER_URL` | http://192.168.1.200:8080 |
| 网关 ID | `ScanService.GATEWAY_ID` | gw1 |
| 上报间隔 | `ScanService.REPORT_INTERVAL_MS` | 3000ms |

## 权限
- BLUETOOTH_SCAN / BLUETOOTH_CONNECT（Android 12+）
- ACCESS_FINE_LOCATION（Android 6-11）
- FOREGROUND_SERVICE + FOREGROUND_SERVICE_CONNECTED_DEVICE
- POST_NOTIFICATIONS / INTERNET / WAKE_LOCK

## 安装
1. GitHub Actions 编译完成后下载 APK artifact
2. 安装到旧安卓手机（Android 5.0+，minSdk 21）
3. 打开 App → 授予权限 → 点击「开始扫描」