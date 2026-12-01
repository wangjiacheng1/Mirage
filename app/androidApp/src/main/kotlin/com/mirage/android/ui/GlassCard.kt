package com.mirage.android.ui

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mirage.android.config.AppSwitches
import com.mirage.android.ui.theme.AmbientBackdrop
import com.mirage.android.ui.theme.MirageColors

/**
 * 毛玻璃卡片：底下的背景会透上来，开了真模糊还会被糊开。
 *
 * ## 真模糊是怎么做到的
 *
 * Compose 里**没有「模糊我下面那一层」这种能力** —— `Modifier.blur` 糊的是
 * 这个组件自己的内容，不是背景。所以这里的做法是：
 * **在卡片内部再画一遍背景，然后把那一份糊掉**。
 *
 * 背景是我们自己用渐变画的（`AmbientBackdrop`），所以能随便重画一遍，
 * 代价只是几次绘制。换成图片背景就得考虑对齐和缩放了。
 *
 * ## 为什么默认还是关着
 *
 * 模糊要 Android 12+，而且**滚动列表里每张卡片都模糊**很费性能。
 * 半透明在浅色底上已经很接近。开关在 [AppSwitches.USE_REAL_BLUR]。
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    corner: Dp = 16.dp,
    /** 左下角单独指定。做气泡的尖角用 —— 不传就和其它角一样。 */
    bottomStart: Dp = corner,
    content: @Composable ColumnScope.() -> Unit,
) {
    val realBlur = AppSwitches.USE_REAL_BLUR && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val shape = RoundedCornerShape(
        topStart = corner,
        topEnd = corner,
        bottomEnd = corner,
        bottomStart = bottomStart,
    )

    Surface(
        shape = shape,
        // 开真模糊时底色要更透，否则白色把糊出来的颜色盖住，开了等于没开
        color = if (realBlur) MirageColors.GlassSurfaceBlurred else MirageColors.GlassSurface,
        border = BorderStroke(1.dp, MirageColors.GlassBorderOnLight),
        modifier = modifier,
    ) {
        Box {
            if (realBlur) {
                // 卡片里重画一份背景再糊掉，充当「透过玻璃看到的东西」。
                // 它在最底下，上面才是半透明底色和正文
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clip(shape)
                        .graphicsLayer {
                            renderEffect = RenderEffect
                                .createBlurEffect(28f, 28f, Shader.TileMode.CLAMP)
                                .asComposeRenderEffect()
                        },
                ) {
                    AmbientBackdrop(modifier = Modifier.fillMaxSize())
                }
            }
            Column(content = content)
        }
    }
}
