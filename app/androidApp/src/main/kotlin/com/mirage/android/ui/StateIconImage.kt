package com.mirage.android.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mirage.android.data.ImageStore
import java.io.File
import android.graphics.BitmapFactory

/**
 * 画一个状态栏图标。内置的和用户自己传的都能画。
 *
 * 两处都靠它:角色卡编辑页里那一行,以及聊天页顶部状态栏。
 * 各写一份的话,以后改图标尺寸要改两处,而且很容易漏掉一处。
 *
 * @param code 存进卡里的代号。内置图标是 `hp` 这样的词,用户传的是 `file:xxx`。
 */
@Composable
fun StateIconImage(
    code: String?,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
) {
    val context = LocalContext.current

    // 用户传的图
    val customFile = remember(code, context) {
        StateIcon.fileNameOf(code)?.let { name ->
            ImageStore(context).resolve(name)
        }
    }
    if (customFile != null) {
        CustomIconImage(file = customFile, modifier = modifier, size = size)
        return
    }

    // 内置图标
    StateIcon.of(code)?.let { icon ->
        Image(
            painter = painterResource(icon.drawable),
            contentDescription = stringResource(icon.label),
            contentScale = ContentScale.Fit,
            modifier = modifier.size(size).padding(2.dp),
        )
    }
}

/**
 * 画用户自己传的那张图。
 *
 * 用普通位图读,不走那套「按需解码 + 缓存」的图片库:图标最多一两百像素,
 * 一次读进内存就够了,为一个图标引一整个图片库不值当。
 *
 * 读不出来(文件被清掉了)就什么都不画 —— 这一行本来就有占位,
 * 缺个图标不影响别的。
 */
@Composable
private fun CustomIconImage(file: File, modifier: Modifier, size: Dp) {
    val bitmap = remember(file.path, file.lastModified()) {
        runCatching { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.size(size).padding(2.dp),
        )
    }
}
