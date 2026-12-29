@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.mergebox.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.mergebox.app.data.PageRef
import kotlin.math.abs

/**
 * 全屏预览：左右滑动翻页 + 双指缩放 + 放大后拖动 + 单张保存。
 *
 * 顶底控件统一加上深色半透明磨砂底胶囊与细描边，保证浅色插画背景下依旧清晰可读。
 */
@Composable
fun PreviewOverlay(
    pages: List<PageRef>,
    startIndex: Int,
    saving: Boolean,
    onClose: () -> Unit,
    onSave: (PageRef) -> Unit,
) {
    if (pages.isEmpty()) return

    val pagerState = rememberPagerState(
        initialPage = startIndex.coerceIn(0, pages.lastIndex),
    ) { pages.size }

    var currentZoom by remember { mutableFloatStateOf(1f) }
    val zoomed = currentZoom > 1.01f

    LaunchedEffect(pages.size) {
        val last = pages.lastIndex
        if (last >= 0 && pagerState.currentPage > last) {
            pagerState.scrollToPage(last)
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        currentZoom = 1f
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF05070A)),
    ) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = !zoomed,
            modifier = Modifier.fillMaxSize(),
        ) { index ->
            ZoomableImage(
                url = pages[index].url,
                onZoomChange = { scale ->
                    if (index == pagerState.currentPage) currentZoom = scale
                },
            )
        }

        // 右上角半透明胶囊操作组
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                onClick = { pages.getOrNull(pagerState.currentPage)?.let(onSave) },
                enabled = !saving,
                shape = CircleShape,
                color = Color(0xB80A0D12),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MergeBoxColors.Accent,
                        )
                    } else {
                        Icon(
                            Icons.Rounded.Download,
                            contentDescription = "保存这一张",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
            Surface(
                onClick = onClose,
                shape = CircleShape,
                color = Color(0xB80A0D12),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "关闭",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        // 底部页码 + 缩放倍率胶囊
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 26.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xB80A0D12))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    text = "${pagerState.currentPage + 1} / ${pages.size}",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                )
            }
            if (zoomed) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xB80A0D12))
                        .border(
                            1.dp,
                            MergeBoxColors.Accent.copy(alpha = 0.45f),
                            RoundedCornerShape(999.dp),
                        )
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "%.1f×".format(currentZoom),
                        color = MergeBoxColors.Accent,
                        fontSize = 11.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun ZoomableImage(url: String, onZoomChange: (Float) -> Unit) {
    var scale by remember(url) { mutableFloatStateOf(1f) }
    var offset by remember(url) { mutableStateOf(Offset.Zero) }

    DisposableEffect(url) {
        onDispose { onZoomChange(1f) }
    }

    // 关键：pointerInput 必须放在 graphicsLayer 之前（外层未缩放的 Box 上），
    // 否则放大 N 倍后，触摸位移会被 graphicsLayer 逆变换缩小为 1/N，且 translation 抖动导致拖不动。
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .pointerInput(url) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)

                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.count { it.pressed }

                        // 单指且未放大 → 不消费，交给 HorizontalPager 翻页
                        if (pressed > 1 || scale > 1.01f) {
                            val prevScale = scale
                            val next = (prevScale * event.calculateZoom()).coerceIn(1f, 6f)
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

                            // 仅在缩放倍率变化时通知父层，避免纯拖动时每帧重组整个 PreviewOverlay
                            if (abs(next - prevScale) > 0.001f) {
                                onZoomChange(next)
                            }

                            event.changes.forEach { it.consume() }
                        }

                        if (event.changes.none { it.pressed }) break
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        // lambda 版 graphicsLayer 把 scale/offset 读取推迟到渲染层，拖动零重组
        AsyncImage(
            model = url,
            contentDescription = null,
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
