package com.mirage.android.page.chat

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mirage.android.R
import com.mirage.android.ui.GlassCard
import com.mirage.android.ui.StateIconImage
import com.mirage.android.ui.stateValueText
import com.mirage.android.ui.theme.MirageColors
import com.mirage.engine.state.FieldDisplay
import com.mirage.engine.state.FieldPresentation
import com.mirage.engine.state.HudOrder
import com.mirage.engine.state.StateDisplayProfile
import com.mirage.engine.state.StateValue
import com.mirage.engine.state.asNumberOrNull

/**
 * 状态栏。
 *
 * 显示的是代码确认之后的数值，不是模型说的数值 —— 两者可能不一样，
 * 而用户关心的永远是前者。
 *
 * 收起时横着排几项，一眼看清处境；展开才逐行列全部 ——
 * 文字型的那些（地点、衣着）往往很长，横排放不下。
 *
 * 🔴 **没导角色卡时整个不显示。** 状态值是跟着卡走的，没有卡就没有状态，
 * 这时显示一组内置的占位数字只会让人以为那是真的。
 */
@Composable
fun StatePanel(
    values: Map<String, StateValue>,
    display: StateDisplayProfile,
    expanded: Boolean,
    onToggle: () -> Unit,
    /** 这一局有没有角色卡。没有就整个不显示。 */
    hasCard: Boolean,
    /**
     * 用户排过的顺序。空表示没排过，这时按名字排。
     *
     * 顺序只在本地存着：它是「我习惯先看哪几项」的偏好，和卡的内容无关。
     */
    hudOrder: List<String> = emptyList(),
    /** 点了会把最近一轮重新算一次。为 null 表示现在没有可重算的轮次。 */
    onResettle: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (!hasCard || values.isEmpty()) return

    // 被某条进度条用作满值的那些项不单独占一行 —— 进度条上已经写着「当前 / 满值」，
    // 再来一行「满值 60」纯属重复，项数一多真正要看的数值就被挤下去了
    val shownAsMax = values.keys.mapNotNull { display.of(it)?.maxPath }.toSet()

    // 先去掉那些「只作为别人的满值存在」的项，再按用户排过的顺序摆好。
    // 没排过的按名字排 —— 跟着表的遍历顺序走的话，某一项变了就可能整列重排，
    // 看起来像数据在乱跳
    val arranged = HudOrder.arrange(
        paths = values.keys.filter { it !in shownAsMax },
        saved = hudOrder,
    )
    val entries = arranged.mapNotNull { path -> values[path]?.let { path to it } }

    GlassCard(
        corner = 14.dp,
        modifier = modifier.fillMaxWidth().padding(bottom = 8.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            CollapsedRow(
                entries = entries,
                values = values,
                display = display,
                expanded = expanded,
                onToggle = onToggle,
            )

            if (!expanded) return@Column

            entries.forEach { (path, value) ->
                StateRow(path = path, value = value, values = values, display = display)
            }

            // 重算入口只在展开后出现：它是「算得不对，再来一次」这种偶尔的操作，
            // 收起那一行要留给数值本身
            onResettle?.let { action ->
                TextButton(
                    onClick = action,
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    Text(stringResource(R.string.state_panel_resettle))
                }
            }
        }
    }
}

/**
 * 收起时的那一行：横排几项 + 右边的展开箭头。
 *
 * **几项是按屏幕宽度算出来的，不是写死的。** 每项占的宽度差不多固定
 * （名字 + 数值 + 间距），用可用宽度去除就知道放得下几项 ——
 * 小屏少放两项，总比挤成一团或者被截断好。
 */
@Composable
private fun CollapsedRow(
    entries: List<Pair<String, StateValue>>,
    values: Map<String, StateValue>,
    display: StateDisplayProfile,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BoxWithConstraints(modifier = Modifier.weight(1f)) {
            // 一项大概多宽：名字两三个字 + 数值 + 项间距。
            // 估得略宽一点，宁可少放一项也不要放不下
            val perItem = 92.dp
            val fits = (maxWidth / perItem).toInt().coerceIn(1, MAX_COLLAPSED_COUNT)

            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                entries.take(fits).forEach { (path, value) ->
                    CollapsedItem(path = path, value = value, values = values, display = display)
                }
            }
        }

        // 图标给的是一张方图，直接按 size 贴会顶到边。
        // 外面留一圈内边距、里面按 Fit 缩放，才不会被切掉
        Image(
            painter = painterResource(
                if (expanded) R.drawable.icon_fold_arrow_gray else R.drawable.icon_expand_arrow,
            ),
            contentDescription = stringResource(
                if (expanded) R.string.state_panel_hide else R.string.state_panel_show,
            ),
            contentScale = ContentScale.Fit,
            modifier = Modifier
                // 外框给足让点击区域舒服，里面留边防止图形顶到边缘。
                // 图标原图约 17~21dp，这里缩到 16dp 显示 —— 缩小不会糊，放大才会
                .size(30.dp)
                .clickable(onClick = onToggle)
                .padding(7.dp),
        )
    }
}

/** 收起那一行里的一项：名字 + 值。 */
@Composable
private fun CollapsedItem(
    path: String,
    value: StateValue,
    values: Map<String, StateValue>,
    display: StateDisplayProfile,
) {
    // 有满值的写成「88/120」，一眼能看出还剩多少
    val presentation = display.of(path)
    val maxValue = maxOf(presentation, values)
    val shown = if (maxValue != null && maxValue > 0.0) {
        stateValueText(value) + "/" + trimNumber(maxValue)
    } else {
        stateValueText(value)
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        // 用户在角色卡编辑页给这一项挑过图标才画。没挑过就不占这个位置。
        // 内置图标和自己传的图都走同一个组件
        presentation?.icon?.let { code ->
            StateIconImage(code = code, size = 16.dp, modifier = Modifier.padding(end = 3.dp))
        }
        Text(
            // 完整路径（像「角色/状态/生命」）横着排几项就满了，取最后一段 ——
            // 那通常就是人看得懂的那个词
            text = path.substringAfterLast('/'),
            style = MaterialTheme.typography.labelSmall,
            color = MirageColors.TextSecondary,
            maxLines = 1,
        )
        Text(
            text = shown,
            style = MaterialTheme.typography.labelLarge,
            color = MirageColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}

/**
 * 展开后的一行。
 *
 * 进度条这一行会同时写出「当前 / 满值」的数字 —— 只有条没有数字的话，
 * 用户看不出来到底还剩多少，而这正是他看状态栏想知道的事。
 */
@Composable
private fun StateRow(
    path: String,
    value: StateValue,
    values: Map<String, StateValue>,
    display: StateDisplayProfile,
) {
    val presentation = display.of(path)
    val maxValue = maxOf(presentation, values)
    val current = value.asNumberOrNull()

    // 满值还没准备好（为 0 或缺失）时退回写数字。
    // 真按 0 去画，进度条会显示成满格或者直接报错，两种都比写个数字更糟
    val drawGauge = presentation?.display == FieldDisplay.Gauge &&
        current != null && maxValue != null && maxValue > 0.0

    Column(modifier = Modifier.padding(vertical = 3.dp)) {
        Text(
            text = if (drawGauge) {
                stringResource(
                    R.string.state_panel_gauge_entry,
                    path,
                    stateValueText(value),
                    trimNumber(maxValue!!),
                )
            } else {
                stringResource(R.string.state_panel_entry, path, stateValueText(value))
            },
            style = MaterialTheme.typography.bodySmall,
            color = MirageColors.TextSecondary,
        )
        if (drawGauge) {
            LinearProgressIndicator(
                // 超出满值时按满格画。数值本身不动 —— 显示层不该替代码去改数据
                progress = { (current!! / maxValue!!).coerceIn(0.0, 1.0).toFloat() },
                color = MirageColors.Accent,
                trackColor = MirageColors.SurfaceVariant,
                modifier = Modifier.fillMaxWidth().height(4.dp).padding(top = 2.dp),
            )
        }
    }
}

/**
 * 这一项的满格值是多少。
 *
 * 两种来源：用户自己填的固定值，或者「满值存在另一项里」。
 * 用户填过就用他填的 —— 那是明确的意思表示，比从命名猜出来的那一项更可信。
 */
private fun maxOf(
    presentation: FieldPresentation?,
    values: Map<String, StateValue>,
): Double? = presentation?.maxValue
    ?: presentation?.maxPath?.let { values[it]?.asNumberOrNull() }

/** 满值通常是整数，去掉没意义的尾零再显示。 */
private fun trimNumber(value: Double): String {
    val text = value.toString()
    if (!text.contains('.')) return text
    return text.trimEnd('0').trimEnd('.')
}

/** 收起时最多横排几项。再多就算屏幕放得下，一行里塞满数字也看不过来。 */
private const val MAX_COLLAPSED_COUNT = 5
