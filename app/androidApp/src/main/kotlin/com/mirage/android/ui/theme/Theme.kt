package com.mirage.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import android.app.Activity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 用哪套配色。
 *
 * 「跟随系统」是默认 —— 多数人已经在系统里设过偏好，再问一遍是多余的。
 */
enum class ThemeMode {
    /** 跟系统走。 */
    System,

    Light,

    Dark,
}

/**
 * App 的主题。所有页面都包在它里面。
 *
 * 把色板喂给 Material 的配色方案，这样系统自带的控件（按钮、开关、输入框）
 * 不用一个个改就是对的颜色。我们自己写的组件直接从 [MirageColors] 取。
 *
 * **刻意不开动态取色**：那会让界面跟着用户的壁纸变色，
 * 而叙事阅读需要一套稳定、克制的颜色。
 */
@Composable
fun MirageTheme(mode: ThemeMode = ThemeMode.System, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val palette = if (dark) DarkPalette else LightPalette

    // 自己的色板和 Material 的色板都要换：我们的组件读前者，
    // 系统自带控件（开关、弹窗、底部面板）读后者，只换一个会剩下一半是浅色
    val scheme = if (dark) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceVariant,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.divider,
            error = palette.error,
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            background = palette.background,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceVariant,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.divider,
            error = palette.error,
        )
    }

    SyncSystemBars(dark)

    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(
            colorScheme = scheme,
            typography = MirageTypography,
            content = content,
        )
    }
}

/**
 * 让系统状态栏那排图标（时间、信号、电量）跟着配色翻。
 *
 * 不翻的话深色主题下是「深底配深色图标」，整排几乎看不见。
 * 这件事只能通过窗口设置，样式里改不了。
 */
@Composable
fun SyncSystemBars(dark: Boolean) {
    val view = LocalView.current
    // 预览模式下拿不到真窗口，跳过
    if (view.isInEditMode) return

    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        // 浅色底要深色图标，深色底要浅色图标，正好相反
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !dark
    }
}

/**
 * 字号阶梯。
 *
 * 正文定在 16sp、行距 1.7 —— 这是长文阅读的舒适区间，
 * 比一般 App 的 14sp 大一档，因为这里是「读小说」不是「看消息」。
 */
private val MirageTypography = Typography(
    // 页面大标题：「我的故事」「角色库」「设置」
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold),
    // 卡片标题、角色名
    titleMedium = TextStyle(fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    // 正文
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 27.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    // 时间、章节、说明
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 15.sp),
)
