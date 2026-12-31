package com.mergebox.app

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModelProvider
import com.mergebox.app.core.module.ModuleLaunch
import com.mergebox.app.core.module.ModuleRegistry
import com.mergebox.app.core.module.ToolModule
import com.mergebox.app.ui.HomeScreen
import com.mergebox.app.ui.PStationTheme

/**
 * MergeBox 宿主 Activity：
 * 只负责维护模块注册列表、统一更新检查与外部意图分发，不再耦合具体子模块逻辑。
 */
class HomeActivity : ComponentActivity() {

    private lateinit var pixivVm: PixivViewModel
    private lateinit var updateVm: UpdateViewModel
    private lateinit var modules: List<ToolModule>
    private val activeModuleId = mutableStateOf<String?>(null)
    private var lastClipRead = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        pixivVm = ViewModelProvider(this)[PixivViewModel::class.java]
        updateVm = ViewModelProvider(this)[UpdateViewModel::class.java]
        modules = ModuleRegistry.createModules(pixivVm)

        setContent {
            PStationTheme {
                HomeScreen(
                    modules = modules,
                    updateVm = updateVm,
                    activeModuleId = activeModuleId.value,
                    onSelectModule = ::openModule,
                    onCloseModule = { activeModuleId.value = null },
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
        if (text.isEmpty()) return

        val matched = ModuleRegistry.findForClipboard(modules, text)
        if (matched?.id == ModuleRegistry.ID_PSTATION) {
            pixivVm.onClipboard(text)
        }
    }

    private fun openModule(module: ToolModule) {
        when (val launch = module.launch) {
            is ModuleLaunch.Compose -> activeModuleId.value = module.id
            is ModuleLaunch.Activity -> {
                startActivity(launch.intentFactory(this))
                val enter = launch.enterAnim
                val exit = launch.exitAnim
                if (enter != null && exit != null) {
                    @Suppress("DEPRECATION")
                    overridePendingTransition(enter, exit)
                }
            }
        }
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val matched = ModuleRegistry.findForIntent(modules, intent) ?: return
        if (matched.id == ModuleRegistry.ID_PSTATION) {
            val raw = intent.data?.toString() ?: return
            activeModuleId.value = matched.id
            pixivVm.onClipboard(raw)
            pixivVm.query()
        } else {
            openModule(matched)
        }
    }
}
