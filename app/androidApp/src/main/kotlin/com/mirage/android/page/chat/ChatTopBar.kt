package com.mirage.android.page.chat

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mirage.android.R
import com.mirage.android.ui.theme.MirageColors

/**
 * 聊天页顶栏：角色名 + 这一局的标题，右边是更多操作。
 *
 * 角色名用大一号的字，下面一行小字写当前这一局叫什么 ——
 * 一个人可能用同一张卡开好几局，光看角色名分不出是哪一局。
 *
 * @param onSettings 点右上角，进「本局设置」。为 null 时不显示那个按钮。
 */
@Composable
fun ChatTopBar(
    characterName: String?,
    sessionTitle: String?,
    /** 点左上角返回。为 null 时不显示返回键 —— 没有上一层的页面不该摆一个点了没用的按钮。 */
    onBack: (() -> Unit)? = null,
    onSettings: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        onBack?.let {
            Image(
                painter = painterResource(R.drawable.icon_left_arrow),
                contentDescription = stringResource(R.string.chat_back),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size(26.dp)
                    .clickable(onClick = it)
                    .padding(5.dp),
            )
            Spacer(Modifier.width(8.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                // 没导卡时退回 App 名字，不留一片空白
                text = characterName ?: stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleMedium,
                color = MirageColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            sessionTitle?.takeIf { it.isNotBlank() }?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MirageColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        onSettings?.let {
            Spacer(Modifier.width(8.dp))
            Image(
                painter = painterResource(R.drawable.icon_more),
                contentDescription = stringResource(R.string.chat_settings),
                modifier = Modifier
                    .size(18.dp)
                    .clickable(onClick = it),
            )
        }
    }
}
