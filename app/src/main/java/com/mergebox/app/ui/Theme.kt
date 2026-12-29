package com.mergebox.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * MergeBox 统一视觉 Token — Precision Obsidian（精密曜石 · 统一冰蓝）
 *
 * 与 res/values/colors.xml、assets/public/css/theme.css 以及新版 APK 图标共享同一套色板：
 * - 底色层次：Canvas(#0A0D12) → Chrome(#0F141C) → Card(#141B24) → Elevated(#1B2430)
 * - 全局统一主色：Glacier Blue(#60A5FA) / Cobalt(#3B82F6) / Deep(#071B33)
 */
object MergeBoxColors {
    val Background = Color(0xFF0A0D12)
    val Chrome = Color(0xFF0F141C)
    val Surface = Color(0xFF141B24)
    val SurfaceElevated = Color(0xFF1B2430)
    val Inset = Color(0xFF0C1016)

    val Hairline = Color(0xFF242F3D)
    val HairlineStrong = Color(0xFF334155)

    val TextPrimary = Color(0xFFEEF2F7)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)

    // 全局统一冰蓝主色系
    val Accent = Color(0xFF60A5FA)
    val AccentStrong = Color(0xFF3B82F6)
    val AccentSoftText = Color(0xFF93C5FD)
    val AccentContainer = Color(0xFF10243C)
    val AccentDeep = Color(0xFF071B33)
    val AccentSubtleSlot = Color(0xFF1E3A5F)
    val AccentGlow = Color(0x2460A5FA)

    val Warn = Color(0xFFFBBF24)
    val Danger = Color(0xFFF87171)
}

private val MergeBoxDark = darkColorScheme(
    primary = MergeBoxColors.Accent,
    onPrimary = MergeBoxColors.AccentDeep,
    primaryContainer = MergeBoxColors.AccentContainer,
    onPrimaryContainer = Color(0xFFD6E9FF),
    secondary = MergeBoxColors.AccentStrong,
    onSecondary = MergeBoxColors.AccentDeep,
    secondaryContainer = MergeBoxColors.AccentContainer,
    onSecondaryContainer = MergeBoxColors.AccentSoftText,
    tertiary = MergeBoxColors.AccentSoftText,
    background = MergeBoxColors.Background,
    onBackground = MergeBoxColors.TextPrimary,
    surface = MergeBoxColors.Chrome,
    onSurface = MergeBoxColors.TextPrimary,
    surfaceVariant = MergeBoxColors.Surface,
    onSurfaceVariant = MergeBoxColors.TextSecondary,
    outline = MergeBoxColors.HairlineStrong,
    outlineVariant = MergeBoxColors.Hairline,
    error = MergeBoxColors.Danger,
)

private val MergeBoxTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp,
        color = MergeBoxColors.TextPrimary,
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.2).sp,
        color = MergeBoxColors.TextPrimary,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.1).sp,
        color = MergeBoxColors.TextPrimary,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = MergeBoxColors.TextPrimary,
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 17.sp,
        color = MergeBoxColors.TextSecondary,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.2.sp,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.4.sp,
    ),
)

@Composable
fun PStationTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = MergeBoxDark,
        typography = MergeBoxTypography,
        content = content,
    )
}
