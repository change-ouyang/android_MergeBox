package com.mergebox.app.speed;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import com.mergebox.app.BuildConfig;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.InetAddress;
import java.net.URL;

/**
 * 原 Capacitor SpeedServicePlugin 的原生等价实现，并补上 App / Share 的最小子集。
 *
 * <p>JS 侧 bridge.js 暴露 window.Capacitor 兼容接口，www/ 静态页面无需任何改动。
 * 所有失败都尽量以结构化结果回传（保留原生真实异常），便于真机排查 OEM ROM 限制。
 */
public class SpeedBridge {

    private static final int REQ_NOTIFICATIONS = 1001;

    private final Activity activity;
    private final WebView webView;

    public SpeedBridge(Activity activity, WebView webView) {
        this.activity = activity;
        this.webView = webView;
    }

    @JavascriptInterface
    public void call(String plugin, String method, String argsJson, String callbackId) {
        final JSONObject args = parse(argsJson);
        // 咪咕解析走网络，必须离开主线程；其余都是瞬时操作，直接在 UI 线程执行权限/Intent。
        if ("resolveMigu".equals(method) || "rejectMigu".equals(method)) {
            new Thread(() -> execute(plugin, method, args, callbackId), "mb-speed-bridge").start();
        } else {
            activity.runOnUiThread(() -> execute(plugin, method, args, callbackId));
        }
    }

    private void execute(String plugin, String method, JSONObject args, String callbackId) {
        JSONObject result = new JSONObject();
        try {
            dispatch(plugin, method, args, result);
            deliver(callbackId, true, result);
        } catch (Throwable t) {
            // 与原插件保持一致：部分方法把错误放在 result.error 里，其余 reject
            boolean softError = "openExternal".equals(method)
                    || "batteryExempt".equals(method)
                    || "enable".equals(method)
                    || "share".equals(method);
            if (softError) {
                try {
                    result.put("ok", false);
                    result.put("started", false);
                    result.put("exempt", false);
                    result.put("error", t.getClass().getSimpleName() + ": " + t.getMessage());
                    deliver(callbackId, true, result);
                    return;
                } catch (Throwable ignored) { }
            }
            try {
                result.put("message", t.getClass().getSimpleName() + ": " + t.getMessage());
            } catch (Throwable ignored) { }
            deliver(callbackId, false, result);
        }
    }

    private void dispatch(String plugin, String method, JSONObject args, JSONObject r) throws Exception {
        if ("SpeedService".equals(plugin)) {
            switch (method) {
                case "resolveMigu": {
                    String source = args.optString("source", MiguSourceResolver.SOURCE_URL);
                    String mediaUrl = MiguSourceResolver.resolve(source);
                    r.put("url", mediaUrl);
                    // 分片落点 IP/SNI 供「说明」页展示，用户可对照运营商免流白名单
                    String host = new URL(mediaUrl).getHost();
                    JSONArray v4 = new JSONArray();
                    JSONArray v6 = new JSONArray();
                    try {
                        for (InetAddress addr : InetAddress.getAllByName(host)) {
                            (addr.getAddress().length == 4 ? v4 : v6).put(addr.getHostAddress());
                        }
                    } catch (Exception ignored) { }
                    r.put("host", host);
                    r.put("v4", v4);
                    r.put("v6", v6);
                    return;
                }
                case "rejectMigu": {
                    MiguSourceResolver.rejected(
                            args.optString("source", MiguSourceResolver.SOURCE_URL),
                            args.optString("url", ""));
                    return;
                }
                case "openExternal": {
                    String url = args.optString("url", "");
                    if (!url.startsWith("https://") && !url.startsWith("http://")) {
                        throw new IllegalArgumentException("仅支持 http(s) 地址");
                    }
                    Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    activity.startActivity(i);
                    r.put("ok", true);
                    return;
                }
                case "prepPermissions": {
                    requestNotificationsIfNeeded();
                    return;
                }
                case "batteryExempt": {
                    PowerManager pm = (PowerManager) activity.getSystemService(Context.POWER_SERVICE);
                    String pkg = activity.getPackageName();
                    boolean exempt = pm != null && pm.isIgnoringBatteryOptimizations(pkg);
                    r.put("exempt", exempt);
                    if (!exempt && args.optBoolean("ask", false)) {
                        Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:" + pkg));
                        activity.startActivity(i);
                    }
                    return;
                }
                case "enable": {
                    boolean notifGranted = requestNotificationsIfNeeded();
                    try {
                        Intent i = new Intent(activity, SpeedForegroundService.class);
                        if (Build.VERSION.SDK_INT >= 26) {
                            activity.startForegroundService(i);
                        } else {
                            activity.startService(i);
                        }
                        r.put("started", true);
                        r.put("notifGranted", notifGranted);
                    } catch (Throwable t) {
                        r.put("started", false);
                        r.put("error", t.getClass().getSimpleName() + ": " + t.getMessage());
                    }
                    return;
                }
                case "disable": {
                    activity.stopService(new Intent(activity, SpeedForegroundService.class));
                    return;
                }
                case "pumpStart": {
                    boolean ok = SpeedForegroundService.startPump(
                            args.optString("url", ""),
                            (int) parseLong(args.optString("threads"), 4L),
                            parseLong(args.optString("limitBps"), 0L),
                            parseLong(args.optString("budgetBytes"), 0L),
                            parseLong(args.optString("alreadyBytes"), 0L));
                    r.put("started", ok);
                    if (!ok) {
                        r.put("error", args.optString("url", "").isEmpty()
                                ? "url 为空" : "前台服务未运行（可能被 ROM 杀掉或启动失败）");
                    }
                    return;
                }
                case "pumpStop": {
                    r.put("bytes", String.valueOf(SpeedForegroundService.stopPump()));
                    return;
                }
                case "pumpDrain": {
                    r.put("bytes", String.valueOf(SpeedForegroundService.drainPump()));
                    return;
                }
                case "pumpStats": {
                    r.put("running", SpeedForegroundService.isPumpRunning());
                    r.put("bytes", String.valueOf(SpeedForegroundService.pumpBytesNow()));
                    r.put("detached", SpeedForegroundService.isDetached());
                    r.put("baseBytes", String.valueOf(SpeedForegroundService.pumpBaseBytesNow()));
                    return;
                }
                case "detachToHome": {
                    SpeedForegroundService.armPump(
                            args.optString("url", ""),
                            (int) parseLong(args.optString("threads"), 4L),
                            parseLong(args.optString("limitBps"), 0L),
                            parseLong(args.optString("budgetBytes"), 0L),
                            parseLong(args.optString("alreadyBytes"), 0L));
                    boolean ok = SpeedForegroundService.markDetachedFromArmed();
                    r.put("detached", ok);
                    if (ok) {
                        activity.finish();
                    }
                    return;
                }
                case "clearDetached": {
                    SpeedForegroundService.clearDetached();
                    return;
                }
                case "armPump": {
                    SpeedForegroundService.armPump(
                            args.optString("url", ""),
                            (int) parseLong(args.optString("threads"), 4L),
                            parseLong(args.optString("limitBps"), 0L),
                            parseLong(args.optString("budgetBytes"), 0L),
                            parseLong(args.optString("alreadyBytes"), 0L));
                    return;
                }
                case "disarmPump": {
                    r.put("bytes", String.valueOf(SpeedForegroundService.disarmPump()));
                    return;
                }
                default:
                    throw new IllegalArgumentException("未知 SpeedService 方法: " + method);
            }
        }

        if ("App".equals(plugin)) {
            switch (method) {
                case "exitApp": {
                    // 合并包里退出流量消耗器只回到首页，不finish整个应用
                    activity.finish();
                    return;
                }
                case "getInfo": {
                    r.put("name", "MergeBox");
                    r.put("id", activity.getPackageName());
                    r.put("version", BuildConfig.VERSION_NAME);
                    r.put("build", BuildConfig.VERSION_CODE);
                    return;
                }
                default:
                    throw new IllegalArgumentException("未知 App 方法: " + method);
            }
        }

        if ("Share".equals(plugin) && "share".equals(method)) {
            String text = args.optString("text", "");
            String url = args.optString("url", "");
            String body = text.isEmpty() ? url : (url.isEmpty() ? text : text + " " + url);
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, body);
            i.putExtra(Intent.EXTRA_TITLE, args.optString("title", ""));
            activity.startActivity(Intent.createChooser(i, args.optString("dialogTitle", "分享")));
            r.put("ok", true);
            return;
        }

        throw new IllegalArgumentException("未知插件: " + plugin);
    }

    private boolean requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT < 33) {
            return true;
        }
        if (activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) {
            return true;
        }
        activity.requestPermissions(
                new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
        return false;
    }

    private void deliver(String callbackId, boolean ok, JSONObject payload) {
        activity.runOnUiThread(() -> {
            String json;
            try {
                json = payload == null ? "{}" : payload.toString();
            } catch (Throwable t) {
                json = "{}";
            }
            String js = "window.__mergeBoxCallback && window.__mergeBoxCallback("
                    + JSONObject.quote(String.valueOf(callbackId)) + ","
                    + (ok ? "true" : "false") + ","
                    + JSONObject.quote(json) + ")";
            webView.evaluateJavascript(js, null);
        });
    }

    private static JSONObject parse(String s) {
        try {
            return s == null ? new JSONObject() : new JSONObject(s);
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private static long parseLong(String s, long fallback) {
        if (s == null) return fallback;
        try {
            return Long.parseLong(s.trim());
        } catch (Exception e) {
            return fallback;
        }
    }
}
