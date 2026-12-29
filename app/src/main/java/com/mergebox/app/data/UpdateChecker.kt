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
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * App 内检查更新 + 高速下载。
 *
 * 实测 4 MB 持续下载表现后做的三层优化：
 *   1. 版本检查：API 6 秒超时，兜底 version.json 优先走实测高速镜像；
 *   2. 下载测速选源：并发用 256 KB Range 测真实持续吞吐（避免 64 KB 首包突发的慢/卡死镜像混入）；
 *   3. 4 路分片并发下载 + 慢速熔断：单分片若 5 秒内均速低于 20 KB/s 立刻中断并换下一镜像，
 *      总耗时大幅缩短，绝不卡死在某一个限速代理上。
 */
object UpdateChecker {

    private const val OWNER_REPO = "change-ouyang/android_MergeBox"
    private const val API_LATEST = "https://api.github.com/repos/$OWNER_REPO/releases/latest"
    private const val RAW_VERSION =
        "https://raw.githubusercontent.com/$OWNER_REPO/main/docs/version.json"

    /**
     * 镜像前缀列表（空串 = 直连 GitHub）。
     * 基于 4 MB 持续下载实测筛选：移除会读超时的 gh-proxy.com 与持续仅 ~90 KB/s 的 ghproxy.net。
     */
    private val MIRRORS = listOf(
        "https://gh-proxy.org/",
        "https://hk.gh-proxy.com/",
        "",
        "https://edgeone.gh-proxy.com/",
        "https://ghfile.geekertao.top/",
    )

    private const val MIN_APK_BYTES = 1_000_000L
    private const val PROBE_BYTES = 256 * 1024L
    private const val PARALLEL_MIN_BYTES = 2 * 1024 * 1024L
    private const val CHUNK_COUNT = 4
    private const val CHUNK_RETRY_PER_MIRROR = 1
    private const val STALL_CHECK_MS = 5_000L
    private const val MIN_STALL_BYTES_PER_SEC = 20 * 1024L

    private val dlClient: OkHttpClient by lazy {
        Http.client.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    private val probeClient: OkHttpClient by lazy {
        Http.client.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    data class Latest(
        val versionCode: Int,
        val versionName: String,
        val apkUrl: String,
        val sizeBytes: Long,
    )

    private data class ProbeResult(
        val mirror: String,
        val totalBytes: Long,
        val bytesPerSec: Long,
        val supportsRange: Boolean,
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

        val call = probeClient.newCall(req)
        call.timeout().timeout(6, TimeUnit.SECONDS)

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

    /** 解析 Content-Range（如 "bytes 0-65535/16771182"）中的总字节数 */
    internal fun parseTotalSize(contentRange: String?): Long? {
        val s = contentRange?.trim() ?: return null
        val slash = s.lastIndexOf('/')
        if (slash < 0) return null
        return s.substring(slash + 1).trim().toLongOrNull()?.takeIf { it > 0L }
    }

    /** API 不通时的兜底：按实测镜像优先级读仓库里 CI 生成的 version.json */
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

    /** 下载 APK：256KB 并发测速选源 → 4 路分片并发下载（带慢速熔断）→ 失败自动回退单流 */
    suspend fun download(
        url: String,
        dest: File,
        onProgress: (Int) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        dest.parentFile?.mkdirs()

        // 1. 并发测速探测所有镜像
        val probes = coroutineScope {
            MIRRORS.map { mirror ->
                async { probeMirror(mirror, url) }
            }.awaitAll().filterNotNull().sortedByDescending { it.bytesPerSec }
        }

        val rangeMirrors = probes.filter { it.supportsRange && it.totalBytes >= MIN_APK_BYTES }
        val totalBytes = rangeMirrors.firstOrNull()?.totalBytes ?: 0L

        // 2. 支持 Range 且体积够大时，走 4 路分片并发下载
        if (rangeMirrors.isNotEmpty() && totalBytes >= PARALLEL_MIN_BYTES) {
            if (downloadChunked(url, dest, totalBytes, rangeMirrors, onProgress)) {
                return@withContext true
            }
            dest.delete()
        }

        // 3. 回退：按测速排序 + 剩余镜像单流下载
        val ordered = (probes.map { it.mirror } + MIRRORS).distinct()
        for (mirror in ordered) {
            val full = if (mirror.isEmpty()) url else mirror + url
            if (tryDownloadSingle(full, dest, onProgress)) return@withContext true
            dest.delete()
        }
        false
    }

    /** 用 256 KB Range 请求同时测得镜像真实吞吐与文件总长度 */
    private fun probeMirror(mirror: String, url: String): ProbeResult? = runCatching {
        val full = if (mirror.isEmpty()) url else mirror + url
        val startNs = System.nanoTime()
        val req = Request.Builder()
            .url(full)
            .header("User-Agent", Http.UA)
            .header("Range", "bytes=0-${PROBE_BYTES - 1}")
            .build()

        val call = probeClient.newCall(req)
        call.timeout().timeout(6, TimeUnit.SECONDS)

        call.execute().use { r ->
            if (!r.isSuccessful) return@use null
            val ct = r.header("Content-Type").orEmpty()
            if (ct.contains("text/html", ignoreCase = true)) return@use null

            val body = r.body ?: return@use null
            val is206 = r.code == 206
            val total = if (is206) {
                parseTotalSize(r.header("Content-Range")) ?: 0L
            } else {
                body.contentLength().takeIf { it > 0L } ?: 0L
            }

            var read = 0L
            val buf = ByteArray(16 * 1024)
            body.byteStream().use { input ->
                while (read < PROBE_BYTES) {
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), PROBE_BYTES - read).toInt())
                    if (n <= 0) break
                    read += n
                }
            }
            if (read < 16 * 1024L) return@use null

            val elapsedSec = ((System.nanoTime() - startNs).coerceAtLeast(1L)) / 1_000_000_000.0
            val bps = (read / elapsedSec).toLong().coerceAtLeast(1L)
            ProbeResult(
                mirror = mirror,
                totalBytes = total,
                bytesPerSec = bps,
                supportsRange = is206 && total > 0L,
            )
        }
    }.getOrNull()

    /** 将文件拆成 CHUNK_COUNT 段并发拉取，每段支持慢速熔断与跨镜像重试 */
    private suspend fun downloadChunked(
        url: String,
        dest: File,
        totalBytes: Long,
        ranked: List<ProbeResult>,
        onProgress: (Int) -> Unit,
    ): Boolean = coroutineScope {
        val topSpeed = ranked.first().bytesPerSec
        // 只把速度达到最快镜像 40% 以上的镜像放进并发池，避免慢源拖垮整体
        val fastPool = ranked.filter { it.bytesPerSec >= (topSpeed * 0.40).toLong() }
            .ifEmpty { ranked.take(1) }
        val fallbackPool = ranked.map { it.mirror }

        val chunkSize = (totalBytes + CHUNK_COUNT - 1) / CHUNK_COUNT
        val tempDir = File(dest.parentFile, "${dest.name}.parts").apply {
            deleteRecursively()
            mkdirs()
        }

        val downloaded = AtomicLong(0L)
        val lastPct = AtomicInteger(-1)

        fun reportDelta(delta: Long) {
            val totalNow = downloaded.addAndGet(delta)
            val pct = ((totalNow * 100L) / totalBytes).toInt().coerceIn(0, 99)
            while (true) {
                val prev = lastPct.get()
                if (pct <= prev) break
                if (lastPct.compareAndSet(prev, pct)) {
                    onProgress(pct)
                    break
                }
            }
        }

        try {
            val results = (0 until CHUNK_COUNT).map { idx ->
                val start = idx * chunkSize
                val end = minOf(totalBytes - 1, (idx + 1) * chunkSize - 1)
                val expectedLen = end - start + 1
                val partFile = File(tempDir, "part_$idx")
                val preferredMirror = fastPool[idx % fastPool.size].mirror
                val tryOrder = (listOf(preferredMirror) + fallbackPool).distinct()

                async {
                    var ok = false
                    for (mirror in tryOrder) {
                        repeat(CHUNK_RETRY_PER_MIRROR) {
                            if (ok) return@repeat
                            val full = if (mirror.isEmpty()) url else mirror + url
                            var writtenThisTry = 0L
                            val success = tryDownloadRange(full, start, end, partFile) { n ->
                                writtenThisTry += n
                                reportDelta(n)
                            }
                            if (success && partFile.length() == expectedLen) {
                                ok = true
                            } else {
                                if (writtenThisTry > 0L) downloaded.addAndGet(-writtenThisTry)
                                partFile.delete()
                            }
                        }
                        if (ok) break
                    }
                    ok
                }
            }.awaitAll()

            if (!results.all { it }) return@coroutineScope false

            dest.outputStream().buffered(64 * 1024).use { out ->
                for (idx in 0 until CHUNK_COUNT) {
                    File(tempDir, "part_$idx").inputStream().buffered(64 * 1024).use { input ->
                        input.copyTo(out, 64 * 1024)
                    }
                }
            }
            val finalLen = dest.length()
            if (finalLen == totalBytes && finalLen >= MIN_APK_BYTES) {
                onProgress(100)
                true
            } else {
                false
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun tryDownloadRange(
        url: String,
        start: Long,
        end: Long,
        partFile: File,
        onBytes: (Long) -> Unit,
    ): Boolean = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", Http.UA)
            .header("Range", "bytes=$start-$end")
            .build()

        val call = dlClient.newCall(req)
        call.timeout().timeout(35, TimeUnit.SECONDS)

        call.execute().use { r ->
            if (r.code != 206) return@use false
            val body = r.body ?: return@use false
            val expected = end - start + 1
            var read = 0L
            val startedAt = System.currentTimeMillis()

            body.byteStream().use { input ->
                partFile.outputStream().buffered(64 * 1024).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        read += n
                        onBytes(n.toLong())

                        // 慢速熔断：超过 5 秒均速仍低于 20 KB/s，主动放弃并换源
                        val elapsedMs = System.currentTimeMillis() - startedAt
                        if (elapsedMs >= STALL_CHECK_MS && (read * 1000L / elapsedMs) < MIN_STALL_BYTES_PER_SEC) {
                            return@use false
                        }
                    }
                }
            }
            read == expected
        }
    }.getOrDefault(false)

    private fun tryDownloadSingle(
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
        call.timeout().timeout(90, TimeUnit.SECONDS)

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

            read >= MIN_APK_BYTES
        }
    }.getOrDefault(false)

    private fun httpGet(url: String): String? = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", Http.UA)
            .header("Accept", "application/json, text/plain, */*")
            .build()

        val call = probeClient.newCall(req)
        call.timeout().timeout(6, TimeUnit.SECONDS)

        call.execute().use { r ->
            if (!r.isSuccessful) return@use null
            r.body?.string()?.takeIf { it.isNotBlank() }
        }
    }.getOrNull()
}
