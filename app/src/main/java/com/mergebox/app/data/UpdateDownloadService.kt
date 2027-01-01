package com.mergebox.app.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.mergebox.app.HomeActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 应用更新前台下载服务：
 * 持有 Partial WakeLock + WifiLock 与低打扰进度通知，保证息屏或切后台时下载不中断，
 * 支持通知栏直接取消以及下载完成后自动/点击唤起系统安装器。
 */
class UpdateDownloadService : Service() {

    enum class Status {
        IDLE,
        PROBING,
        DOWNLOADING,
        COMPLETED,
        FAILED,
        CANCELLED,
    }

    data class Snapshot(
        val status: Status = Status.IDLE,
        val versionName: String = "",
        val percent: Int = -1,
        val speedBps: Long = 0L,
        val sourceLabel: String = "",
        val bestUrl: String = "",
        val apkPath: String? = null,
        val error: String? = null,
        val eventId: Long = 0L,
    )

    companion object {
        private const val CHANNEL_ID = "update_download"
        private const val PROGRESS_NOTIFY_ID = 1001
        private const val DONE_NOTIFY_ID = 1002

        private const val ACTION_START = "com.mergebox.app.action.UPDATE_START"
        private const val ACTION_CANCEL = "com.mergebox.app.action.UPDATE_CANCEL"

        private const val EXTRA_VERSION = "version"
        private const val EXTRA_URL = "url"
        private const val EXTRA_SIZE = "size"

        private val _state = MutableStateFlow(Snapshot())
        val state: StateFlow<Snapshot> = _state.asStateFlow()

        private var nextEventId = 0L

        fun start(context: Context, latest: UpdateChecker.Latest): Boolean = runCatching {
            val intent = Intent(context, UpdateDownloadService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_VERSION, latest.versionName)
                putExtra(EXTRA_URL, latest.apkUrl)
                putExtra(EXTRA_SIZE, latest.sizeBytes)
            }
            ContextCompat.startForegroundService(context, intent)
            true
        }.getOrDefault(false)

        fun cancel(context: Context) {
            runCatching {
                val intent = Intent(context, UpdateDownloadService::class.java).apply {
                    action = ACTION_CANCEL
                }
                context.startService(intent)
            }
        }

        fun reset() {
            val cur = _state.value
            if (cur.status != Status.PROBING && cur.status != Status.DOWNLOADING) {
                _state.value = Snapshot(eventId = ++nextEventId)
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null
    private val cancelled = AtomicBoolean(false)
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var lastNotifyAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                cancelled.set(true)
                downloadJob?.cancel()
                updateState(
                    _state.value.copy(
                        status = Status.CANCELLED,
                        percent = -1,
                        speedBps = 0L,
                        eventId = ++nextEventId,
                    ),
                )
                stopAndRelease()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val version = intent.getStringExtra(EXTRA_VERSION).orEmpty()
                val apkUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
                val size = intent.getLongExtra(EXTRA_SIZE, 0L)
                if (version.isBlank() || apkUrl.isBlank()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (downloadJob?.isActive == true) {
                    return START_NOT_STICKY
                }
                if (!enterForeground(version, "正在测速选源…", -1)) {
                    updateState(
                        Snapshot(
                            status = Status.FAILED,
                            versionName = version,
                            bestUrl = apkUrl,
                            error = "无法启动后台下载服务，请点击「浏览器下载」",
                            eventId = ++nextEventId,
                        ),
                    )
                    stopSelf()
                    return START_NOT_STICKY
                }
                beginDownload(version, apkUrl, size)
                return START_NOT_STICKY
            }
            else -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
    }

    private fun enterForeground(version: String, content: String, percent: Int): Boolean {
        return runCatching {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
            ServiceCompat.startForeground(
                this,
                PROGRESS_NOTIFY_ID,
                buildProgressNotification(version, content, percent),
                type,
            )
            true
        }.getOrDefault(false)
    }

    private fun beginDownload(version: String, apkUrl: String, size: Long) {
        cancelled.set(false)
        acquireLocks()
        updateState(
            Snapshot(
                status = Status.PROBING,
                versionName = version,
                percent = 0,
                bestUrl = apkUrl,
                eventId = ++nextEventId,
            ),
        )

        val dest = File(cacheDir, "update/MergeBox-$version.apk")

        downloadJob = scope.launch {
            try {
                var bestUrl = apkUrl
                val ok = UpdateChecker.download(
                    url = apkUrl,
                    dest = dest,
                    expectedSize = size,
                    isCancelled = { cancelled.get() },
                    onRankedBestUrl = { url ->
                        bestUrl = url
                        updateState(
                            _state.value.copy(
                                status = Status.DOWNLOADING,
                                bestUrl = url,
                            ),
                        )
                    },
                    onProgress = { p ->
                        if (cancelled.get()) return@download
                        val speedStr = UpdateChecker.formatSpeed(p.speedBps)
                        val pctText = if (p.percent >= 0) "${p.percent}%" else "下载中"
                        updateState(
                            _state.value.copy(
                                status = Status.DOWNLOADING,
                                percent = p.percent,
                                speedBps = p.speedBps,
                                sourceLabel = p.sourceLabel,
                                bestUrl = p.sourceUrl.ifBlank { bestUrl },
                            ),
                        )
                        val now = System.currentTimeMillis()
                        if (now - lastNotifyAt >= 450L || p.percent == 100) {
                            lastNotifyAt = now
                            notifyProgress(version, "$pctText · $speedStr · ${p.sourceLabel}", p.percent)
                        }
                    },
                )

                if (cancelled.get()) return@launch

                if (ok && dest.exists()) {
                    val installStarted = ApkInstaller.install(this@UpdateDownloadService, dest)
                    updateState(
                        _state.value.copy(
                            status = Status.COMPLETED,
                            percent = 100,
                            speedBps = 0L,
                            bestUrl = bestUrl,
                            apkPath = dest.absolutePath,
                            error = if (installStarted) null else "唤起安装器失败，请允许「安装未知应用」后重试",
                            eventId = ++nextEventId,
                        ),
                    )
                    postCompleteNotification(version, dest)
                } else {
                    updateState(
                        _state.value.copy(
                            status = Status.FAILED,
                            percent = -1,
                            speedBps = 0L,
                            bestUrl = bestUrl,
                            error = "所有源下载失败，可重试或点击「浏览器下载」",
                            eventId = ++nextEventId,
                        ),
                    )
                    postFailureNotification(version)
                }
            } finally {
                stopAndRelease()
            }
        }
    }

    private fun updateState(snapshot: Snapshot) {
        _state.value = snapshot
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val ch = NotificationChannel(
            CHANNEL_ID,
            "应用更新下载",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "后台下载 MergeBox 更新包并保持息屏不断流"
            setShowBadge(false)
        }
        nm.createNotificationChannel(ch)
    }

    private fun buildProgressNotification(
        version: String,
        content: String,
        percent: Int,
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, HomeActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val cancelIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, UpdateDownloadService::class.java).apply {
                action = ACTION_CANCEL
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val indeterminate = percent < 0
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("正在下载 MergeBox v$version")
            .setContentText(content)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent.coerceIn(0, 100), indeterminate)
            .setContentIntent(openIntent)
            .addAction(0, "取消", cancelIntent)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun notifyProgress(version: String, content: String, percent: Int) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching {
            nm.notify(PROGRESS_NOTIFY_ID, buildProgressNotification(version, content, percent))
        }
    }

    private fun postCompleteNotification(version: String, apk: File) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val authority = "${packageName}.fileprovider"
        val apkUri: Uri = runCatching {
            FileProvider.getUriForFile(this, authority, apk)
        }.getOrNull() ?: return

        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pi = PendingIntent.getActivity(
            this,
            2,
            installIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val note = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("MergeBox v$version 下载完成")
            .setContentText("点击安装更新")
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { nm.notify(DONE_NOTIFY_ID, note) }
    }

    private fun postFailureNotification(version: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val openIntent = PendingIntent.getActivity(
            this,
            3,
            Intent(this, HomeActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val note = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("MergeBox v$version 下载失败")
            .setContentText("点击返回应用重试或改用浏览器下载")
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        runCatching { nm.notify(DONE_NOTIFY_ID, note) }
    }

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        runCatching {
            if (wakeLock == null) {
                val pm = applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MergeBox:update")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(15 * 60 * 1000L)
            }
        }
        runCatching {
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm?.createWifiLock(mode, "MergeBox:updateWifi")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        }
    }

    private fun releaseLocks() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
    }

    private fun stopAndRelease() {
        releaseLocks()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        cancelled.set(true)
        downloadJob?.cancel()
        releaseLocks()
        scope.cancel()
        super.onDestroy()
    }
}
