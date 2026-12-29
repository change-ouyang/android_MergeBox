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
 * 冷启动静默检查：发现新版在首页显示「发现新版本」横幅，
 * 点击横幅弹出对话框，确认后下载 APK 并唤起系统安装器。
 */
data class UpdateState(
    val checking: Boolean = false,
    val latest: String = "",         // 非空 = 有新版本，驱动「发现新版本」横幅
    val dialog: Boolean = false,     // 是否展示新版本/下载弹框
    val progress: Int = -1,
    val message: String? = null,
)

class UpdateViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private var latestRelease: UpdateChecker.Latest? = null

    init {
        checkUpdate()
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
                        it.copy(
                            checking = false,
                            latest = "",
                            dialog = false,
                        )
                    }
                }
                else -> {
                    latestRelease = latest
                    _state.update {
                        it.copy(
                            checking = false,
                            latest = latest.versionName,
                            dialog = false,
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

    /** 关闭弹框但保留横幅，随时还能点横幅再打开。 */
    fun dismissUpdate() {
        _state.update { it.copy(dialog = false, progress = -1) }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }
}
