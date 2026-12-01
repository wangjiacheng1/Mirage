package com.mirage.android.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * 一整套配色。浅色和深色各有一份，结构一模一样。
 *
 * 📌 **规矩：界面里不写死颜色，一律从 [MirageColors] 取。**
 *
 * 做成数据类而不是两个 object：这样「有哪些颜色」只定义一次，
 * 新增一个颜色时编译器会提醒两套都要填 —— 漏填一套的话，
 * 换到那个主题时那一处会用到上一套的值，很难发现。
 */
data class MiragePalette(
    val accent: Color,
    val onAccent: Color,
    val background: Color,
    val surface: Color,
    val glassSurface: Color,
    val glassSurfaceBlurred: Color,
    val glassBorder: Color,
    val glassBorderOnLight: Color,
    val surfaceVariant: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val divider: Color,
    val error: Color,
    val narrationText: Color,
    val dialogueText: Color,
    val actionText: Color,
    val stateRed: Color,
    val stateYellow: Color,
    val stateGreen: Color,
    val stateBlue: Color,
    /** 这一套是不是深色。毛玻璃边框、系统状态栏图标要按它选。 */
    val isDark: Boolean,
)

/** 浅色：设计稿定的那套，浅底 + 橙色强调。 */
val LightPalette = MiragePalette(
    accent = Color(0xFFE8833A),
    onAccent = Color(0xFFFFFFFF),
    // 比纯白稍暖一点，长时间阅读不刺眼
    background = Color(0xFFF7F6F4),
    surface = Color(0xFFFFFFFF),
    glassSurface = Color(0xCCFFFFFF),
    // 开真模糊时要更透，否则白色把糊出来的颜色盖住，开了跟没开一样
    glassSurfaceBlurred = Color(0x66FFFFFF),
    glassBorder = Color(0x33FFFFFF),
    glassBorderOnLight = Color(0x14000000),
    surfaceVariant = Color(0xFFF0EFED),
    // 不用纯黑 —— 纯黑配浅底对比过强，长文读着累
    textPrimary = Color(0xFF1C1B1A),
    textSecondary = Color(0xFF8A8783),
    textTertiary = Color(0xFFB5B2AE),
    divider = Color(0xFFE8E6E3),
    error = Color(0xFFD14343),
    narrationText = Color(0xFF1C1B1A),
    dialogueText = Color(0xFF0E0D0C),
    actionText = Color(0xFF7A7570),
    stateRed = Color(0xFFE05B5B),
    stateYellow = Color(0xFFE0A93A),
    stateGreen = Color(0xFF4CAF7D),
    stateBlue = Color(0xFF5B8DD9),
    isDark = false,
)

/**
 * 深色：深底 + 同一个橙色强调。
 *
 * ## 三层正文不是把浅色反过来
 *
 * 浅色下的三层是「叙述正常 → 台词**更深** → 动作更淡」，靠的是越重要越接近黑。
 * 深色下不能照搬成「越重要越接近白」：纯白配深底反差过头，长文很快就累，
 * 而这恰恰是阅读类 App 最要紧的地方。
 *
 * 所以这里叙述用柔和的浅灰（不是纯白），台词**才**提到接近白，动作再压暗一档。
 * 三层之间的差距比浅色下稍微拉大一点 —— 深色底上细微的明度差更难分辨。
 *
 * ## 底色不用纯黑
 *
 * 纯黑配深灰卡片会让卡片边界消失，整屏糊成一块。用稍微提亮的深灰当底，
 * 卡片才浮得起来。
 */
val DarkPalette = MiragePalette(
    // 强调色不跟着变：它是产品识别色，而且在深底上这个橙本来就够亮
    accent = Color(0xFFE8833A),
    onAccent = Color(0xFFFFFFFF),
    background = Color(0xFF14130F),
    // 卡片比底色亮一档，靠明度差分层，不靠边框
    surface = Color(0xFF201E1A),
    glassSurface = Color(0xCC201E1A),
    glassSurfaceBlurred = Color(0x66201E1A),
    glassBorder = Color(0x1AFFFFFF),
    // 深色下边框要用浅色，和浅色主题正好相反
    glassBorderOnLight = Color(0x1AFFFFFF),
    surfaceVariant = Color(0xFF2A2824),
    // 不用纯白，留一点暖灰
    textPrimary = Color(0xFFE8E4DC),
    textSecondary = Color(0xFF9A948A),
    textTertiary = Color(0xFF6B665E),
    divider = Color(0xFF2E2C27),
    // 深底上要更亮才看得清
    error = Color(0xFFE86B6B),
    narrationText = Color(0xFFE8E4DC),
    // 台词提到接近白，让它从叙述里跳出来
    dialogueText = Color(0xFFFAF7F0),
    // 动作压暗一档，像舞台提示
    actionText = Color(0xFF9A948A),
    stateRed = Color(0xFFE87070),
    stateYellow = Color(0xFFE8B850),
    stateGreen = Color(0xFF5FC08E),
    stateBlue = Color(0xFF6F9EE8),
    isDark = true,
)

/**
 * 当前这一套配色。由 [MirageTheme] 塞进来。
 *
 * 默认给浅色，这样万一哪个地方忘了包主题也不会整屏漆黑。
 */
val LocalPalette = compositionLocalOf { LightPalette }

/**
 * 取颜色就用它：`MirageColors.TextPrimary`。
 *
 * 保持和以前一样的写法，所以换主题这件事**一处界面代码都不用改** ——
 * 它只是把「取哪个颜色」转发给当前那套配色。
 */
object MirageColors {

    /** 强调色：发送按钮、用户气泡、选中态、进度。整套界面只有这一个亮色。 */
    val Accent: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.accent

    /** 强调色上面的文字。 */
    val OnAccent: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.onAccent

    /** 页面底色。 */
    val Background: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.background

    /** 卡片、消息块的底色。 */
    val Surface: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.surface

    /** 毛玻璃卡片的底色：半透明。 */
    val GlassSurface: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.glassSurface

    /** 开了真模糊时的卡片底色：比平时更透，否则会把糊出来的颜色盖住。 */
    val GlassSurfaceBlurred: Color
        @Composable @ReadOnlyComposable get() = LocalPalette.current.glassSurfaceBlurred

    /** 毛玻璃卡片的边框。 */
    val GlassBorder: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.glassBorder

    /** 毛玻璃卡片在当前底色上的边框。浅底用深色、深底用浅色。 */
    val GlassBorderOnLight: Color
        @Composable @ReadOnlyComposable get() = LocalPalette.current.glassBorderOnLight

    /** 分类标签、输入框这类更浅一层的底色。 */
    val SurfaceVariant: Color
        @Composable @ReadOnlyComposable get() = LocalPalette.current.surfaceVariant

    /** 正文主色。 */
    val TextPrimary: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.textPrimary

    /** 次要文字：时间、章节、说明。 */
    val TextSecondary: Color
        @Composable @ReadOnlyComposable get() = LocalPalette.current.textSecondary

    /** 更淡的文字：占位提示。 */
    val TextTertiary: Color
        @Composable @ReadOnlyComposable get() = LocalPalette.current.textTertiary

    /** 分隔线。 */
    val Divider: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.divider

    /** 出错。 */
    val Error: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.error

    // --- 正文里的三层文字 ---
    //
    // 这三层是叙事排版的核心：读者要能一眼分清「谁在说话」和「发生了什么」。

    /** 叙述文字。 */
    val NarrationText: Color
        @Composable @ReadOnlyComposable get() = LocalPalette.current.narrationText

    /** 「对话」。比叙述更跳，让台词突出来。 */
    val DialogueText: Color
        @Composable @ReadOnlyComposable get() = LocalPalette.current.dialogueText

    /** *动作*。比叙述淡一档并配斜体，像舞台提示。 */
    val ActionText: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.actionText

    // --- 状态栏那几项 ---

    val StateRed: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.stateRed
    val StateYellow: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.stateYellow
    val StateGreen: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.stateGreen
    val StateBlue: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.stateBlue
}
