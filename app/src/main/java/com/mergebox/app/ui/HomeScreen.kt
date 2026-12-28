package com.mergebox.app.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mergebox.app.BuildConfig
import com.mergebox.app.PixivViewModel
import com.mergebox.app.UpdateViewModel
import kotlinx.coroutines.launch

/**
 * MergeBox 主页面：两个并列入口（P站看图 / 流量消耗器）+ 统一更新检查。
 *
 * 两个子模块自身不检查更新；冷启动静默检查与手动检查都在这里完成。
 */
@Composable
fun HomeScreen(
    pixivVm: PixivViewModel,
    updateVm: UpdateViewModel,
    showPStation: Boolean,
    onShowPStation: (Boolean) -> Unit,
    onOpenSpeed: () -> Unit,
) {
    val updateState by updateVm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    LaunchedEffect(updateState.message) {
        val msg = updateState.message ?: return@LaunchedEffect
        updateVm.consumeMessage()
        scope.launch { snackbar.showSnackbar(msg) }
    }

    // 子页面里若正在看大图，MainScreen 自己的 BackHandler 先消费返回键；
    // 否则由这里退回首页。
    BackHandler(enabled = showPStation) { onShowPStation(false) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (showPStation) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onShowPStation(false) }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { onShowPStation(false) }) {
                            Icon(Icons.Filled.ArrowBack, contentDescription = "返回首页")
                        }
                        Text("P站看图", style = MaterialTheme.typography.titleMedium)
                    }
                    Box(Modifier.weight(1f)) {
                        MainScreen(pixivVm)
                    }
                }
            } else {
                HomeContent(
                    onOpenPStation = { onShowPStation(true) },
                    onOpenSpeed = onOpenSpeed,
                    onCheckUpdate = updateVm::onRefresh,
                    checking = updateState.checking,
                    hasUpdate = updateState.latest.isNotEmpty(),
                )
            }
        }
    }

    // 更新弹窗挂在首页树上：冷启动自动检查发现新版时立即提示，
    // 下载完成后由 UpdateViewModel 唤起系统安装器。
    if (updateState.latest.isNotEmpty() && updateState.dialog) {
        if (updateState.progress in 0..99) {
            AlertDialog(
                onDismissRequest = { },
                title = { Text("正在下载 v${updateState.latest}") },
                text = {
                    Column {
                        LinearProgressIndicator(
                            progress = { updateState.progress / 100f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "${updateState.progress}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                confirmButton = { },
            )
        } else {
            AlertDialog(
                onDismissRequest = updateVm::dismissUpdate,
                title = { Text("发现新版本 v${updateState.latest}") },
                text = {
                    Text(
                        text = "当前 v${BuildConfig.VERSION_NAME}，下载完成后会直接唤起系统安装器。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                },
                confirmButton = {
                    TextButton(onClick = updateVm::downloadUpdate) { Text("下载并安装") }
                },
                dismissButton = {
                    TextButton(onClick = updateVm::dismissUpdate) { Text("以后再说") }
                },
            )
        }
    }

    // 仅手动刷新时提示；冷启动静默检查不弹任何文字提示
    LaunchedEffect(updateState.checkingManual) {
        if (updateState.checkingManual) {
            Toast.makeText(context, "正在检查更新…", Toast.LENGTH_SHORT).show()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeContent(
    onOpenPStation: () -> Unit,
    onOpenSpeed: () -> Unit,
    onCheckUpdate: () -> Unit,
    checking: Boolean,
    hasUpdate: Boolean,
) {
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("MergeBox", style = MaterialTheme.typography.titleLarge)
                        if (hasUpdate) {
                            Spacer(Modifier.width(8.dp))
                            Box(
                                Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF4ADE80))
                            )
                        }
                    }
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            actions = {
                IconButton(onClick = onCheckUpdate, enabled = !checking) {
                    if (checking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(Icons.Filled.Refresh, contentDescription = "检查更新")
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
            ),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                EntryCard(
                    title = "流量消耗器",
                    icon = Icons.Filled.Speed,
                    onClick = onOpenSpeed,
                    modifier = Modifier.weight(1f),
                )
                EntryCard(
                    title = "P站看图",
                    icon = Icons.Filled.Image,
                    onClick = onOpenPStation,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun EntryCard(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier
            .height(180.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(40.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
    }
}
