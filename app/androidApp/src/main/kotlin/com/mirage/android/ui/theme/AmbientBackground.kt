package com.mirage.android.ui.theme

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope

/**
 * 全屏背景：几团柔和的颜色晕开。
 *
 * ## 为什么要有它
 *
 * 毛玻璃卡片是半透明的，底下得有东西可透才看得出质感。
 * 纯色背景上，半透明和不透明看起来一模一样。
 *
 * ## 为什么用画的，不用图片
 *
 * 一张能铺满各种屏幕的背景图至少几百 KB，而且要准备好几个尺寸；
 * 这里只是几团模糊的色块，用渐变画出来是几行代码、零资源、任何分辨率都清晰。
 * 另一个好处是**卡片可以重画一份自己底下的背景再糊掉**，真模糊才做得出来。
 */
@Composable
fun AmbientBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val palette = LocalPalette.current
    Box(
        modifier = modifier.fillMaxSize().drawBehind { drawAmbient(palette) },
        content = content,
    )
}

/** 只画背景，不放内容。卡片要在自己内部重画一份时用这个。 */
@Composable
fun AmbientBackdrop(modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    Box(modifier = modifier.drawBehind { drawAmbient(palette) })
}

/**
 * 画那几团光。
 *
 * 颜色压得比较淡，只是让白色卡片浮起来，不能抢正文 —— 正文才是主角。
 * 但也不能太淡，否则毛玻璃透上来什么都看不见。
 */
private fun DrawScope.drawAmbient(palette: MiragePalette) {
    // 先铺底色，再往上叠几团光。顺序不能反 —— 底色会把光盖掉
    drawRect(palette.background)

    val w = size.width
    val h = size.height

    // 深色下这几团光要**更淡**。
    //
    // 同样的透明度放在深底上会比浅底显眼得多：浅底上是「白里透出一点颜色」，
    // 深底上是「黑里浮出几块亮斑」，后者很抢眼，正文反而退到后面去了。
    val glow = if (palette.isDark) DARK_GLOWS else LIGHT_GLOWS

    // 左上偏暖：开头这一屏最常看到，给一点暖意
    drawCircleGlow(glow[0], Offset(w * 0.15f, h * 0.08f), w * 0.75f)
    // 右上粉
    drawCircleGlow(glow[1], Offset(w * 0.95f, h * 0.02f), w * 0.70f)
    // 左中青：和上面的暖色拉开，整屏才不会偏成一个色调
    drawCircleGlow(glow[2], Offset(w * -0.05f, h * 0.42f), w * 0.60f)
    // 右下蓝
    drawCircleGlow(glow[3], Offset(w * 1.0f, h * 0.78f), w * 0.80f)
    // 左下紫
    drawCircleGlow(glow[4], Offset(w * 0.1f, h * 0.95f), w * 0.65f)
}

/** 浅底上的五团光：暖、粉、青、蓝、紫。 */
private val LIGHT_GLOWS = listOf(
    Color(0x3DFF9A6B),
    Color(0x36FF8FA8),
    Color(0x2E9FD8C8),
    Color(0x369CBEE8),
    Color(0x2EC0A8E0),
)

/** 深底上的同样五团，透明度压到浅色的三分之一左右。 */
private val DARK_GLOWS = listOf(
    Color(0x16FF9A6B),
    Color(0x12FF8FA8),
    Color(0x109FD8C8),
    Color(0x129CBEE8),
    Color(0x10C0A8E0),
)

/**
 * 画一团光：中心最浓，往外渐隐到透明。
 *
 * 半径给得比看上去需要的大很多，是因为渐变到边缘才完全透明；
 * 给小了边缘会出现一圈能看见的硬边。
 */
private fun DrawScope.drawCircleGlow(color: Color, center: Offset, radius: Float) {
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(color, Color.Transparent),
            center = center,
            radius = radius,
        ),
        radius = radius,
        center = center,
    )
}
