package com.bls.gateway;

import android.app.Application;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.util.Log;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * 全局崩溃捕获器：
 * 任何未捕获异常（启动闪退/运行崩溃）都会把完整堆栈 + 设备信息
 * 写到 应用专属外部目录 bls_crash.log，用户闪退后可直接把该文件发给 C 机定位。
 * 同时输出 Logcat（tag=BLS-CRASH），便于连 adb 时抓取。
 */
public class BlsApplication extends Application {

    private static final String TAG = "BLS-CRASH";
    private static File crashLogFile;
    private static String appVersion = "unknown";

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            appVersion = pi.versionName + " (code " + pi.versionCode + ")";
        } catch (Exception e) {
            appVersion = "unknown";
        }

        // 崩溃日志文件：优先应用专属外部目录（用户文件管理器可见，无需存储权限）
        try {
            File dir = getExternalFilesDir(null);
            if (dir == null) dir = getFilesDir();
            crashLogFile = new File(dir, "bls_crash.log");
        } catch (Exception e) {
            crashLogFile = null;
        }

        // 启动标记：每次进程启动都追加一行，便于区分"启动即崩"还是"运行中崩"
        appendToFile("\n========== APP START ==========\n"
            + "time=" + now() + "\n"
            + "version=" + appVersion + "\n"
            + "device=" + Build.MANUFACTURER + " " + Build.MODEL
            + " / Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n");
        Log.d(TAG, "APP START version=" + appVersion
            + " device=" + Build.MODEL + " api=" + Build.VERSION.SDK_INT);

        // 接管全局未捕获异常
        Thread.UncaughtExceptionHandler defaultHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            Log.e(TAG, "未捕获异常（闪退）", throwable);
            String stack = stackTraceToString(throwable);
            String record = "\n========== CRASH ==========\n"
                + "time=" + now() + "\n"
                + "thread=" + thread.getName() + "\n"
                + "exception=" + throwable.getClass().getName() + "\n"
                + "message=" + throwable.getMessage() + "\n"
                + "version=" + appVersion + "\n"
                + "device=" + Build.MANUFACTURER + " " + Build.MODEL
                + " / Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n"
                + "---- stack ----\n" + stack + "\n";
            appendToFile(record);
            Log.e(TAG, record);
            // 交给默认处理器，让系统按正常方式结束进程
            if (defaultHandler != null) {
                defaultHandler.uncaughtException(thread, throwable);
            }
        });
    }

    private static String now() {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US);
        sdf.setTimeZone(TimeZone.getDefault());
        return sdf.format(new Date());
    }

    private static String stackTraceToString(Throwable t) {
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }

    private static void appendToFile(String content) {
        try {
            if (crashLogFile == null) return;
            File parent = crashLogFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            FileWriter fw = new FileWriter(crashLogFile, true);
            fw.write(content);
            fw.close();
        } catch (Exception ignored) {
            // 写日志失败不影响主流程
        }
    }
}
