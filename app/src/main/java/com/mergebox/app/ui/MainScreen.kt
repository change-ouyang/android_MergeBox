@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.mergebox.app.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.mergebox.app.PixivViewModel
import com.mergebox.app.UiState
import com.mergebox.app.data.IllustInfo
import com.mergebox.app.data.PageRef
import kotlinx.coroutines.launch

private val EXTS = listOf("jpg", "png", "gif")

/**
 * 页面回调集合。
 * 把 UI 从 ViewModel 上摘下来，Compose Preview 才能不依赖 Application 直接渲染。
 */
@Immutable
data class MainActions(
    val onInput: (String) -> Unit = {},
    val onExt: (String) -> Unit = {},
    val onQuery: () -> Unit = {},
    val onSaveAll: () -> Unit = {},
    val onSaveOne: (PageRef) -> Unit = {},
    val onHistoryPick: (Long) -> Unit = {},
    val onHistoryRemove: (Long) -> Unit = {},
    val onHistoryClear: () -> Unit = {},
    val onOpenAuthor: (Long) -> Unit = {},
)

@Composable
fun MainScreen(
    vm: PixivViewModel,
    onBack: (() -> Unit)? = null,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var previewAt by remember { mutableStateOf<Int?>(null) }

    val context = LocalContext.current

    LaunchedEffect(state.message) {
        val msg = state.message ?: return@LaunchedEffect
        vm.consumeMessage()
        // 预览层是全屏黑底，Snackbar 会被盖住看不见；预览打开时改用 Toast
        if (previewAt != null) {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        } else {
            scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                snackbar.showSnackbar(msg)
            }
        }
    }

    // 换作品时把旧预览关掉，别拿旧索引去看新列表
    LaunchedEffect(state.currentId) {
        previewAt = null
    }

    // 返回键先关预览，而不是把 Activity 顶掉。
    if (previewAt != null) {
        BackHandler { previewAt = null }
    }

    val actions = remember(vm) {
        MainActions(
            onInput = vm::onInput,
            onExt = vm::setExt,
            onQuery = { vm.query() },
            onSaveAll = vm::saveAll,
            onSaveOne = vm::saveOne,
            onHistoryPick = { id -> vm.onInput(id.toString()) },
            onHistoryRemove = vm::removeHistory,
            onHistoryClear = vm::clearHistory,
            onOpenAuthor = vm::openAuthor,
        )
    }

    MainScreenContent(
        state = state,
        snackbarHostState = snackbar,
        actions = actions,
        previewIndex = previewAt,
        onOpenPreview = { previewAt = it },
        onClosePreview = { previewAt = null },
        onBack = onBack,
    )
}

@Composable
fun MainScreenContent(
    state: UiState,
    snackbarHostState: SnackbarHostState,
    actions: MainActions,
    previewIndex: Int?,
    onOpenPreview: (Int) -> Unit,
    onClosePreview: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    var showHistory by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MergeBoxColors.Background,
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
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
            // 统一单层顶栏（消除旧版双层重复标题）
            TopHeader(
                historyCount = state.history.size,
                onBack = onBack,
                onOpenHistory = { showHistory = true },
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                Spacer(Modifier.height(12.dp))
                InputCard(
                    state = state,
                    onInput = actions.onInput,
                    onExt = actions.onExt,
                    onQuery = actions.onQuery,
                )

                var lastIllust by remember { mutableStateOf<IllustInfo?>(null) }
                if (state.illust != null) lastIllust = state.illust
                AnimatedVisibility(
                    visible = state.illust != null,
                    enter = fadeIn(tween(220)) + expandVertically(tween(240, easing = FastOutSlowInEasing)),
                    exit = fadeOut(tween(150)) + shrinkVertically(tween(180)),
                ) {
                    lastIllust?.let { info ->
                        Column {
                            Spacer(Modifier.height(12.dp))
                            InfoCard(info, actions.onOpenAuthor)
                        }
                    }
                }

                // 元信息拿不到时给一句明确说明
                if (state.illust == null && state.pages.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MergeBoxColors.Chrome,
                        border = BorderStroke(1.dp, MergeBoxColors.Hairline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = MergeBoxColors.TextMuted,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = "标题 / 作者 / 标签需要访问 pixiv.net，当前网络不影响看图与下载",
                                fontSize = 11.5.sp,
                                color = MergeBoxColors.TextSecondary,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Body(state, actions, onOpenPreview)
            }

            // 有结果才出现「全部保存」底部停靠栏
            AnimatedVisibility(
                visible = state.pages.isNotEmpty(),
                enter = slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it / 2 } + fadeIn(tween(200)),
                exit = fadeOut(tween(140)),
            ) {
                BottomBar(state, actions.onSaveAll)
            }
        }
    }

    if (showHistory) {
        HistoryDialog(
            history = state.history,
            onPick = { id ->
                actions.onHistoryPick(id)
                showHistory = false
            },
            onRemove = actions.onHistoryRemove,
            onClear = actions.onHistoryClear,
            onDismiss = { showHistory = false },
        )
    }

    // 索引越界（重新解析后页数变少）就别硬开；关闭时保留最后一帧索引，让退出动画平滑完整
    val validPreviewIndex = previewIndex?.takeIf { it in state.pages.indices }
    var lastPreviewIndex by remember { mutableStateOf(0) }
    if (validPreviewIndex != null) lastPreviewIndex = validPreviewIndex
    AnimatedVisibility(
        visible = validPreviewIndex != null,
        enter = fadeIn(tween(200)) + scaleIn(initialScale = 0.95f, animationSpec = tween(220, easing = FastOutSlowInEasing)),
        exit = fadeOut(tween(160)) + scaleOut(targetScale = 0.96f, animationSpec = tween(160)),
    ) {
        if (state.pages.isNotEmpty()) {
            PreviewOverlay(
                pages = state.pages,
                startIndex = lastPreviewIndex.coerceIn(0, state.pages.lastIndex),
                saving = state.saving,
                onClose = onClosePreview,
                onSave = actions.onSaveOne,
            )
        }
    }
}

@Composable
private fun TopHeader(
    historyCount: Int,
    onBack: (() -> Unit)?,
    onOpenHistory: () -> Unit,
) {
    Surface(
        color = MergeBoxColors.Chrome,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    Surface(
                        onClick = onBack,
                        shape = CircleShape,
                        color = MergeBoxColors.Surface,
                        border = BorderStroke(1.dp, MergeBoxColors.Hairline),
                        modifier = Modifier.size(38.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowBack,
                                contentDescription = "返回首页",
                                tint = MergeBoxColors.TextPrimary,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                }

                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "P站看图",
                            style = MaterialTheme.typography.titleMedium,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = MergeBoxColors.TextPrimary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            color = Color(0xFF10243C),
                            shape = RoundedCornerShape(5.dp),
                            border = BorderStroke(1.dp, MergeBoxColors.Accent.copy(alpha = 0.35f)),
                        ) {
                            Text(
                                text = "GALLERY",
                                fontSize = 9.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.9.sp,
                                color = MergeBoxColors.Accent,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                            )
                        }
                    }
                }

                Surface(
                    onClick = onOpenHistory,
                    shape = RoundedCornerShape(10.dp),
                    color = MergeBoxColors.Surface,
                    border = BorderStroke(1.dp, MergeBoxColors.Hairline),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = "历史记录",
                            tint = MergeBoxColors.TextSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (historyCount > 0) "历史 ($historyCount)" else "历史",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = MergeBoxColors.TextPrimary,
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MergeBoxColors.Hairline),
            )
        }
    }
}

@Composable
private fun InputCard(
    state: UiState,
    onInput: (String) -> Unit,
    onExt: (String) -> Unit,
    onQuery: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MergeBoxColors.Surface,
        border = BorderStroke(1.dp, MergeBoxColors.Hairline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = state.input,
                onValueChange = onInput,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                placeholder = {
                    Text(
                        text = "输入作品 ID 或粘贴 pixiv 链接",
                        fontSize = 13.5.sp,
                        color = MergeBoxColors.TextMuted,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MergeBoxColors.TextMuted,
                        modifier = Modifier.size(19.dp),
                    )
                },
                trailingIcon = {
                    if (state.input.isNotEmpty()) {
                        IconButton(onClick = { onInput("") }) {
                            Icon(
                                imageVector = Icons.Rounded.Clear,
                                contentDescription = "清空",
                                tint = MergeBoxColors.TextSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MergeBoxColors.Inset,
                    unfocusedContainerColor = MergeBoxColors.Inset,
                    focusedBorderColor = MergeBoxColors.Accent,
                    unfocusedBorderColor = MergeBoxColors.Hairline,
                    cursorColor = MergeBoxColors.Accent,
                    focusedTextColor = MergeBoxColors.TextPrimary,
                    unfocusedTextColor = MergeBoxColors.TextPrimary,
                ),
            )

            // 扩展名分段胶囊 + 主解析按钮同行/紧凑排布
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
                    EXTS.forEach { ext ->
                        val selected = state.ext == ext
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(
                                    if (selected) Color(0xFF132D49) else Color.Transparent,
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
                                .clickable(enabled = !state.saving) { onExt(ext) }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = ext.uppercase(),
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) MergeBoxColors.Accent else MergeBoxColors.TextSecondary,
                            )
                        }
                    }
                }

                Text(
                    text = "原图格式",
                    fontSize = 11.sp,
                    color = MergeBoxColors.TextMuted,
                )
            }

            Button(
                onClick = onQuery,
                enabled = !state.loading,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MergeBoxColors.Accent,
                    contentColor = MergeBoxColors.AccentDeep,
                    disabledContainerColor = MergeBoxColors.Accent.copy(alpha = 0.45f),
                    disabledContentColor = MergeBoxColors.AccentDeep,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
            ) {
                if (state.loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MergeBoxColors.AccentDeep,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("正在解析镜像源…", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                } else {
                    Text("解析并预览", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun InfoCard(info: IllustInfo, onOpenAuthor: (Long) -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MergeBoxColors.Surface,
        border = BorderStroke(1.dp, MergeBoxColors.Hairline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            // 左侧天蓝指示条
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(52.dp)
                    .align(Alignment.CenterVertically)
                    .clip(RoundedCornerShape(topEnd = 3.dp, bottomEnd = 3.dp))
                    .background(MergeBoxColors.Accent),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 13.dp, vertical = 12.dp),
            ) {
                Text(
                    text = info.title.ifBlank { "（标题拿不到）" },
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 15.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MergeBoxColors.TextPrimary,
                )
                Spacer(Modifier.height(7.dp))

                val canOpenAuthor = info.userId > 0L
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        onClick = { if (canOpenAuthor) onOpenAuthor(info.userId) },
                        enabled = canOpenAuthor,
                        shape = RoundedCornerShape(7.dp),
                        color = if (canOpenAuthor) Color(0xFF10243C) else MergeBoxColors.Inset,
                        border = BorderStroke(
                            1.dp,
                            if (canOpenAuthor) MergeBoxColors.Accent.copy(alpha = 0.35f) else MergeBoxColors.Hairline,
                        ),
                        modifier = Modifier.align(Alignment.CenterVertically),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = null,
                                tint = if (canOpenAuthor) MergeBoxColors.Accent else MergeBoxColors.TextMuted,
                                modifier = Modifier.size(12.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = info.user.ifBlank { "未知作者" },
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (canOpenAuthor) MergeBoxColors.Accent else MergeBoxColors.TextSecondary,
                            )
                        }
                    }
                    if (info.pageCount > 0) {
                        MetaPill("${info.pageCount} 页", modifier = Modifier.align(Alignment.CenterVertically))
                    }
                    if (info.date.isNotBlank()) {
                        MetaPill(info.date, modifier = Modifier.align(Alignment.CenterVertically))
                    }
                }

                if (info.tags.isNotEmpty()) {
                    Spacer(Modifier.height(9.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        info.tags.take(8).forEach { tag ->
                            Surface(
                                color = MergeBoxColors.Inset,
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, MergeBoxColors.Hairline),
                            ) {
                                Text(
                                    text = "#$tag",
                                    fontSize = 11.sp,
                                    color = MergeBoxColors.TextSecondary,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetaPill(text: String, modifier: Modifier = Modifier) {
    Surface(
        color = MergeBoxColors.Inset,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, MergeBoxColors.Hairline),
        modifier = modifier,
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            color = MergeBoxColors.TextSecondary,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun ColumnScope.Body(
    state: UiState,
    actions: MainActions,
    onOpen: (Int) -> Unit,
) {
    AnimatedContent(
        targetState = state.pages.isNotEmpty(),
        transitionSpec = {
            (fadeIn(tween(220)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it / 14 }) togetherWith
                fadeOut(tween(140))
        },
        modifier = Modifier.weight(1f),
        label = "gallery_body_transition",
    ) { hasPages ->
        if (!hasPages) {
            EmptyState(
                state = state,
                onHistoryPick = actions.onHistoryPick,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(108.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 2.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(state.pages) { index, page ->
                    // 格子比例跟着原图走：不再把竖图裁成方块，也不给横图留一大片黑边
                    var ratio by remember(page.url) { mutableFloatStateOf(0.72f) }
                    Box(
                        modifier = Modifier
                            .aspectRatio(ratio)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MergeBoxColors.Surface)
                            .border(1.dp, MergeBoxColors.Hairline, RoundedCornerShape(14.dp))
                            .clickable { onOpen(index) },
                    ) {
                        AsyncImage(
                            model = page.url,
                            contentDescription = "第 ${index + 1} 页",
                            contentScale = ContentScale.Fit,
                            onSuccess = { st ->
                                val s = st.painter.intrinsicSize
                                if (s.width > 1f && s.height > 1f) {
                                    ratio = (s.width / s.height).coerceIn(0.6f, 1.4f)
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(7.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xB80A0D12))
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = "%02d".format(index + 1),
                                color = Color.White,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyState(
    state: UiState,
    onHistoryPick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.TopCenter,
    ) {
        if (state.loading) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MergeBoxColors.Chrome,
                border = BorderStroke(1.dp, MergeBoxColors.Hairline),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MergeBoxColors.Accent,
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = "正在并发探测可用镜像…",
                        color = MergeBoxColors.TextSecondary,
                        fontSize = 13.sp,
                    )
                }
            }
        } else {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MergeBoxColors.Chrome,
                border = BorderStroke(1.dp, MergeBoxColors.Hairline),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF10243C))
                            .border(
                                1.dp,
                                MergeBoxColors.Accent.copy(alpha = 0.28f),
                                RoundedCornerShape(14.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = null,
                            tint = MergeBoxColors.Accent,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "输入作品 ID 开始预览",
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 15.5.sp,
                        color = MergeBoxColors.TextPrimary,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "支持纯数字 ID、pixiv 作品链接或剪贴板自动识别\n点击缩略图可双指缩放并单独保存",
                        style = MaterialTheme.typography.bodySmall,
                        color = MergeBoxColors.TextMuted,
                        textAlign = TextAlign.Center,
                    )

                    if (state.history.isNotEmpty()) {
                        Spacer(Modifier.height(18.dp))
                        Text(
                            text = "RECENT",
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 1.2.sp,
                            color = MergeBoxColors.TextMuted,
                        )
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            state.history.take(6).forEach { id ->
                                Surface(
                                    onClick = { onHistoryPick(id) },
                                    shape = RoundedCornerShape(8.dp),
                                    color = MergeBoxColors.Surface,
                                    border = BorderStroke(1.dp, MergeBoxColors.Hairline),
                                ) {
                                    Text(
                                        text = "#$id",
                                        fontSize = 11.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = MergeBoxColors.Accent,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 历史记录弹窗：点条目回显到输入框，右侧垃圾桶删单条，底部「全部清除」 */
@Composable
private fun HistoryDialog(
    history: List<Long>,
    onPick: (Long) -> Unit,
    onRemove: (Long) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MergeBoxColors.Surface,
        shape = RoundedCornerShape(22.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = null,
                    tint = MergeBoxColors.Accent,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "历史记录",
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 18.sp,
                )
            }
        },
        text = {
            if (history.isEmpty()) {
                Text(
                    text = "还没有搜索记录",
                    color = MergeBoxColors.TextMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(history) { id ->
                        Surface(
                            onClick = { onPick(id) },
                            shape = RoundedCornerShape(10.dp),
                            color = MergeBoxColors.Inset,
                            border = BorderStroke(1.dp, MergeBoxColors.Hairline),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "#$id",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 13.5.sp,
                                    color = MergeBoxColors.TextPrimary,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = { onRemove(id) }) {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = "删除这条",
                                        tint = MergeBoxColors.TextMuted,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MergeBoxColors.SurfaceElevated,
                    contentColor = MergeBoxColors.TextPrimary,
                ),
            ) {
                Text("关闭")
            }
        },
        dismissButton = {
            TextButton(onClick = onClear, enabled = history.isNotEmpty()) {
                Text(
                    "全部清除",
                    color = if (history.isNotEmpty()) MergeBoxColors.Danger else MergeBoxColors.TextMuted,
                )
            }
        },
    )
}

@Composable
private fun BottomBar(state: UiState, onSaveAll: () -> Unit) {
    Surface(
        color = MergeBoxColors.Chrome,
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MergeBoxColors.Hairline),
            )
            if (state.saving && state.pages.isNotEmpty()) {
                LinearProgressIndicator(
                    progress = { state.savedCount.toFloat() / state.pages.size.coerceAtLeast(1) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                    color = MergeBoxColors.Accent,
                    trackColor = MergeBoxColors.Inset,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column {
                    Text(
                        text = if (state.saving) "正在保存" else "已解析",
                        fontSize = 10.5.sp,
                        color = MergeBoxColors.TextMuted,
                    )
                    Text(
                        text = if (state.saving) "${state.savedCount} / ${state.pages.size}" else "${state.pages.size} 张原图",
                        fontSize = 14.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = MergeBoxColors.TextPrimary,
                    )
                }

                Button(
                    onClick = onSaveAll,
                    // 防重入交给 ViewModel 的 saving 判断，这里只挡空列表
                    enabled = state.pages.isNotEmpty(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MergeBoxColors.Accent,
                        contentColor = MergeBoxColors.AccentDeep,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                ) {
                    if (state.saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MergeBoxColors.AccentDeep,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("保存中…", fontWeight = FontWeight.Bold)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("全部保存到相册", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Preview

private const val PREVIEW_BG = 0xFF0A0D12L

@Preview(name = "结果页", widthDp = 392, heightDp = 846, showBackground = true, backgroundColor = PREVIEW_BG)
@Composable
private fun PreviewResult() {
    PStationTheme {
        MainScreenContent(
            state = UiState(
                input = "82775556",
                ext = "jpg",
                currentId = 82775556L,
                illust = IllustInfo(
                    id = 82775556L,
                    title = "フブキちゃん",
                    user = "霜風",
                    userId = 123456L,
                    tags = listOf("フブキ", "白上フブキ", "ホロライブ", "Vtuber"),
                    pageCount = 6,
                    date = "2020-07-05",
                ),
                pages = List(6) { i ->
                    PageRef(i + 1, "https://pixiv.re/82775556-${i + 1}.jpg", "https://pixiv.re")
                },
                history = listOf(82775556L, 80000000L, 81000000L),
            ),
            snackbarHostState = remember { SnackbarHostState() },
            actions = MainActions(),
            previewIndex = null,
            onOpenPreview = {},
            onClosePreview = {},
            onBack = {},
        )
    }
}

@Preview(name = "空态", widthDp = 392, heightDp = 846, showBackground = true, backgroundColor = PREVIEW_BG)
@Composable
private fun PreviewEmpty() {
    PStationTheme {
        MainScreenContent(
            state = UiState(
                history = listOf(82775556L, 80000000L, 81000000L, 87000000L, 88000000L),
            ),
            snackbarHostState = remember { SnackbarHostState() },
            actions = MainActions(),
            previewIndex = null,
            onOpenPreview = {},
            onClosePreview = {},
            onBack = {},
        )
    }
}

@Preview(name = "全屏预览", widthDp = 392, heightDp = 846, showBackground = true, backgroundColor = PREVIEW_BG)
@Composable
private fun PreviewOverlayState() {
    PStationTheme {
        MainScreenContent(
            state = UiState(
                input = "82775556",
                ext = "jpg",
                currentId = 82775556L,
                pages = List(6) { i ->
                    PageRef(i + 1, "https://pixiv.re/82775556-${i + 1}.jpg", "https://pixiv.re")
                },
            ),
            snackbarHostState = remember { SnackbarHostState() },
            actions = MainActions(),
            previewIndex = 1,
            onOpenPreview = {},
            onClosePreview = {},
            onBack = {},
        )
    }
}
