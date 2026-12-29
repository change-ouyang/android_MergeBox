package com.mergebox.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mergebox.app.data.ApkInstaller
import com.mergebox.app.data.UpdateChecker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/**
 * MergeBox 首页的更新检查与下载。
 *
 * 冷启动静默检查：发现新版只在首页标题旁亮小蓝点，不弹框打扰；
 * 点击右上角刷新：弹出新版本对话框（若已知道有新版则立即弹，同时后台复查），
 * 用户确认后下载 APK 并唤起系统安装器。
 */
data class UpdateState(
    val checking: Boolean = false,
    val checkingManual: Boolean = false, // 仅手动刷新时显示「正在检查更新…」提示
    val latest: String = "",         // 非空 = 有新版本，驱动标题旁小蓝点
    val dialog: Boolean = false,    // 是否展示新版本/下载弹框
    val progress: Int = -1,
    val message: String? = null,
)

class UpdateViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private var latestRelease: UpdateChecker.Latest? = null

    init {
        checkUpdate(silent = true)
    }

    /** 点击首页右上角刷新：已知有新版就立刻弹框，同时重新检查一次。 */
    fun onRefresh() {
        if (_state.value.latest.isNotEmpty()) {
            _state.update { it.copy(dialog = true) }
        }
        checkUpdate(silent = false)
    }

    fun checkUpdate(silent: Boolean = false) {
        if (_state.value.checking) return
        _state.update { it.copy(checking = true, checkingManual = !silent) }

        viewModelScope.launch {
            val latest = UpdateChecker.check()
            val current = BuildConfig.VERSION_CODE

            when {
                latest == null -> {
                    latestRelease = null
                    _state.update {
                        it.copy(
                            checking = false,
                            checkingManual = false,
                            latest = "",
                            dialog = false,
                            message = if (silent) null else "检查更新失败，检查网络后重试",
                        )
                    }
                }
                latest.versionCode <= current -> {
                    latestRelease = null
                    _state.update {
                        it.copy(
                            checking = false,
                            checkingManual = false,
                            latest = "",
                            dialog = false,
                            message = if (silent) null else "已是最新版本 v${BuildConfig.VERSION_NAME}",
                        )
                    }
                }
                else -> {
                    latestRelease = latest
                    _state.update {
                        it.copy(
                            checking = false,
                            checkingManual = false,
                            latest = latest.versionName,
                            dialog = !silent,
                            progress = -1,
                        )
                    }
                }
            }
        }
    }

    fun downloadUpdate() {
        val latest = latestRelease ?: return
        if (_state.value.progress in 0..99) return
        _state.update { it.copy(dialog = true, progress = 0, message = null) }

        viewModelScope.launch {
            val app = getApplication<Application>()
            val dest = File(app.cacheDir, "update/MergeBox-${latest.versionName}.apk")

            val ok = UpdateChecker.download(latest.apkUrl, dest) { pct ->
                _state.update { it.copy(progress = pct) }
            }
            if (!ok) {
                _state.update { it.copy(progress = -1, message = "下载失败，检查网络后重试") }
                return@launch
            }

            _state.update { it.copy(progress = 100) }
            val started = ApkInstaller.install(app, dest)
            _state.update {
                it.copy(
                    progress = -1,
                    latest = if (started) "" else it.latest,
                    dialog = !started,
                    message = if (started) null else "唤起安装器失败，请允许「安装未知应用」后重试",
                )
            }
        }
    }

    /** 关闭弹框但保留小蓝点，随时还能点刷新再看。 */
    fun dismissUpdate() {
        _state.update { it.copy(dialog = false, progress = -1) }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }
}
