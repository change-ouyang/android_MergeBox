package com.mergebox.app

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModelProvider
import com.mergebox.app.speed.SpeedWebActivity
import com.mergebox.app.ui.HomeScreen
import com.mergebox.app.ui.PStationTheme
import com.mergebox.app.util.IdParser

/**
 * MergeBox 首页：两个工具入口 + 统一更新检查。
 *
 * 保留原 P站 的剪贴板自动识别与 pstation:// 深链；命中作品链接时直接切到 P站 页面。
 */
class HomeActivity : ComponentActivity() {

    private lateinit var pixivVm: PixivViewModel
    private lateinit var updateVm: UpdateViewModel
    private val showPStation = mutableStateOf(false)
    private var lastClipRead = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        pixivVm = ViewModelProvider(this)[PixivViewModel::class.java]
        updateVm = ViewModelProvider(this)[UpdateViewModel::class.java]

        setContent {
            PStationTheme {
                HomeScreen(
                    pixivVm = pixivVm,
                    updateVm = updateVm,
                    showPStation = showPStation.value,
                    onShowPStation = { showPStation.value = it },
                    onOpenSpeed = {
                        startActivity(Intent(this, SpeedWebActivity::class.java))
                        @Suppress("DEPRECATION")
                        overridePendingTransition(
                            R.anim.slide_in_right,
                            R.anim.slide_out_left_subtle,
                        )
                    },
                )
            }
        }

        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // 每次读剪贴板系统都会弹提示，切后台回来太频繁就跳过
        val now = System.currentTimeMillis()
        if (now - lastClipRead < 1500L) return
        lastClipRead = now

        val manager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val text = manager
            ?.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.coerceToText(this)
            ?.toString()
            .orEmpty()
        if (text.isNotEmpty()) {
            pixivVm.onClipboard(text)
        }
    }

    private fun handleIntent(intent: Intent?) {
        val raw = intent?.data?.toString() ?: return
        if (!IdParser.isPixivLike(raw)) return
        showPStation.value = true
        pixivVm.onClipboard(raw)
        pixivVm.query()
    }
}
