package com.mergebox.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mergebox.app.BuildConfig
import com.mergebox.app.UpdateViewModel
import com.mergebox.app.core.module.ModuleLaunch
import com.mergebox.app.core.module.ModuleRegistry
import com.mergebox.app.core.module.ToolModule
import kotlinx.coroutines.launch

/**
 * MergeBox 主页面：数据驱动的双列工具网格 + 统一更新检查。
 *
 * 新增模块只需在 [ModuleRegistry] 登记，无需修改本页面。
 */
@Composable
fun HomeScreen(
    modules: List<ToolModule>,
    updateVm: UpdateViewModel,
    activeModuleId: String?,
    onSelectModule: (ToolModule) -> Unit,
    onCloseModule: () -> Unit,
) {
    val updateState by updateVm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(updateState.message) {
        val msg = updateState.message ?: return@LaunchedEffect
        updateVm.consumeMessage()
        scope.launch { snackbar.showSnackbar(msg) }
    }

    // 子页面内部若注册了自己的 BackHandler（例如全屏看大图），会优先消费返回键；
    // 否则由这里统一退回首页。
    BackHandler(enabled = activeModuleId != null) { onCloseModule() }

    // 首页 ↔ Compose 子模块：柔和推入 / 返回缩放滑出过渡（与 SpeedWebActivity 曲线对齐）
    AnimatedContent(
        targetState = activeModuleId,
        transitionSpec = {
            if (initialState == null && targetState != null) {
                // 进入模块：右侧推入 + 首页微左移缩小淡出
                (slideInHorizontally(
                    animationSpec = tween(280, easing = FastOutSlowInEasing),
                ) { (it * 0.24f).toInt() } + fadeIn(tween(220))) togetherWith
                    (slideOutHorizontally(
                        animationSpec = tween(260, easing = FastOutSlowInEasing),
                    ) { -(it * 0.10f).toInt() } +
                        scaleOut(targetScale = 0.97f, animationSpec = tween(260, easing = FastOutSlowInEasing)) +
                        fadeOut(tween(180)))
            } else if (initialState != null && targetState == null) {
                // 返回首页：首页从左侧轻微回弹 + 子模块向右滑出
                (slideInHorizontally(
                    animationSpec = tween(260, easing = FastOutSlowInEasing),
                ) { -(it * 0.10f).toInt() } +
                    scaleIn(initialScale = 0.97f, animationSpec = tween(260, easing = FastOutSlowInEasing)) +
                    fadeIn(tween(220))) togetherWith
                    (slideOutHorizontally(
                        animationSpec = tween(240, easing = FastOutSlowInEasing),
                    ) { (it * 0.24f).toInt() } + fadeOut(tween(170)))
            } else {
                fadeIn(tween(200)) togetherWith fadeOut(tween(160))
            }
        },
        label = "home_module_transition",
    ) { moduleId ->
        val activeCompose = (ModuleRegistry.findById(modules, moduleId)?.launch as? ModuleLaunch.Compose)
        if (activeCompose != null) {
            activeCompose.content(onCloseModule)
        } else {
            Scaffold(
                containerColor = MergeBoxColors.Background,
                snackbarHost = {
                    SnackbarHost(snackbar) { data ->
                        Snackbar(
                            snackbarData = data,
                            containerColor = MergeBoxColors.SurfaceElevated,
                            contentColor = MergeBoxColors.TextPrimary,
                            shape = RoundedCornerShape(12.dp),
                        )
                    }
                },
            ) { padding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MergeBoxColors.Background)
                        .padding(padding),
                ) {
                    AmbientBackdrop(modifier = Modifier.fillMaxSize())

                    HomeContent(
                        modules = modules,
                        onSelectModule = onSelectModule,
                        onOpenUpdate = updateVm::openDialog,
                        latestVersion = updateState.latest,
                        downloading = updateState.downloading,
                        probing = updateState.probing,
                        progress = updateState.progress,
                    )
                }
            }
        }
    }

    // 更新弹窗挂在首页树上：冷启动静默检查发现新版时展示顶部横幅，
    // 点击横幅弹出本对话框，确认后由 UpdateDownloadService（前台服务）保活下载。
    if (updateState.latest.isNotEmpty() && updateState.dialog) {
        UpdateDialog(
            latestVersion = updateState.latest,
            downloading = updateState.downloading,
            probing = updateState.probing,
            progress = updateState.progress,
            speedText = updateState.speedText,
            sourceLabel = updateState.sourceLabel,
            onDownload = updateVm::downloadUpdate,
            onCancel = updateVm::cancelDownload,
            onOpenBrowser = updateVm::openInBrowser,
            onDismiss = updateVm::dismissUpdate,
        )
    }
}

@Composable
private fun AmbientBackdrop(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x1E60A5FA), Color.Transparent),
                center = Offset(size.width * 0.14f, size.height * 0.06f),
                radius = size.width * 0.78f,
            ),
            radius = size.width * 0.78f,
            center = Offset(size.width * 0.14f, size.height * 0.06f),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x163B82F6), Color.Transparent),
                center = Offset(size.width * 0.90f, size.height * 0.18f),
                radius = size.width * 0.72f,
            ),
            radius = size.width * 0.72f,
            center = Offset(size.width * 0.90f, size.height * 0.18f),
        )
    }
}

@Composable
private fun HomeContent(
    modules: List<ToolModule>,
    onSelectModule: (ToolModule) -> Unit,
    onOpenUpdate: () -> Unit,
    latestVersion: String,
    downloading: Boolean,
    probing: Boolean,
    progress: Int,
) {
    val hasUpdate = latestVersion.isNotEmpty()
    val rows = remember(modules) { modules.chunked(2) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp),
    ) {
        // 顶栏：Logo + 品牌名 + 版本胶囊
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MergeBoxMark(modifier = Modifier.size(44.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "MergeBox",
                    style = MaterialTheme.typography.titleLarge,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = MergeBoxColors.TextPrimary,
                )
                Spacer(Modifier.height(3.dp))
                Surface(
                    color = MergeBoxColors.SurfaceElevated,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, MergeBoxColors.Hairline),
                ) {
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}",
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                        color = MergeBoxColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }

        // 有新版时展示可点击的更新横幅
        AnimatedVisibility(
            visible = hasUpdate,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Column {
                Spacer(Modifier.height(16.dp))
                UpdateBanner(
                    latestVersion = latestVersion,
                    downloading = downloading,
                    probing = probing,
                    progress = progress,
                    onClick = onOpenUpdate,
                )
            }
        }

        Spacer(Modifier.height(26.dp))

        // 双列工具网格：模块数量增加时自动换行，避免单列大横幅占用过长纵向空间
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            rows.forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    rowItems.forEach { module ->
                        ModuleGridCard(
                            module = module,
                            onClick = { onSelectModule(module) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (rowItems.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun ModuleGridCard(
    module: ToolModule,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = MergeBoxColors.Accent
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.968f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "grid_card_press_scale",
    )

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(20.dp),
        color = MergeBoxColors.Surface,
        border = BorderStroke(1.dp, if (pressed) accent.copy(alpha = 0.45f) else MergeBoxColors.Hairline),
        modifier = modifier
            .heightIn(min = 132.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            // 右上角柔和光晕
            Canvas(modifier = Modifier.matchParentSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(MergeBoxColors.AccentGlow, Color.Transparent),
                        center = Offset(size.width * 0.92f, size.height * 0.14f),
                        radius = size.width * 0.76f,
                    ),
                    radius = size.width * 0.76f,
                    center = Offset(size.width * 0.92f, size.height * 0.14f),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MergeBoxColors.AccentContainer)
                            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = module.icon,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(24.dp),
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(MergeBoxColors.SurfaceElevated)
                            .border(1.dp, MergeBoxColors.HairlineStrong, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowForward,
                            contentDescription = "进入${module.title}",
                            tint = accent,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))

                Text(
                    text = module.title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = MergeBoxColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = module.category.label,
                    fontSize = 11.5.sp,
                    color = MergeBoxColors.TextMuted,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun UpdateBanner(
    latestVersion: String,
    downloading: Boolean,
    probing: Boolean,
    progress: Int,
    onClick: () -> Unit,
) {
    val label = when {
        downloading && probing -> "正在准备下载 v$latestVersion…"
        downloading && progress in 0..99 -> "正在下载 v$latestVersion · $progress%"
        downloading -> "正在下载 v$latestVersion…"
        else -> "发现新版本 v$latestVersion"
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MergeBoxColors.AccentContainer,
        border = BorderStroke(1.dp, MergeBoxColors.Accent.copy(alpha = 0.42f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(MergeBoxColors.Accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = MergeBoxColors.Accent,
                    modifier = Modifier.size(17.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = MergeBoxColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MergeBoxColors.Accent,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** 与新版 APK 图标完全呼应的内联几何 Logo 标记（非对称 1+2 模块盒） */
@Composable
private fun MergeBoxMark(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val pad = w * 0.14f
        val gap = w * 0.08f
        val innerW = w - pad * 2
        val innerH = h - pad * 2
        val leftW = (innerW - gap) * 0.46f
        val rightW = innerW - gap - leftW
        val rightH = (innerH - gap) * 0.5f

        drawRoundRect(
            color = MergeBoxColors.Surface,
            topLeft = Offset.Zero,
            size = size,
            cornerRadius = CornerRadius(w * 0.28f, w * 0.28f),
        )
        drawRoundRect(
            color = MergeBoxColors.HairlineStrong,
            topLeft = Offset(1f, 1f),
            size = Size(w - 2f, h - 2f),
            cornerRadius = CornerRadius(w * 0.28f, w * 0.28f),
            style = Stroke(width = 1.6f),
        )

        // 左舱：流量消耗器（冰蓝 + 脉冲线）
        drawRoundRect(
            color = MergeBoxColors.Accent,
            topLeft = Offset(pad, pad),
            size = Size(leftW, innerH),
            cornerRadius = CornerRadius(w * 0.1f, w * 0.1f),
        )
        val pulse = Path().apply {
            val x0 = pad + leftW * 0.16f
            val x1 = pad + leftW * 0.34f
            val x2 = pad + leftW * 0.48f
            val x3 = pad + leftW * 0.64f
            val x4 = pad + leftW * 0.78f
            val x5 = pad + leftW * 0.88f
            val cy = pad + innerH * 0.5f
            moveTo(x0, cy)
            lineTo(x1, cy)
            lineTo(x2, cy - innerH * 0.18f)
            lineTo(x3, cy + innerH * 0.16f)
            lineTo(x4, cy - innerH * 0.06f)
            lineTo(x5, cy)
        }
        drawPath(
            path = pulse,
            color = MergeBoxColors.AccentDeep,
            style = Stroke(width = w * 0.048f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        // 右上舱：P站看图（钴蓝）
        val rx = pad + leftW + gap
        drawRoundRect(
            color = MergeBoxColors.AccentStrong,
            topLeft = Offset(rx, pad),
            size = Size(rightW, rightH),
            cornerRadius = CornerRadius(w * 0.1f, w * 0.1f),
        )
        drawCircle(
            color = MergeBoxColors.AccentDeep,
            radius = rightW * 0.12f,
            center = Offset(rx + rightW * 0.68f, pad + rightH * 0.36f),
        )
        val mtn = Path().apply {
            moveTo(rx + rightW * 0.18f, pad + rightH * 0.78f)
            lineTo(rx + rightW * 0.42f, pad + rightH * 0.46f)
            lineTo(rx + rightW * 0.62f, pad + rightH * 0.68f)
            lineTo(rx + rightW * 0.72f, pad + rightH * 0.56f)
            lineTo(rx + rightW * 0.86f, pad + rightH * 0.78f)
            close()
        }
        drawPath(path = mtn, color = MergeBoxColors.AccentDeep)

        // 右下舱：扩展模块槽（深钢蓝）
        val by = pad + rightH + gap
        drawRoundRect(
            color = MergeBoxColors.AccentSubtleSlot,
            topLeft = Offset(rx, by),
            size = Size(rightW, rightH),
            cornerRadius = CornerRadius(w * 0.1f, w * 0.1f),
        )
        val cx = rx + rightW * 0.5f
        val cy2 = by + rightH * 0.5f
        val arm = rightW * 0.22f
        drawLine(
            color = MergeBoxColors.AccentSoftText,
            start = Offset(cx, cy2 - arm),
            end = Offset(cx, cy2 + arm),
            strokeWidth = w * 0.048f,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = MergeBoxColors.AccentSoftText,
            start = Offset(cx - arm, cy2),
            end = Offset(cx + arm, cy2),
            strokeWidth = w * 0.048f,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun UpdateDialog(
    latestVersion: String,
    downloading: Boolean,
    probing: Boolean,
    progress: Int,
    speedText: String,
    sourceLabel: String,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onOpenBrowser: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MergeBoxColors.Surface,
        shape = RoundedCornerShape(22.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MergeBoxColors.Accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SystemUpdate,
                        contentDescription = null,
                        tint = MergeBoxColors.Accent,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = if (downloading) "正在下载更新" else "发现新版本",
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 18.sp,
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        color = MergeBoxColors.Inset,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, MergeBoxColors.Hairline),
                    ) {
                        Text(
                            text = "v${BuildConfig.VERSION_NAME}",
                            fontSize = 11.5.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MergeBoxColors.TextSecondary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    Text("→", color = MergeBoxColors.TextMuted, fontSize = 12.sp)
                    Surface(
                        color = MergeBoxColors.AccentContainer,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, MergeBoxColors.Accent.copy(alpha = 0.4f)),
                    ) {
                        Text(
                            text = "v$latestVersion",
                            fontSize = 11.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = MergeBoxColors.Accent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }

                if (downloading) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (probing || progress < 0) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = MergeBoxColors.Accent,
                                trackColor = MergeBoxColors.Inset,
                            )
                        } else {
                            LinearProgressIndicator(
                                progress = { progress.coerceIn(0, 100) / 100f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = MergeBoxColors.Accent,
                                trackColor = MergeBoxColors.Inset,
                            )
                        }
                        val statusLine = when {
                            probing -> "正在并发测速选源…"
                            else -> buildString {
                                if (progress >= 0) append("$progress%") else append("下载中")
                                if (speedText.isNotBlank() && speedText != "--") append(" · $speedText")
                                if (sourceLabel.isNotBlank()) append(" · $sourceLabel")
                            }
                        }
                        Text(
                            text = statusLine,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MergeBoxColors.TextSecondary,
                        )
                        Text(
                            text = "已开启前台保活，关闭弹窗或息屏仍会继续下载",
                            fontSize = 11.sp,
                            color = MergeBoxColors.TextMuted,
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (!downloading) {
                Button(
                    onClick = onDownload,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MergeBoxColors.Accent,
                        contentColor = MergeBoxColors.AccentDeep,
                    ),
                ) {
                    Text("下载并安装", fontWeight = FontWeight.SemiBold)
                }
            } else {
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MergeBoxColors.AccentContainer,
                        contentColor = MergeBoxColors.Accent,
                    ),
                ) {
                    Text("后台下载", fontWeight = FontWeight.SemiBold)
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onOpenBrowser) {
                    Text("浏览器下载", color = MergeBoxColors.Accent)
                }
                if (downloading) {
                    TextButton(onClick = onCancel) {
                        Text("取消", color = MergeBoxColors.Danger)
                    }
                } else {
                    TextButton(onClick = onDismiss) {
                        Text("以后再说", color = MergeBoxColors.TextSecondary)
                    }
                }
            }
        },
    )
}
