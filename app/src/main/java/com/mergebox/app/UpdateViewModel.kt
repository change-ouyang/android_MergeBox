package com.mergebox.app

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mergebox.app.data.UpdateChecker
import com.mergebox.app.data.UpdateDownloadService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * MergeBox 首页的更新检查与下载状态。
 *
 * 实际下载由 [UpdateDownloadService]（前台服务 + WakeLock/WifiLock）承载，
 * 这里仅订阅其进度流并控制弹窗/外部浏览器兜底。
 */
data class UpdateState(
    val checking: Boolean = false,
    val latest: String = "",         // 非空 = 有新版本，驱动「发现新版本」横幅
    val dialog: Boolean = false,     // 是否展示新版本/下载弹框
    val downloading: Boolean = false,
    val probing: Boolean = false,
    val progress: Int = -1,          // 0..100，-1 表示不确定进度
    val speedText: String = "",
    val sourceLabel: String = "",
    val browserUrl: String = "",
    val message: String? = null,
)

class UpdateViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private var latestRelease: UpdateChecker.Latest? = null
    private var lastHandledEventId: Long = 0L

    init {
        observeDownloadService()
        checkUpdate()
    }

    private fun observeDownloadService() {
        viewModelScope.launch {
            UpdateDownloadService.state.collect { snap ->
                when (snap.status) {
                    UpdateDownloadService.Status.IDLE -> Unit
                    UpdateDownloadService.Status.PROBING -> {
                        _state.update {
                            it.copy(
                                latest = it.latest.ifEmpty { snap.versionName },
                                downloading = true,
                                probing = true,
                                progress = -1,
                                speedText = "",
                                sourceLabel = "",
                                browserUrl = snap.bestUrl.ifBlank { it.browserUrl },
                            )
                        }
                    }
                    UpdateDownloadService.Status.DOWNLOADING -> {
                        _state.update {
                            it.copy(
                                latest = it.latest.ifEmpty { snap.versionName },
                                downloading = true,
                                probing = false,
                                progress = snap.percent,
                                speedText = UpdateChecker.formatSpeed(snap.speedBps),
                                sourceLabel = snap.sourceLabel,
                                browserUrl = snap.bestUrl.ifBlank { it.browserUrl },
                            )
                        }
                    }
                    UpdateDownloadService.Status.COMPLETED -> {
                        if (snap.eventId == lastHandledEventId) return@collect
                        lastHandledEventId = snap.eventId
                        val installOk = snap.error == null
                        _state.update {
                            it.copy(
                                downloading = false,
                                probing = false,
                                progress = -1,
                                speedText = "",
                                latest = if (installOk) "" else it.latest,
                                dialog = if (installOk) false else it.dialog,
                                browserUrl = snap.bestUrl.ifBlank { it.browserUrl },
                                message = snap.error,
                            )
                        }
                    }
                    UpdateDownloadService.Status.FAILED -> {
                        if (snap.eventId == lastHandledEventId) return@collect
                        lastHandledEventId = snap.eventId
                        _state.update {
                            it.copy(
                                downloading = false,
                                probing = false,
                                progress = -1,
                                speedText = "",
                                browserUrl = snap.bestUrl.ifBlank { it.browserUrl },
                                message = snap.error ?: "下载失败，请重试或改用浏览器下载",
                            )
                        }
                    }
                    UpdateDownloadService.Status.CANCELLED -> {
                        if (snap.eventId == lastHandledEventId) return@collect
                        lastHandledEventId = snap.eventId
                        _state.update {
                            it.copy(
                                downloading = false,
                                probing = false,
                                progress = -1,
                                speedText = "",
                                message = "已取消下载",
                            )
                        }
                    }
                }
            }
        }
    }

    /** 点击「发现新版本」横幅弹出更新对话框。 */
    fun openDialog() {
        if (_state.value.latest.isNotEmpty()) {
            _state.update { it.copy(dialog = true) }
        }
    }

    fun checkUpdate() {
        if (_state.value.checking) return
        _state.update { it.copy(checking = true) }

        viewModelScope.launch {
            val latest = UpdateChecker.check()
            val current = BuildConfig.VERSION_CODE

            when {
                latest == null || latest.versionCode <= current -> {
                    latestRelease = null
                    _state.update {
                        if (it.downloading) {
                            it.copy(checking = false)
                        } else {
                            it.copy(checking = false, latest = "", dialog = false)
                        }
                    }
                }
                else -> {
                    latestRelease = latest
                    val defaultBrowserUrl = UpdateChecker.buildMirrorUrl(
                        UpdateChecker.MIRRORS.first(),
                        latest.apkUrl,
                    )
                    _state.update {
                        it.copy(
                            checking = false,
                            latest = latest.versionName,
                            browserUrl = it.browserUrl.ifBlank { defaultBrowserUrl },
                        )
                    }
                }
            }
        }
    }

    fun downloadUpdate() {
        val latest = latestRelease ?: return
        if (_state.value.downloading) return
        _state.update {
            it.copy(
                dialog = true,
                downloading = true,
                probing = true,
                progress = -1,
                speedText = "",
                sourceLabel = "",
                message = null,
            )
        }
        val app = getApplication<Application>()
        if (!UpdateDownloadService.start(app, latest)) {
            _state.update {
                it.copy(
                    downloading = false,
                    probing = false,
                    message = "无法启动后台下载服务，请点击「浏览器下载」",
                )
            }
        }
    }

    fun cancelDownload() {
        UpdateDownloadService.cancel(getApplication())
    }

    fun openInBrowser() {
        val url = _state.value.browserUrl.ifBlank {
            latestRelease?.let { UpdateChecker.buildMirrorUrl(UpdateChecker.MIRRORS.first(), it.apkUrl) }.orEmpty()
        }
        if (url.isBlank()) {
            _state.update { it.copy(message = "暂无可用下载链接") }
            return
        }
        val ctx = getApplication<Application>()
        val ok = runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(intent)
            true
        }.getOrDefault(false)
        if (!ok) {
            _state.update { it.copy(message = "未找到可打开链接的浏览器") }
        }
    }

    /** 关闭弹框但保留横幅与后台下载（息屏/切后台继续下载）。 */
    fun dismissUpdate() {
        _state.update { it.copy(dialog = false) }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }
}
