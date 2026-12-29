package com.mergebox.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * App 内检查更新 + 下载。
 *
 * 与 android_pstation 保持一致的简单单流多源策略（不发 Range、不做并发分片，
 * 避免部分代理对 Range 请求限速/超时）：
 *   版本查询：GitHub API → raw version.json（经镜像回退）
 *   下载：直连 → gh-proxy.com → gh-proxy.org → hk.gh-proxy.com → ghproxy.net
 */
object UpdateChecker {

    private const val OWNER_REPO = "change-ouyang/android_MergeBox"
    private const val API_LATEST = "https://api.github.com/repos/$OWNER_REPO/releases/latest"
    private const val RAW_VERSION =
        "https://raw.githubusercontent.com/$OWNER_REPO/main/docs/version.json"

    /** 空串表示直连；其余按「镜像前缀 + 原始 URL」拼接 */
    private val MIRRORS = listOf(
        "",
        "https://gh-proxy.com/",
        "https://gh-proxy.org/",
        "https://hk.gh-proxy.com/",
        "https://ghproxy.net/",
    )

    private const val MIN_APK_BYTES = 1_000_000L

    private val dlClient: OkHttpClient by lazy {
        Http.client.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    data class Latest(
        val versionCode: Int,
        val versionName: String,
        val apkUrl: String,
        val sizeBytes: Long,
    )

    /** 查最新版；全部通道失败返回 null */
    suspend fun check(): Latest? = withContext(Dispatchers.IO) {
        checkViaApi() ?: checkViaVersionJson()
    }

    private fun checkViaApi(): Latest? = runCatching {
        val req = Request.Builder()
            .url(API_LATEST)
            .header("User-Agent", Http.UA)
            .header("Accept", "application/vnd.github+json")
            .build()

        val call = dlClient.newCall(req)
        call.timeout().timeout(8, TimeUnit.SECONDS)

        call.execute().use { r ->
            if (!r.isSuccessful) return@use null
            val body = r.body?.string().orEmpty()
            if (body.isBlank()) return@use null

            val json = JSONObject(body)
            val tag = json.optString("tag_name").trim()
            if (tag.isEmpty()) return@use null

            val versionName = tag.removePrefix("v")
            val versionCode = versionCodeOf(versionName) ?: return@use null

            val assets = json.optJSONArray("assets") ?: return@use null
            var apkUrl = ""
            var size = 0L
            for (i in 0 until assets.length()) {
                val a = assets.optJSONObject(i) ?: continue
                val name = a.optString("name")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    apkUrl = a.optString("browser_download_url")
                    size = a.optLong("size")
                    break
                }
            }
            if (apkUrl.isBlank()) return@use null

            Latest(versionCode, versionName, apkUrl, size)
        }
    }.getOrNull()

    /** 与 tools/next_version.py 一致的三段 versionCode：major*10000 + minor*100 + patch */
    internal fun versionCodeOf(version: String): Int? {
        val m = Regex("""^(\d+)\.(\d+)\.(\d+)$""")
            .matchEntire(version.trim().removePrefix("v")) ?: return null
        val major = m.groupValues[1].toIntOrNull() ?: return null
        val minor = m.groupValues[2].toIntOrNull() ?: return null
        val patch = m.groupValues[3].toIntOrNull() ?: return null
        if (major > 99 || minor > 99 || patch > 99) return null
        return major * 10000 + minor * 100 + patch
    }

    /** API 不通时的兜底：读仓库里 CI 生成的 version.json（可直连或走镜像） */
    private fun checkViaVersionJson(): Latest? {
        for (mirror in MIRRORS) {
            val url = if (mirror.isEmpty()) RAW_VERSION else mirror + RAW_VERSION
            val body = httpGet(url) ?: continue

            val json = runCatching { JSONObject(body) }.getOrNull() ?: continue
            val code = json.optInt("versionCode", 0)
            val name = json.optString("versionName").trim()
            val apk = json.optString("apk").trim()
            if (code <= 0 || name.isEmpty() || apk.isEmpty()) continue

            return Latest(
                versionCode = code,
                versionName = name,
                apkUrl = "https://github.com/$OWNER_REPO/releases/download/v$name/$apk",
                sizeBytes = 0L,
            )
        }
        return null
    }

    /** 下载 APK：单流多源依次尝试，成功后大小校验，防镜像返回错误页 */
    suspend fun download(
        url: String,
        dest: File,
        onProgress: (Int) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        for (mirror in MIRRORS) {
            val full = if (mirror.isEmpty()) url else mirror + url
            if (tryDownload(full, dest, onProgress)) return@withContext true
            dest.delete()
        }
        false
    }

    private fun tryDownload(
        url: String,
        dest: File,
        onProgress: (Int) -> Unit,
    ): Boolean = runCatching {
        dest.parentFile?.mkdirs()

        val req = Request.Builder()
            .url(url)
            .header("User-Agent", Http.UA)
            .build()

        val call = dlClient.newCall(req)
        call.timeout().timeout(120, TimeUnit.SECONDS)

        call.execute().use { r ->
            if (!r.isSuccessful) return@use false
            val ct = r.header("Content-Type").orEmpty()
            if (ct.contains("text/html", ignoreCase = true)) return@use false
            val body = r.body ?: return@use false
            val total = body.contentLength()

            var read = 0L
            var lastPct = -1

            body.byteStream().use { input ->
                dest.outputStream().buffered(64 * 1024).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        read += n
                        if (total > 0) {
                            val pct = ((read * 100) / total).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                }
            }

            // 镜像偶尔返回 200 + 错误页，靠体积兜底
            read >= MIN_APK_BYTES
        }
    }.getOrDefault(false)

    private fun httpGet(url: String): String? = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", Http.UA)
            .header("Accept", "application/json, text/plain, */*")
            .build()

        val call = dlClient.newCall(req)
        call.timeout().timeout(8, TimeUnit.SECONDS)

        call.execute().use { r ->
            if (!r.isSuccessful) return@use null
            r.body?.string()?.takeIf { it.isNotBlank() }
        }
    }.getOrNull()
}
