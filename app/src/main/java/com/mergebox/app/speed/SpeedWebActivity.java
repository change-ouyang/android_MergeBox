package com.mergebox.app.speed;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.res.AssetManager;
import android.os.Bundle;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.annotation.Nullable;

import java.io.ByteArrayInputStream;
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

    private static final String LOCAL_HOST = "mergebox.local";
    private static final String BASE_URL = "https://" + LOCAL_HOST + "/public/index.html";
    private static final String UA =
            "Mozilla/5.0 (Linux; Android 13; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";

    private WebView webView;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        webView = new WebView(this);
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
                return proxy(request);
            }
        });
        webView.loadUrl(BASE_URL);
    }

    @Override
    public void onBackPressed() {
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
    protected void onResume() {
        super.onResume();
        webView.onResume();
    }

    @Override
    protected void onPause() {
        webView.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        webView.removeJavascriptInterface("__MergeBoxNative");
        webView.destroy();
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
        if (LOCAL_HOST.equalsIgnoreCase(url.getHost())) {
            return assetResponse(url.getPath());
        }
        return httpResponse(request, url);
    }

    private WebResourceResponse assetResponse(String path) {
        String clean = path == null ? "" : path.replaceFirst("^/+", "");
        if (clean.isEmpty() || clean.endsWith("/")) clean += "index.html";
        AssetManager assets = getAssets();
        try {
            byte[] bytes;
            try (InputStream in = assets.open(clean)) {
                bytes = readAll(in);
            }
            String mime = mimeOf(clean);
            if ("text/html".equals(mime)) {
                String html = new String(bytes, "UTF-8");
                // 在页面任何脚本之前同步注入 Capacitor 兼容层
                html = html.replace("<head>", "<head><script src=\"/bridge.js\"></script>");
                bytes = html.getBytes("UTF-8");
            }
            Map<String, String> headers = new HashMap<>();
            headers.put("Access-Control-Allow-Origin", "*");
            return new WebResourceResponse(mime, "UTF-8", bytes.length, "OK", headers,
                    new ByteArrayInputStream(bytes));
        } catch (IOException e) {
            return errorResponse(404, "Not Found");
        }
    }

    /** 透传请求头（含 Range / Referer / User-Agent），以流式响应回传给 WebView 的 fetch。 */
    private WebResourceResponse httpResponse(WebResourceRequest request, URL url) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod(request.getMethod());
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(0);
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
            InputStream body = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
            if (body == null) body = new ByteArrayInputStream(new byte[0]);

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
            String encoding = null;
            if (contentType != null && !contentType.isEmpty()) {
                String[] parts = contentType.split(";");
                mime = parts[0].trim();
                for (int i = 1; i < parts.length; i++) {
                    String p = parts[i].trim();
                    if (p.regionMatches(true, 0, "charset=", 0, 8)) {
                        encoding = p.substring(8).replace("\"", "").trim();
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

    private static String mimeOf(String path) {
        String p = path.toLowerCase();
        if (p.endsWith(".html")) return "text/html";
        if (p.endsWith(".css")) return "text/css";
        if (p.endsWith(".js")) return "application/javascript";
        if (p.endsWith(".json")) return "application/json";
        if (p.endsWith(".svg")) return "image/svg+xml";
        if (p.endsWith(".png")) return "image/png";
        if (p.endsWith(".ico")) return "image/x-icon";
        return "application/octet-stream";
    }
}
