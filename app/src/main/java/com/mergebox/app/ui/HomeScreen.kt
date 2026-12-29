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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mergebox.app.BuildConfig
import com.mergebox.app.PixivViewModel
import com.mergebox.app.UpdateViewModel
import kotlinx.coroutines.launch

/**
 * MergeBox 主页面：精密曜石双工具聚合台 + 统一更新检查。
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

    LaunchedEffect(updateState.message) {
        val msg = updateState.message ?: return@LaunchedEffect
        updateVm.consumeMessage()
        scope.launch { snackbar.showSnackbar(msg) }
    }

    // 子页面里若正在看大图，MainScreen 自己的 BackHandler 先消费返回键；
    // 否则由这里退回首页。
    BackHandler(enabled = showPStation) { onShowPStation(false) }

    // 首页 ↔ P站看图：柔和推入 / 返回缩放滑出过渡（与 SpeedWebActivity 曲线对齐）
    AnimatedContent(
        targetState = showPStation,
        transitionSpec = {
            if (targetState) {
                // 进入 P站看图：右侧推入 + 首页微左移缩小淡出
                (slideInHorizontally(
                    animationSpec = tween(280, easing = FastOutSlowInEasing),
                ) { (it * 0.24f).toInt() } + fadeIn(tween(220))) togetherWith
                    (slideOutHorizontally(
                        animationSpec = tween(260, easing = FastOutSlowInEasing),
                    ) { -(it * 0.10f).toInt() } +
                        scaleOut(targetScale = 0.97f, animationSpec = tween(260, easing = FastOutSlowInEasing)) +
                        fadeOut(tween(180)))
            } else {
                // 返回首页：首页从左侧轻微回弹 + P站看图向右滑出
                (slideInHorizontally(
                    animationSpec = tween(260, easing = FastOutSlowInEasing),
                ) { -(it * 0.10f).toInt() } +
                    scaleIn(initialScale = 0.97f, animationSpec = tween(260, easing = FastOutSlowInEasing)) +
                    fadeIn(tween(220))) togetherWith
                    (slideOutHorizontally(
                        animationSpec = tween(240, easing = FastOutSlowInEasing),
                    ) { (it * 0.24f).toInt() } + fadeOut(tween(170)))
            }
        },
        label = "home_pstation_transition",
    ) { inPStation ->
        if (inPStation) {
            // P站看图自带统一顶栏（含返回按钮），避免双层标题堆叠
            MainScreen(
                vm = pixivVm,
                onBack = { onShowPStation(false) },
            )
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
                    // 顶部柔和环境光晕，仅做氛围点缀，不影响文字对比度
                    AmbientBackdrop(modifier = Modifier.fillMaxSize())

                    HomeContent(
                        onOpenPStation = { onShowPStation(true) },
                        onOpenSpeed = onOpenSpeed,
                        onCheckUpdate = updateVm::onRefresh,
                        checking = updateState.checking,
                        latestVersion = updateState.latest,
                    )
                }
            }
        }
    }

    // 更新弹窗挂在首页树上：冷启动自动检查发现新版时亮蓝点并展示横幅，
    // 点击刷新或横幅后弹出本对话框，下载完成后由 UpdateViewModel 唤起系统安装器。
    if (updateState.latest.isNotEmpty() && updateState.dialog) {
        UpdateDialog(
            latestVersion = updateState.latest,
            progress = updateState.progress,
            onDownload = updateVm::downloadUpdate,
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
    onOpenPStation: () -> Unit,
    onOpenSpeed: () -> Unit,
    onCheckUpdate: () -> Unit,
    checking: Boolean,
    latestVersion: String,
) {
    val hasUpdate = latestVersion.isNotEmpty()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp),
    ) {
        // 顶栏：新版几何 Logo + 品牌名 + 版本胶囊 + 检查更新按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MergeBoxMark(modifier = Modifier.size(44.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "MergeBox",
                        style = MaterialTheme.typography.titleLarge,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = MergeBoxColors.TextPrimary,
                    )
                    if (hasUpdate) {
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(MergeBoxColors.Accent),
                        )
                    }
                }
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

            Surface(
                onClick = onCheckUpdate,
                enabled = !checking,
                shape = CircleShape,
                color = MergeBoxColors.Surface,
                border = BorderStroke(1.dp, if (hasUpdate) MergeBoxColors.Accent.copy(alpha = 0.55f) else MergeBoxColors.Hairline),
                modifier = Modifier.size(42.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (checking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MergeBoxColors.Accent,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "检查更新",
                            tint = if (hasUpdate) MergeBoxColors.Accent else MergeBoxColors.TextPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        // 有新版时展示可点击的轻量更新提示条
        AnimatedVisibility(
            visible = hasUpdate,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Column {
                Spacer(Modifier.height(16.dp))
                UpdateBanner(
                    latestVersion = latestVersion,
                    onClick = onCheckUpdate,
                )
            }
        }

        Spacer(Modifier.height(28.dp))

        // 入口 1：流量消耗器
        ModuleHeroCard(
            title = "流量消耗器",
            icon = Icons.Rounded.Speed,
            accent = MergeBoxColors.Accent,
            glowColor = MergeBoxColors.AccentGlow,
            iconBg = MergeBoxColors.AccentContainer,
            onClick = onOpenSpeed,
        )

        Spacer(Modifier.height(14.dp))

        // 入口 2：P站看图
        ModuleHeroCard(
            title = "P站看图",
            icon = Icons.Rounded.PhotoLibrary,
            accent = MergeBoxColors.Accent,
            glowColor = MergeBoxColors.AccentGlow,
            iconBg = MergeBoxColors.AccentContainer,
            onClick = onOpenPStation,
        )
    }
}

@Composable
private fun ModuleHeroCard(
    title: String,
    icon: ImageVector,
    accent: Color,
    glowColor: Color,
    iconBg: Color,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.978f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "card_press_scale",
    )

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(22.dp),
        color = MergeBoxColors.Surface,
        border = BorderStroke(1.dp, if (pressed) accent.copy(alpha = 0.45f) else MergeBoxColors.Hairline),
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            // 右上角柔和模块专属光晕
            Canvas(modifier = Modifier.matchParentSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(glowColor, Color.Transparent),
                        center = Offset(size.width * 0.92f, size.height * 0.14f),
                        radius = size.width * 0.56f,
                    ),
                    radius = size.width * 0.56f,
                    center = Offset(size.width * 0.92f, size.height * 0.14f),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 26.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .background(iconBg)
                        .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(15.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(26.dp),
                    )
                }

                Spacer(Modifier.width(16.dp))

                Text(
                    text = title,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = MergeBoxColors.TextPrimary,
                    modifier = Modifier.weight(1f),
                )

                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(MergeBoxColors.SurfaceElevated)
                        .border(1.dp, MergeBoxColors.HairlineStrong, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowForward,
                        contentDescription = "进入$title",
                        tint = accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun UpdateBanner(
    latestVersion: String,
    onClick: () -> Unit,
) {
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
                text = "发现新版本 v$latestVersion",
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
    progress: Int,
    onDownload: () -> Unit,
    onDismiss: () -> Unit,
) {
    val downloading = progress in 0..99
    AlertDialog(
        onDismissRequest = { if (!downloading) onDismiss() },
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
                        LinearProgressIndicator(
                            progress = { progress / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            color = MergeBoxColors.Accent,
                            trackColor = MergeBoxColors.Inset,
                        )
                        Text(
                            text = "$progress%",
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MergeBoxColors.TextSecondary,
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
            }
        },
        dismissButton = {
            if (!downloading) {
                TextButton(onClick = onDismiss) {
                    Text("以后再说", color = MergeBoxColors.TextSecondary)
                }
            }
        },
    )
}
