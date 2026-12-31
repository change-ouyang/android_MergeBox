package com.mergebox.app.core.module

import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Speed
import com.mergebox.app.R
import com.mergebox.app.feature.obfuscator.ObfuscatorScreen
import com.mergebox.app.feature.roar.RoarScreen
import com.mergebox.app.speed.SpeedWebActivity
import com.mergebox.app.ui.MainScreen
import com.mergebox.app.util.IdParser
import com.mergebox.app.PixivViewModel

/**
 * 模块注册中心：首页卡片网格、路由切换与外部意图匹配都由这里统一驱动。
 */
object ModuleRegistry {
    const val ID_SPEED = "speed"
    const val ID_PSTATION = "pstation"
    const val ID_OBFUSCATOR = "image_obfuscator"
    const val ID_ROAR = "roar"

    /**
     * 首页与路由使用的完整模块列表（按展示顺序排列）。
     *
     * P站看图依赖宿主层持有的 [PixivViewModel]（用于接收剪贴板与深链），
     * 其余独立模块可直接在页面内部通过 `viewModel()` 获取自己的 ViewModel。
     */
    fun createModules(pixivVm: PixivViewModel): List<ToolModule> = listOf(
        ToolModule(
            id = ID_SPEED,
            title = "流量消耗器",
            icon = Icons.Rounded.Speed,
            category = ModuleCategory.NETWORK,
            launch = ModuleLaunch.Activity(
                intentFactory = { ctx -> Intent(ctx, SpeedWebActivity::class.java) },
                enterAnim = R.anim.slide_in_right,
                exitAnim = R.anim.slide_out_left_subtle,
            ),
        ),
        ToolModule(
            id = ID_PSTATION,
            title = "P站看图",
            icon = Icons.Rounded.PhotoLibrary,
            category = ModuleCategory.MEDIA,
            launch = ModuleLaunch.Compose { onBack ->
                MainScreen(vm = pixivVm, onBack = onBack)
            },
            supportsIntent = { intent ->
                val raw = intent.data?.toString() ?: return@ToolModule false
                IdParser.isPixivLike(raw)
            },
            supportsClipboard = { text -> IdParser.isPixivLike(text) },
        ),
        ToolModule(
            id = ID_OBFUSCATOR,
            title = "图片混淆",
            icon = Icons.Rounded.BlurOn,
            category = ModuleCategory.UTILITY,
            launch = ModuleLaunch.Compose { onBack ->
                ObfuscatorScreen(onBack = onBack)
            },
        ),
        ToolModule(
            id = ID_ROAR,
            title = "兽音译者",
            icon = Icons.Rounded.Pets,
            category = ModuleCategory.UTILITY,
            launch = ModuleLaunch.Compose { onBack ->
                RoarScreen(onBack = onBack)
            },
        ),
    )

    fun findById(modules: List<ToolModule>, id: String?): ToolModule? =
        if (id == null) null else modules.firstOrNull { it.id == id }

    fun findForIntent(modules: List<ToolModule>, intent: Intent): ToolModule? =
        modules.firstOrNull { it.supportsIntent(intent) }

    fun findForClipboard(modules: List<ToolModule>, text: String): ToolModule? =
        modules.firstOrNull { it.supportsClipboard(text) }
}
