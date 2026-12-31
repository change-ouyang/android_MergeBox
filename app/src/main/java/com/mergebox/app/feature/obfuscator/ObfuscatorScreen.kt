package com.mergebox.app.feature.obfuscator

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mergebox.app.core.ui.ModuleTopBar
import com.mergebox.app.ui.MergeBoxColors
import kotlinx.coroutines.launch

/**
 * 独立模块：小番茄图片混淆（Gilbert 2D 空间填充曲线）。
 *
 * 与原网页工具 `https://xfqtphx.netlify.app/` 算法逐像素互通，全程本地离线计算。
 */
@Composable
fun ObfuscatorScreen(
    onBack: () -> Unit,
    vm: ObfuscatorViewModel = viewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) vm.loadImage(uri)
    }

    LaunchedEffect(state.message) {
        val msg = state.message ?: return@LaunchedEffect
        vm.consumeMessage()
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(msg)
        }
    }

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
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MergeBoxColors.Background)
                .padding(inner),
        ) {
            ModuleTopBar(
                title = "图片混淆",
                onBack = onBack,
                actions = {
                    Surface(
                        onClick = {
                            if (!state.isBusy) {
                                picker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = MergeBoxColors.Surface,
                        border = BorderStroke(1.dp, MergeBoxColors.Hairline),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AddPhotoAlternate,
                                contentDescription = if (state.hasImage) "更换图片" else "选择图片",
                                tint = MergeBoxColors.TextSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = if (state.hasImage) "换图" else "选图",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = MergeBoxColors.TextPrimary,
                            )
                        }
                    }
                },
            )

            // 预览画布区域
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MergeBoxColors.Chrome,
                    border = BorderStroke(1.dp, MergeBoxColors.Hairline),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    val bmp = state.display
                    if (bmp == null) {
                        EmptyPickerPlaceholder(
                            onPick = {
                                if (!state.isBusy) {
                                    picker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                }
                            },
                        )
                    } else {
                        Box(modifier = Modifier.fillMaxSize()) {
                            ZoomableBitmapView(
                                bitmap = bmp,
                                version = state.displayVersion,
                                modifier = Modifier.fillMaxSize(),
                            )

                            // 左上角尺寸与状态胶囊
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(10.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xC20A0D12))
                                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = "${state.width} × ${state.height} · ${state.kind.label}",
                                    color = MergeBoxColors.TextPrimary,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }

                    if (state.processing) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0xA60A0D12)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(
                                    color = MergeBoxColors.Accent,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(30.dp),
                                )
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = "正在处理像素…",
                                    fontSize = 12.5.sp,
                                    color = MergeBoxColors.TextSecondary,
                                )
                            }
                        }
                    }
                }
            }

            // 底部操作面板（按钮常驻可见，未选图时置灰，与原站操作心智一致）
            ControlPanel(
                state = state,
                onFormat = vm::setFormat,
                onObfuscate = vm::obfuscate,
                onDeobfuscate = vm::deobfuscate,
                onRestore = vm::restore,
                onSave = vm::saveCurrent,
            )
        }
    }
}

@Composable
private fun EmptyPickerPlaceholder(onPick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(onClick = onPick)
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(62.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(MergeBoxColors.AccentContainer)
                    .border(1.dp, MergeBoxColors.Accent.copy(alpha = 0.35f), RoundedCornerShape(18.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.AddPhotoAlternate,
                    contentDescription = null,
                    tint = MergeBoxColors.Accent,
                    modifier = Modifier.size(30.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = "点击选择图片",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = MergeBoxColors.TextPrimary,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "基于 Gilbert 2D 空间填充曲线\n保持像素空间相关性，本地离线处理",
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                color = MergeBoxColors.TextMuted,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun ControlPanel(
    state: ObfuscatorUiState,
    onFormat: (OutputFormat) -> Unit,
    onObfuscate: () -> Unit,
    onDeobfuscate: () -> Unit,
    onRestore: () -> Unit,
    onSave: () -> Unit,
) {
    Surface(
        color = MergeBoxColors.Chrome,
        border = BorderStroke(1.dp, MergeBoxColors.Hairline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 导出格式选择 + 说明
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(MergeBoxColors.Inset)
                        .border(1.dp, MergeBoxColors.Hairline, RoundedCornerShape(10.dp))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    OutputFormat.entries.forEach { fmt ->
                        val selected = state.format == fmt
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(
                                    if (selected) MergeBoxColors.AccentContainer else Color.Transparent,
                                )
                                .then(
                                    if (selected) {
                                        Modifier.border(
                                            1.dp,
                                            MergeBoxColors.Accent.copy(alpha = 0.45f),
                                            RoundedCornerShape(7.dp),
                                        )
                                    } else {
                                        Modifier
                                    },
                                )
                                .clickable(enabled = !state.isBusy) { onFormat(fmt) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = fmt.label,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) MergeBoxColors.Accent else MergeBoxColors.TextSecondary,
                            )
                        }
                    }
                }

                Text(
                    text = "改变分辨率将无法还原",
                    fontSize = 11.sp,
                    color = MergeBoxColors.TextMuted,
                )
            }

            // 主操作：混淆 / 解混淆（未选图时置灰，始终可见）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PrimaryActionButton(
                    text = "混淆",
                    icon = Icons.Rounded.BlurOn,
                    enabled = state.hasImage && !state.isBusy,
                    onClick = onObfuscate,
                    modifier = Modifier.weight(1f),
                )
                PrimaryActionButton(
                    text = "解混淆",
                    icon = Icons.Rounded.LockOpen,
                    enabled = state.hasImage && !state.isBusy,
                    onClick = onDeobfuscate,
                    modifier = Modifier.weight(1f),
                )
            }

            // 辅助操作：还原 / 保存（未选图时置灰，始终可见）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onRestore,
                    enabled = state.hasImage && !state.isBusy && state.kind != TransformKind.ORIGINAL,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MergeBoxColors.HairlineStrong),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MergeBoxColors.TextPrimary,
                        disabledContentColor = MergeBoxColors.TextMuted,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("还原", fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                }

                OutlinedButton(
                    onClick = onSave,
                    enabled = state.hasImage && !state.isBusy,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (state.hasImage) MergeBoxColors.Accent.copy(alpha = 0.45f) else MergeBoxColors.Hairline,
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (state.hasImage) MergeBoxColors.AccentContainer else Color.Transparent,
                        contentColor = MergeBoxColors.Accent,
                        disabledContentColor = MergeBoxColors.TextMuted,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                ) {
                    if (state.saving) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = MergeBoxColors.Accent,
                            modifier = Modifier.size(16.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (state.saving) "保存中…" else "保存相册",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun PrimaryActionButton(
    text: String,
    icon: ImageVector,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MergeBoxColors.Accent,
            contentColor = MergeBoxColors.AccentDeep,
            disabledContainerColor = MergeBoxColors.Accent.copy(alpha = 0.4f),
            disabledContentColor = MergeBoxColors.AccentDeep,
        ),
        modifier = modifier.height(46.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text = text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ZoomableBitmapView(
    bitmap: Bitmap,
    version: Int,
    modifier: Modifier = Modifier,
) {
    val imageBitmap = remember(bitmap, version) { bitmap.asImageBitmap() }
    var scale by remember(version) { mutableFloatStateOf(1f) }
    var offset by remember(version) { mutableStateOf(Offset.Zero) }

    Box(
        modifier = modifier
            .clipToBounds()
            .pointerInput(version) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.count { it.pressed }
                        if (pressed > 1 || scale > 1.01f) {
                            val next = (scale * event.calculateZoom()).coerceIn(1f, 6f)
                            val pan = event.calculatePan()
                            scale = next
                            offset = if (next <= 1.01f) {
                                Offset.Zero
                            } else {
                                val maxX = size.width * (next - 1f) / 2f
                                val maxY = size.height * (next - 1f) / 2f
                                Offset(
                                    (offset.x + pan.x).coerceIn(-maxX, maxX),
                                    (offset.y + pan.y).coerceIn(-maxY, maxY),
                                )
                            }
                            event.changes.forEach { it.consume() }
                        }
                        if (event.changes.none { it.pressed }) break
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            bitmap = imageBitmap,
            contentDescription = "图片预览",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )
    }
}
