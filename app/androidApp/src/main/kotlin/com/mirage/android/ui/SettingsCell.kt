package com.mirage.android.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.mirage.android.R
import com.mirage.android.ui.theme.MirageColors

/**
 * 设置页里的一组设置项：小标题 + 一张卡片包住若干行。
 *
 * 分组是为了让人能扫着找 —— 一整页二十几行平铺下来，找哪一项都得从头读。
 */
@Composable
fun SettingsGroup(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth().padding(bottom = 18.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MirageColors.TextSecondary,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
        )
        GlassCard(corner = 14.dp, content = content)
    }
}

/**
 * 设置页里的一行：标题（+ 说明）+ 右侧内容。
 *
 * @param value 右边显示的当前值，比如模型名、「已配置」。
 * @param onClick 为 null 时这一行不可点，也不显示右箭头 —— 不能点却摆个箭头最容易误导。
 * @param trailing 右边放自定义内容（开关之类）。给了它就不显示 [value] 和箭头。
 */
@Composable
fun SettingsCell(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    value: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MirageColors.TextPrimary,
            )
            subtitle?.takeIf { it.isNotBlank() }?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MirageColors.TextSecondary,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }

        if (trailing != null) {
            trailing()
            return@Row
        }

        value?.let {
            Spacer(Modifier.width(8.dp))
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                color = MirageColors.TextSecondary,
            )
        }
        if (onClick != null) {
            Image(
                painter = painterResource(R.drawable.icon_right_arrow_gray),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.padding(start = 6.dp).size(14.dp),
            )
        }
    }
}

/** 同一组里两行之间的分隔线。左边留出和文字一样的缩进，线才不会顶到卡片边。 */
@Composable
fun CellDivider() {
    HorizontalDivider(
        color = MirageColors.Divider,
        modifier = Modifier.padding(start = 14.dp),
    )
}
