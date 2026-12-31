package com.mergebox.app.feature.roar

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mergebox.app.core.ui.ModuleTopBar
import com.mergebox.app.ui.MergeBoxColors
import kotlinx.coroutines.launch

/**
 * 独立模块：兽音译者（咆哮体文本编解码，兼容 `https://roar.iiilab.com/`）。
 *
 * 全程本地离线运行；支持自定义 4 字符兽语字典，解码时可自动识别密文自带字典。
 */
@Composable
fun RoarScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var cipherText by rememberSaveable { mutableStateOf("") }
    var plainText by rememberSaveable { mutableStateOf("") }
    var dict by rememberSaveable { mutableStateOf(RoarCipher.DEFAULT_DICT) }
    var showDictDialog by remember { mutableStateOf(false) }

    fun notify(msg: String) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(msg)
        }
    }

    fun copyToClipboard(label: String, text: String) {
        if (text.isEmpty()) {
            notify("内容为空，没有可复制的文本")
            return
        }
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        notify("已复制$label")
    }

    fun readFromClipboard(): String {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
        return cm.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.coerceToText(context)
            ?.toString()
            .orEmpty()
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
                title = "兽音译者",
                onBack = onBack,
                actions = {
                    Surface(
                        onClick = { showDictDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        color = MergeBoxColors.Surface,
                        border = BorderStroke(1.dp, MergeBoxColors.Hairline),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Pets,
                                contentDescription = "设置兽语字典",
                                tint = MergeBoxColors.Accent,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = dict,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = MergeBoxColors.TextPrimary,
                            )
                        }
                    }
                },
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 密文卡片
                RoarTextCard(
                    title = "密文",
                    value = cipherText,
                    placeholder = "请将兽语密文粘贴到这里",
                    onValueChange = { cipherText = it },
                    onPaste = {
                        val text = readFromClipboard()
                        if (text.isEmpty()) notify("剪贴板为空") else cipherText = text
                    },
                    onCopy = { copyToClipboard("密文", cipherText) },
                    onClear = { cipherText = "" },
                )

                // 核心操作栏：对称双按钮（↓ 解码 / ↑ 编码）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = {
                            if (cipherText.isBlank()) {
                                notify("请先输入或粘贴密文")
                                return@Button
                            }
                            runCatching { RoarCipher.decode(cipherText) }
                                .onSuccess { decoded ->
                                    plainText = decoded
                                    notify("解码完成")
                                }
                                .onFailure { err ->
                                    notify(err.message ?: "解码失败，请检查密文格式")
                                }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MergeBoxColors.AccentContainer,
                            contentColor = MergeBoxColors.Accent,
                        ),
                        border = BorderStroke(1.dp, MergeBoxColors.Accent.copy(alpha = 0.38f)),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp),
                    ) {
                        Icon(Icons.Rounded.ArrowDownward, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("解码", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Button(
                        onClick = {
                            if (plainText.isEmpty()) {
                                notify("请先输入明文")
                                return@Button
                            }
                            runCatching { RoarCipher.encode(plainText, dict) }
                                .onSuccess { encoded ->
                                    cipherText = encoded
                                    notify("编码完成")
                                }
                                .onFailure { err ->
                                    notify(err.message ?: "编码失败")
                                }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MergeBoxColors.Surface,
                            contentColor = MergeBoxColors.TextPrimary,
                        ),
                        border = BorderStroke(1.dp, MergeBoxColors.HairlineStrong),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp),
                    ) {
                        Icon(Icons.Rounded.ArrowUpward, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("编码", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                // 明文卡片
                RoarTextCard(
                    title = "明文",
                    value = plainText,
                    placeholder = "请在此输入明文",
                    onValueChange = { plainText = it },
                    onPaste = {
                        val text = readFromClipboard()
                        if (text.isEmpty()) notify("剪贴板为空") else plainText = text
                    },
                    onCopy = { copyToClipboard("明文", plainText) },
                    onClear = { plainText = "" },
                )

                Text(
                    text = "解码自动识别密文自带的 4 字符字典；点击右上角可自定义编码兽语",
                    fontSize = 11.sp,
                    color = MergeBoxColors.TextMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
    }

    if (showDictDialog) {
        DictDialog(
            currentDict = dict,
            onConfirm = { newDict ->
                dict = newDict
                showDictDialog = false
                notify("已切换兽语：$newDict")
            },
            onDismiss = { showDictDialog = false },
        )
    }
}

@Composable
private fun RoarTextCard(
    title: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    onPaste: () -> Unit,
    onCopy: () -> Unit,
    onClear: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MergeBoxColors.Surface,
        border = BorderStroke(1.dp, MergeBoxColors.Hairline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 单层卡片顶栏（取消嵌套边框，增加输入呼吸感）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MergeBoxColors.TextSecondary,
                    modifier = Modifier.weight(1f),
                )
                MiniChipButton(
                    icon = Icons.Rounded.ContentPaste,
                    label = "粘贴",
                    onClick = onPaste,
                )
                Spacer(Modifier.width(2.dp))
                MiniChipButton(
                    icon = Icons.Rounded.ContentCopy,
                    label = "复制",
                    onClick = onCopy,
                )
                Spacer(Modifier.width(2.dp))
                MiniChipButton(
                    icon = Icons.Rounded.Close,
                    label = "清空",
                    onClick = onClear,
                )
            }

            Spacer(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MergeBoxColors.Hairline),
            )

            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                textStyle = TextStyle(
                    color = MergeBoxColors.TextPrimary,
                    fontSize = 13.5.sp,
                    lineHeight = 22.sp,
                ),
                cursorBrush = SolidColor(MergeBoxColors.Accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 144.dp)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                decorationBox = { innerTextField ->
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            fontSize = 13.5.sp,
                            color = MergeBoxColors.TextMuted,
                        )
                    }
                    innerTextField()
                },
            )
        }
    }
}

@Composable
private fun MiniChipButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(7.dp),
        color = androidx.compose.ui.graphics.Color.Transparent,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MergeBoxColors.TextSecondary,
                modifier = Modifier.size(13.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                fontSize = 11.5.sp,
                color = MergeBoxColors.TextSecondary,
            )
        }
    }
}

@Composable
private fun DictDialog(
    currentDict: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember { mutableStateOf(currentDict) }
    val valid = RoarCipher.isValidDict(draft)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MergeBoxColors.Surface,
        shape = RoundedCornerShape(22.dp),
        title = {
            Text(
                text = "自定义兽语字典",
                style = MaterialTheme.typography.titleMedium,
                fontSize = 17.sp,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "请输入恰好 4 个互不相同的字符（支持中文、符号或 emoji）。",
                    fontSize = 12.5.sp,
                    color = MergeBoxColors.TextSecondary,
                )
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    textStyle = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 4.sp,
                    ),
                    isError = draft.isNotEmpty() && !valid,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MergeBoxColors.Inset,
                        unfocusedContainerColor = MergeBoxColors.Inset,
                        focusedBorderColor = MergeBoxColors.Accent,
                        unfocusedBorderColor = MergeBoxColors.Hairline,
                        cursorColor = MergeBoxColors.Accent,
                        focusedTextColor = MergeBoxColors.TextPrimary,
                        unfocusedTextColor = MergeBoxColors.TextPrimary,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (draft.isNotEmpty() && !valid) {
                    Text(
                        text = "需要恰好 4 个不重复字符（当前 ${RoarCipher.splitCodePoints(draft).size} 个）",
                        fontSize = 11.5.sp,
                        color = MergeBoxColors.Danger,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(draft) },
                enabled = valid,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MergeBoxColors.Accent,
                    contentColor = MergeBoxColors.AccentDeep,
                ),
            ) {
                Text("确定", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { draft = RoarCipher.DEFAULT_DICT }) {
                    Text("默认", color = MergeBoxColors.Accent)
                }
                TextButton(onClick = onDismiss) {
                    Text("取消", color = MergeBoxColors.TextSecondary)
                }
            }
        },
    )
}
