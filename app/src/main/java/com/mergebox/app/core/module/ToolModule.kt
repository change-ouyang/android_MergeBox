package com.mergebox.app.core.module

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * 模块分类：后续模块数量增多时可直接用于分组、筛选或搜索。
 */
enum class ModuleCategory(val label: String) {
    NETWORK("网络"),
    MEDIA("媒体"),
    UTILITY("工具"),
}

/**
 * 模块宿主形态：
 * - [Compose]：直接挂载在首页路由容器内，共享转场动画与返回栈；
 * - [Activity]：启动独立 Activity（例如自带 WebView/前台服务的模块）。
 */
sealed interface ModuleLaunch {
    data class Compose(
        val content: @Composable (onBack: () -> Unit) -> Unit,
    ) : ModuleLaunch

    data class Activity(
        val intentFactory: (Context) -> Intent,
        val enterAnim: Int? = null,
        val exitAnim: Int? = null,
    ) : ModuleLaunch
}

/**
 * MergeBox 统一模块定义。
 *
 * 新增模块的标准步骤：
 * 1. 在 `feature/<name>/` 下实现独立页面与逻辑；
 * 2. 在 [ModuleRegistry.all] 中追加一项定义即可，首页网格与路由会自动接入。
 */
@Immutable
data class ToolModule(
    val id: String,
    val title: String,
    val icon: ImageVector,
    val category: ModuleCategory,
    val launch: ModuleLaunch,
    val supportsIntent: (Intent) -> Boolean = { false },
    val supportsClipboard: (String) -> Boolean = { false },
)
