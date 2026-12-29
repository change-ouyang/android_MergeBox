package com.mergebox.app.speed;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.webkit.WebViewAssetLoader;

import com.mergebox.app.R;

import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 「流量消耗器」页面宿主：WebView 加载原 Capacitor 项目的 www/ 静态资源。
 *
 * <p>两个关键适配取代 Capacitor 运行时：
 * <ul>
 *   <li>bridge.js 注入 window.Capacitor 兼容层，复用 SpeedForegroundService / MiguSourceResolver；</li>
 *   <li>shouldInterceptRequest 把本站资源映射到 assets，并把外部 fetch 代理到原生 HttpURLConnection，
 *       保留流式响应与 Range/Content-Range，绕过 file:// 的 CORS 限制（等价于 CapacitorHttp）。</li>
 * </ul>
 * 因此 www/ 下的 JS 源码一行都不必改。
 */
public class SpeedWebActivity extends Activity {

    private static final String TAG = "MergeBoxSpeed";
    private static final String ASSET_HOST = "appassets.androidplatform.net";
    private static final String BASE_URL = "https://" + ASSET_HOST + "/assets/public/index.html";
    private static final String UA =
            "Mozilla/5.0 (Linux; Android 13; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";

    private WebView webView;
    private WebViewAssetLoader assetLoader;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            assetLoader = new WebViewAssetLoader.Builder()
                    .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                    .build();
            webView = new WebView(this);
            webView.setBackgroundColor(Color.parseColor("#0A0D12"));
            setContentView(webView);

            WebSettings s = webView.getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            s.setAllowFileAccess(false);
            s.setAllowContentAccess(false);
            s.setCacheMode(WebSettings.LOAD_DEFAULT);
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
            s.setUserAgentString(UA);

            webView.addJavascriptInterface(new SpeedBridge(this, webView), "__MergeBoxNative");
            webView.setWebViewClient(new WebViewClient() {
                @Override
                public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                    try {
                        return proxy(request);
                    } catch (Throwable t) {
                        Log.w(TAG, "proxy failed: " + request.getUrl(), t);
                        return errorResponse(502, "Bad Gateway");
                    }
                }
            });
            webView.loadUrl(BASE_URL);
        } catch (Throwable t) {
            // 不闪退：把真实异常直接显示在页面上，方便真机定位 OEM/系统 WebView 问题
            showError(t);
        }
    }

    private void showError(Throwable t) {
        Log.e(TAG, "SpeedWebActivity failed", t);
        ScrollView sv = new ScrollView(this);
        TextView tv = new TextView(this);
        tv.setText("流量消耗器加载异常：\n" + Log.getStackTraceString(t));
        tv.setTextColor(Color.rgb(255, 130, 130));
        tv.setTextSize(12);
        tv.setPadding(24, 48, 24, 24);
        sv.addView(tv);
        setContentView(sv);
    }

    @Override
    public void onBackPressed() {
        if (webView == null) {
            super.onBackPressed();
            return;
        }
        // 页面已登记返回键回调：由 JS 先关浮层，无浮层时先停泵/停服务再调 exitApp() 回到首页
        webView.evaluateJavascript(
                "if (window.__mergeBoxBackHandler) { window.__mergeBoxBackHandler(); true } else { false }",
                value -> {
                    if (!"true".equals(value)) {
                        super.onBackPressed();
                    }
                });
    }

    @Override
    @SuppressWarnings("deprecation")
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.slide_in_left_subtle, R.anim.slide_out_right);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) webView.onResume();
    }

    @Override
    protected void onPause() {
        // 正在测速且处于后台授权期时，不立刻 pause WebView，
        // 让 JS 的 handOffToNative() 顺利完成交棒与停 JS 引擎，避免回调被挂起导致双跑或漏交棒
        if (webView != null && !SpeedForegroundService.isArmedOrActive()) {
            webView.onPause();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            try {
                webView.removeJavascriptInterface("__MergeBoxNative");
            } catch (Throwable ignored) { }
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    /** 本站路径走 assets，其余走原生 HTTP 代理（绕过 CORS，保持流式下载）。 */
    private WebResourceResponse proxy(WebResourceRequest request) {
        URL url;
        try {
            url = new URL(request.getUrl().toString());
        } catch (Exception e) {
            return null;
        }
        String scheme = url.getProtocol();
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            return null;
        }
        if (ASSET_HOST.equalsIgnoreCase(url.getHost()) && assetLoader != null) {
            return assetResponse(request);
        }
        return httpResponse(request, url);
    }

    /** 官方 WebViewAssetLoader 映射 assets，并在 html 头部注入 Capacitor 兼容层。 */
    private WebResourceResponse assetResponse(WebResourceRequest request) {
        Uri uri = request.getUrl();
        WebResourceResponse res = assetLoader.shouldInterceptRequest(uri);
        if (res == null) return errorResponse(404, "Not Found");
        if (uri.getPath() == null || !uri.getPath().endsWith(".html")) return res;
        try {
            InputStream data = res.getData();
            byte[] bytes = data == null ? new byte[0] : readAll(data);
            String html = new String(bytes, "UTF-8")
                    .replace("<head>", "<head><script src=\"bridge.js\"></script>");
            Map<String, String> headers = res.getResponseHeaders() == null
                    ? new HashMap<>() : new HashMap<>(res.getResponseHeaders());
            headers.put("Access-Control-Allow-Origin", "*");
            return new WebResourceResponse("text/html", "UTF-8", 200, "OK", headers,
                    new ByteArrayInputStream(html.getBytes("UTF-8")));
        } catch (IOException e) {
            Log.w(TAG, "asset read failed: " + uri, e);
            return errorResponse(500, "Read Failed");
        }
    }

    /** 透传请求头（含 Range / Referer / User-Agent），以流式响应回传给 WebView 的 fetch。 */
    private WebResourceResponse httpResponse(WebResourceRequest request, URL url) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod(request.getMethod());
            conn.setConnectTimeout(15000);
            // 避免半开/挂死连接永久占住 WebView 代理线程
            conn.setReadTimeout(25000);
            conn.setInstanceFollowRedirects(true);

            Map<String, String> reqHeaders = request.getRequestHeaders();
            if (reqHeaders != null) {
                for (Map.Entry<String, String> h : reqHeaders.entrySet()) {
                    String key = h.getKey();
                    if (key == null || key.equalsIgnoreCase("Host")
                            || key.equalsIgnoreCase("Content-Length")) continue;
                    conn.setRequestProperty(key, h.getValue());
                }
            }
            // HttpURLConnection 会自行解压 gzip；让服务端直接发原始字节，避免 Content-Encoding 失真
            conn.setRequestProperty("Accept-Encoding", "identity");

            int status = conn.getResponseCode();
            InputStream rawBody = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
            final HttpURLConnection activeConn = conn;
            InputStream body = rawBody == null
                    ? new ByteArrayInputStream(new byte[0])
                    : new FilterInputStream(rawBody) {
                        @Override
                        public void close() throws IOException {
                            try {
                                super.close();
                            } finally {
                                activeConn.disconnect();
                            }
                        }
                    };
            if (rawBody == null) {
                conn.disconnect();
            }

            Map<String, String> headers = new HashMap<>();
            Map<String, List<String>> raw = conn.getHeaderFields();
            if (raw != null) {
                for (Map.Entry<String, List<String>> h : raw.entrySet()) {
                    String key = h.getKey();
                    if (key == null) continue;
                    if (key.equalsIgnoreCase("Content-Encoding")
                            || key.equalsIgnoreCase("Transfer-Encoding")) continue;
                    String value = conn.getHeaderField(key);
                    if (value != null) headers.put(key, value);
                }
            }
            headers.put("Access-Control-Allow-Origin", "*");
            headers.put("Access-Control-Expose-Headers", "Content-Length, Content-Range, Accept-Ranges");

            String contentType = conn.getContentType();
            String mime = "application/octet-stream";
            String encoding = "UTF-8";
            if (contentType != null && !contentType.isEmpty()) {
                String[] parts = contentType.split(";");
                mime = parts[0].trim();
                for (int i = 1; i < parts.length; i++) {
                    String p = parts[i].trim();
                    if (p.regionMatches(true, 0, "charset=", 0, 8)) {
                        encoding = p.substring(8).replace("\"", "").trim();
                        if (encoding.isEmpty()) encoding = "UTF-8";
                    }
                }
            }
            String reason = conn.getResponseMessage() == null ? "" : conn.getResponseMessage();
            return new WebResourceResponse(mime, encoding, status, reason, headers, body);
        } catch (IOException e) {
            if (conn != null) conn.disconnect();
            return errorResponse(502, "Bad Gateway");
        }
    }

    private static WebResourceResponse errorResponse(int status, String reason) {
        Map<String, String> headers = new HashMap<>();
        headers.put("Access-Control-Allow-Origin", "*");
        return new WebResourceResponse("text/plain", "UTF-8", status, reason, headers,
                new ByteArrayInputStream(new byte[0]));
    }

    private static byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[16 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }
}
