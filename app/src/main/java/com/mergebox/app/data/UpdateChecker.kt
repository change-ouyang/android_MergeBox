package com.mergebox.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * App 内检查更新 + 高速断点续传下载。
 *
 * 策略：
 * 1. 下载前并发用 256 KB Range 探测各候选源，按真实持续速度排序（不依赖写死顺序）；
 * 2. 确定最优源后走单流下载（避免多路并发触发公共代理 429 限流），
 *    同时内置低速熔断（5 秒均速低于阈值即刻换源）；
 * 3. 全程写入 `.part` 临时文件并在换源/断连时通过 `Range: bytes=<offset>-` 断点续传，
 *    校验 `Content-Range` 起始字节与最终文件大小，完成后再原子重命名。
 */
object UpdateChecker {

    private const val OWNER_REPO = "change-ouyang/android_MergeBox"
    private const val API_LATEST = "https://api.github.com/repos/$OWNER_REPO/releases/latest"
    private const val RAW_VERSION =
        "https://raw.githubusercontent.com/$OWNER_REPO/main/docs/version.json"

    /**
     * 候选加速前缀（空串 = 直连 GitHub）。
     * 基于 2026-12 实测结果移除不可达/429 节点，但实际下载顺序由并发测速动态决定。
     */
    internal val MIRRORS = listOf(
        "https://ghproxy.net/",
        "https://hk.gh-proxy.com/",
        "https://edgeone.gh-proxy.com/",
        "https://gh-proxy.com/",
        "",
    )

    private const val MIN_APK_BYTES = 1_000_000L
    private const val PROBE_BYTES = 256 * 1024L
    private const val STALL_WINDOW_MS = 5_000L
    private const val PASS1_MIN_BPS = 30 * 1024L
    private const val PASS2_MIN_BPS = 5 * 1024L
    private const val READ_BUF_BYTES = 64 * 1024

    private val probeClient: OkHttpClient by lazy {
        Http.client.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    private val dlClient: OkHttpClient by lazy {
        Http.client.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    data class Latest(
        val versionCode: Int,
        val versionName: String,
        val apkUrl: String,
        val sizeBytes: Long,
    )

    data class DownloadProgress(
        val percent: Int,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val speedBps: Long,
        val sourceLabel: String,
        val sourceUrl: String,
    )

    private data class ProbeResult(
        val mirror: String,
        val totalBytes: Long,
        val bytesPerSec: Long,
    )

    private enum class AttemptResult {
        DONE,
        RETRY_NEXT,
        CANCELLED,
    }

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

        val call = probeClient.newCall(req)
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

    /** 解析 Content-Range 总字节数（例如 `"bytes 0-262143/16893437"` -> `16893437`） */
    internal fun parseTotalSize(contentRange: String?): Long? {
        val s = contentRange?.trim() ?: return null
        val slash = s.lastIndexOf('/')
        if (slash < 0 || slash == s.lastIndex) return null
        val total = s.substring(slash + 1).trim()
        if (total == "*") return null
        return total.toLongOrNull()?.takeIf { it > 0L }
    }

    /** 解析 Content-Range 起始字节（例如 `"bytes 1024-2047/4096"` -> `1024`） */
    internal fun parseRangeStart(contentRange: String?): Long? {
        val m = Regex("""^bytes\s+(\d+)-(\d+)/(\d+|\*)$""", RegexOption.IGNORE_CASE)
            .matchEntire(contentRange?.trim().orEmpty()) ?: return null
        return m.groupValues[1].toLongOrNull()
    }

    /** 镜像前缀转短名称（仅用于 UI/通知展示） */
    internal fun mirrorLabel(mirror: String): String {
        if (mirror.isBlank()) return "GitHub"
        return mirror
            .removePrefix("https://")
            .removePrefix("http://")
            .trimEnd('/')
            .substringBefore('/')
    }

    /** 速度格式化（B/s -> KB/s / MB/s） */
    internal fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "--"
        return when {
            bytesPerSec >= 1024L * 1024L ->
                String.format(Locale.US, "%.2f MB/s", bytesPerSec / (1024.0 * 1024.0))
            bytesPerSec >= 1024L ->
                String.format(Locale.US, "%.0f KB/s", bytesPerSec / 1024.0)
            else -> "$bytesPerSec B/s"
        }
    }

    internal fun buildMirrorUrl(mirror: String, rawUrl: String): String =
        if (mirror.isEmpty()) rawUrl else mirror + rawUrl

    /** API 不通时的兜底：读仓库里 CI 生成的 version.json（可直连或走镜像） */
    private fun checkViaVersionJson(): Latest? {
        for (mirror in MIRRORS) {
            val url = buildMirrorUrl(mirror, RAW_VERSION)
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

    /**
     * 并发测速选源 + 单流断点续传 + 低速熔断换源。
     *
     * 调用方需在前台服务等保活环境内执行，并传入 [isCancelled] 以支持随时中断。
     */
    suspend fun download(
        url: String,
        dest: File,
        expectedSize: Long = 0L,
        isCancelled: () -> Boolean = { false },
        onRankedBestUrl: (String) -> Unit = {},
        onProgress: (DownloadProgress) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        val dir = dest.parentFile ?: return@withContext false
        dir.mkdirs()

        // 清理其它旧版本的 .part 文件，避免占空间
        dir.listFiles()?.forEach { file ->
            if (file.name.endsWith(".part") && file.name != "${dest.name}.part") {
                runCatching { file.delete() }
            }
        }

        val partFile = File(dir, "${dest.name}.part")
        var knownTotal = expectedSize.takeIf { it > 0L } ?: 0L

        // 若本地已有完整成品包（例如上次下载完但用户未完成安装），直接复用
        if (dest.exists() && knownTotal > 0L && dest.length() == knownTotal) {
            onProgress(
                DownloadProgress(
                    percent = 100,
                    downloadedBytes = knownTotal,
                    totalBytes = knownTotal,
                    speedBps = 0L,
                    sourceLabel = "本地缓存",
                    sourceUrl = buildMirrorUrl(MIRRORS.first(), url),
                ),
            )
            return@withContext true
        }

        if (isCancelled()) return@withContext false

        // 1. 并发测速选出当前最快的镜像顺序
        val probes = probeMirrors(url, isCancelled)
        if (isCancelled()) return@withContext false

        for (probe in probes) {
            if (knownTotal <= 0L && probe.totalBytes > 0L) {
                knownTotal = probe.totalBytes
            }
        }

        val rankedMirrors = if (probes.isNotEmpty()) {
            probes.map { it.mirror } + MIRRORS.filterNot { m -> probes.any { it.mirror == m } }
        } else {
            MIRRORS
        }
        onRankedBestUrl(buildMirrorUrl(rankedMirrors.first(), url))

        // 2. 两轮尝试：第 1 轮严格熔断（< 30 KB/s 立刻换源），第 2 轮放宽保底（< 5 KB/s）
        val thresholds = listOf(PASS1_MIN_BPS, PASS2_MIN_BPS)
        for (minBps in thresholds) {
            for (mirror in rankedMirrors) {
                if (isCancelled()) return@withContext false
                val fullUrl = buildMirrorUrl(mirror, url)
                val label = mirrorLabel(mirror)
                val attempt = tryDownloadResumable(
                    url = fullUrl,
                    sourceLabel = label,
                    partFile = partFile,
                    knownTotal = knownTotal,
                    minBytesPerSec = minBps,
                    isCancelled = isCancelled,
                    onTotalDiscovered = { discovered ->
                        if (discovered > 0L) knownTotal = discovered
                    },
                    onProgress = onProgress,
                )
                when (attempt) {
                    AttemptResult.DONE -> {
                        val finalLen = partFile.length()
                        val sizeOk = if (knownTotal > 0L) {
                            finalLen == knownTotal
                        } else {
                            finalLen >= MIN_APK_BYTES
                        }
                        if (!sizeOk) {
                            // 大小不符，清理后继续下一源
                            partFile.delete()
                            continue
                        }
                        if (dest.exists()) dest.delete()
                        if (partFile.renameTo(dest)) {
                            onProgress(
                                DownloadProgress(
                                    percent = 100,
                                    downloadedBytes = finalLen,
                                    totalBytes = if (knownTotal > 0L) knownTotal else finalLen,
                                    speedBps = 0L,
                                    sourceLabel = label,
                                    sourceUrl = fullUrl,
                                ),
                            )
                            return@withContext true
                        }
                        // renameTo 失败兜底复制
                        partFile.copyTo(dest, overwrite = true)
                        partFile.delete()
                        return@withContext dest.length() == finalLen
                    }
                    AttemptResult.CANCELLED -> return@withContext false
                    AttemptResult.RETRY_NEXT -> Unit
                }
            }
        }
        false
    }

    private suspend fun probeMirrors(
        rawUrl: String,
        isCancelled: () -> Boolean,
    ): List<ProbeResult> = coroutineScope {
        MIRRORS.map { mirror ->
            async(Dispatchers.IO) {
                if (isCancelled()) return@async null
                probeOne(mirror, buildMirrorUrl(mirror, rawUrl))
            }
        }.awaitAll()
            .filterNotNull()
            .sortedByDescending { it.bytesPerSec }
    }

    private fun probeOne(mirror: String, fullUrl: String): ProbeResult? = runCatching {
        val req = Request.Builder()
            .url(fullUrl)
            .header("User-Agent", Http.UA)
            .header("Range", "bytes=0-${PROBE_BYTES - 1}")
            .build()

        val call = probeClient.newCall(req)
        call.timeout().timeout(8, TimeUnit.SECONDS)

        val startNs = System.nanoTime()
        call.execute().use { r ->
            if (!r.isSuccessful) return@use null
            val ct = r.header("Content-Type").orEmpty()
            if (ct.contains("text/html", ignoreCase = true)) return@use null
            val body = r.body ?: return@use null

            val total = if (r.code == 206) {
                parseTotalSize(r.header("Content-Range")) ?: 0L
            } else {
                body.contentLength().takeIf { it > 0L } ?: 0L
            }

            var received = 0L
            val buf = ByteArray(16 * 1024)
            body.byteStream().use { input ->
                while (received < PROBE_BYTES) {
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), PROBE_BYTES - received).toInt())
                    if (n <= 0) break
                    received += n
                }
            }
            if (r.code != 206) call.cancel()
            if (received < 64 * 1024L) return@use null

            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            val bps = received * 1000L / elapsedMs
            ProbeResult(mirror = mirror, totalBytes = total, bytesPerSec = bps)
        }
    }.getOrNull()

    private fun tryDownloadResumable(
        url: String,
        sourceLabel: String,
        partFile: File,
        knownTotal: Long,
        minBytesPerSec: Long,
        isCancelled: () -> Boolean,
        onTotalDiscovered: (Long) -> Unit,
        onProgress: (DownloadProgress) -> Unit,
    ): AttemptResult {
        if (isCancelled()) return AttemptResult.CANCELLED

        val existing = if (partFile.exists()) partFile.length() else 0L
        if (knownTotal > 0L && existing == knownTotal) {
            return AttemptResult.DONE
        }
        val resumeFrom = if (knownTotal > 0L && existing > knownTotal) {
            partFile.delete()
            0L
        } else {
            existing
        }

        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", Http.UA)
        if (resumeFrom > 0L) {
            reqBuilder.header("Range", "bytes=$resumeFrom-")
        }

        val call = dlClient.newCall(reqBuilder.build())
        // 靠 STALL_WINDOW_MS 慢速熔断控制，这里给足总时间以兼容大文件或慢网络
        call.timeout().timeout(600, TimeUnit.SECONDS)

        return try {
            call.execute().use { r ->
                if (isCancelled()) return AttemptResult.CANCELLED

                if (r.code == 416) {
                    // Range 越界：若刚好等于已知总长则已完成，否则清空重来
                    if (knownTotal > 0L && resumeFrom >= knownTotal) {
                        return AttemptResult.DONE
                    }
                    partFile.delete()
                    return AttemptResult.RETRY_NEXT
                }

                if (!r.isSuccessful) return AttemptResult.RETRY_NEXT
                val ct = r.header("Content-Type").orEmpty()
                if (ct.contains("text/html", ignoreCase = true)) return AttemptResult.RETRY_NEXT
                val body = r.body ?: return AttemptResult.RETRY_NEXT

                val isAppend: Boolean
                var totalBytes = knownTotal
                val startOffset: Long

                if (r.code == 206 && resumeFrom > 0L) {
                    val rangeStart = parseRangeStart(r.header("Content-Range"))
                    if (rangeStart != resumeFrom) {
                        // 代理忽略或篡改了 Range 起始位置，绝不能直接追加导致包损坏
                        return AttemptResult.RETRY_NEXT
                    }
                    isAppend = true
                    startOffset = resumeFrom
                    val parsedTotal = parseTotalSize(r.header("Content-Range"))
                    if (parsedTotal != null && parsedTotal > 0L) {
                        totalBytes = parsedTotal
                        onTotalDiscovered(parsedTotal)
                    }
                } else {
                    isAppend = false
                    startOffset = 0L
                    val contentLen = body.contentLength()
                    if (contentLen > 0L) {
                        totalBytes = contentLen
                        onTotalDiscovered(contentLen)
                    }
                }

                var downloaded = startOffset
                var sessionBytes = 0L
                val startNs = System.nanoTime()
                var windowStartNs = startNs
                var windowBytes = 0L
                var lastEmitMs = 0L
                var lastSpeedBps = 0L

                FileOutputStream(partFile, isAppend).buffered(READ_BUF_BYTES).use { out ->
                    body.byteStream().use { input ->
                        val buf = ByteArray(READ_BUF_BYTES)
                        while (true) {
                            if (isCancelled()) {
                                call.cancel()
                                return AttemptResult.CANCELLED
                            }
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            downloaded += n
                            sessionBytes += n
                            windowBytes += n

                            val nowNs = System.nanoTime()
                            val windowMs = (nowNs - windowStartNs) / 1_000_000L
                            if (windowMs >= STALL_WINDOW_MS) {
                                val windowBps = windowBytes * 1000L / windowMs.coerceAtLeast(1L)
                                lastSpeedBps = windowBps
                                // 持续低速则主动熔断，保留 .part 文件切到下一个源续传
                                if (windowBps < minBytesPerSec) {
                                    out.flush()
                                    call.cancel()
                                    return AttemptResult.RETRY_NEXT
                                }
                                windowStartNs = nowNs
                                windowBytes = 0L
                            }

                            val nowMs = nowNs / 1_000_000L
                            if (nowMs - lastEmitMs >= 300L) {
                                lastEmitMs = nowMs
                                val totalElapsedMs = ((nowNs - startNs) / 1_000_000L).coerceAtLeast(1L)
                                val displaySpeed = if (lastSpeedBps > 0L) {
                                    lastSpeedBps
                                } else {
                                    sessionBytes * 1000L / totalElapsedMs
                                }
                                val pct = if (totalBytes > 0L) {
                                    ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 99)
                                } else {
                                    -1
                                }
                                onProgress(
                                    DownloadProgress(
                                        percent = pct,
                                        downloadedBytes = downloaded,
                                        totalBytes = totalBytes,
                                        speedBps = displaySpeed,
                                        sourceLabel = sourceLabel,
                                        sourceUrl = url,
                                    ),
                                )
                            }
                        }
                    }
                }

                if (isCancelled()) return AttemptResult.CANCELLED
                val finalLen = partFile.length()
                val complete = if (totalBytes > 0L) {
                    finalLen == totalBytes
                } else {
                    finalLen >= MIN_APK_BYTES
                }
                if (complete) AttemptResult.DONE else AttemptResult.RETRY_NEXT
            }
        } catch (e: IOException) {
            if (isCancelled()) AttemptResult.CANCELLED else AttemptResult.RETRY_NEXT
        } catch (_: Throwable) {
            if (isCancelled()) AttemptResult.CANCELLED else AttemptResult.RETRY_NEXT
        }
    }

    private fun httpGet(url: String): String? = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", Http.UA)
            .header("Accept", "application/json, text/plain, */*")
            .build()

        val call = probeClient.newCall(req)
        call.timeout().timeout(8, TimeUnit.SECONDS)

        call.execute().use { r ->
            if (!r.isSuccessful) return@use null
            r.body?.string()?.takeIf { it.isNotBlank() }
        }
    }.getOrNull()
}
