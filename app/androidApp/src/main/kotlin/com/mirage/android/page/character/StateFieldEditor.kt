package com.mirage.android.page.character

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mirage.android.R
import com.mirage.android.ui.StateIcon
import com.mirage.android.ui.StateIconImage
import com.mirage.android.ui.theme.MirageColors
import com.mirage.engine.card.EditableStateField
import com.mirage.engine.state.FieldDisplay
import com.mirage.engine.state.StateValue

/**
 * 状态栏里一项的编辑卡片。
 *
 * 名字和键是同一个东西：键就是状态栏上这一项的身份，改键等于换一项 ——
 * 所以这里只给一个输入框，不做「显示名和键分开」那一套。卡作者本来也是
 * 直接拿中文当键用的。
 *
 * @param duplicate 这个键和前面某一项重名了。重名会在保存时互相盖掉，所以要当场说。
 * @param onMoveUp 往上挪一位。为 null 表示已经在最上面。
 * @param onMoveDown 往下挪一位。为 null 表示已经在最下面。
 */
@Composable
fun StateFieldCard(
    field: EditableStateField,
    duplicate: Boolean,
    onChange: (EditableStateField) -> Unit,
    onDelete: () -> Unit,
    onPickIcon: () -> Unit,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MirageColors.SurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // 第一行：键 + 删除
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.weight(1f)) {
                    PlainInput(
                        value = field.path,
                        onValueChange = { onChange(field.copy(path = it)) },
                        placeholder = stringResource(R.string.card_edit_state_new_path),
                        style = MaterialTheme.typography.bodyLarge,
                        bold = true,
                    )
                }

                // 这一列的上下顺序就是状态栏上的左右顺序，所以挪动按钮放在这里。
                // 到头那一端不给按钮 —— 摆一个点了没反应的箭头比没有更让人困惑
                MoveButton(R.drawable.icon_up_arrow, R.string.card_edit_state_move_up, onMoveUp)
                MoveButton(R.drawable.icon_expand_arrow, R.string.card_edit_state_move_down, onMoveDown)

                Image(
                    painter = painterResource(R.drawable.icon_small_close),
                    contentDescription = stringResource(R.string.card_edit_state_delete),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(26.dp)
                        .clickable(onClick = onDelete)
                        .padding(6.dp),
                )
            }

            Text(
                text = stringResource(R.string.card_edit_state_key, field.path),
                style = MaterialTheme.typography.labelSmall,
                color = MirageColors.TextTertiary,
            )
            if (duplicate) {
                Text(
                    text = stringResource(R.string.card_edit_state_dup),
                    style = MaterialTheme.typography.labelSmall,
                    color = MirageColors.Error,
                )
            }

            Spacer(Modifier.width(8.dp))

            // 第二行：四选一的形态
            DisplayPicker(
                current = field.display,
                onPick = { onChange(switchDisplay(field, it)) },
                modifier = Modifier.padding(top = 10.dp),
            )

            // 第三行：跟着形态走的输入
            when (field.display) {
                FieldDisplay.Gauge -> Row(modifier = Modifier.padding(top = 10.dp)) {
                    NumberBox(
                        label = stringResource(R.string.card_edit_state_initial_label),
                        value = numberText(field.initial),
                        onValueChange = { onChange(field.copy(initial = parseNumber(it, field.initial))) },
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    NumberBox(
                        label = stringResource(R.string.card_edit_state_min),
                        value = field.min?.let { trimNumber(it) }.orEmpty(),
                        onValueChange = { onChange(field.copy(min = it.toDoubleOrNull())) },
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    NumberBox(
                        label = stringResource(R.string.card_edit_state_max),
                        value = field.max?.let { trimNumber(it) }.orEmpty(),
                        onValueChange = { onChange(field.copy(max = it.toDoubleOrNull())) },
                        modifier = Modifier.weight(1f),
                    )
                }

                FieldDisplay.Number -> Row(modifier = Modifier.padding(top = 10.dp)) {
                    NumberBox(
                        label = stringResource(R.string.card_edit_state_current),
                        value = numberText(field.initial),
                        onValueChange = { onChange(field.copy(initial = parseNumber(it, field.initial))) },
                        modifier = Modifier.weight(1f),
                    )
                }

                FieldDisplay.Toggle -> Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.card_edit_state_hold),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MirageColors.TextPrimary,
                        )
                        Text(
                            text = stringResource(R.string.card_edit_state_hold_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MirageColors.TextSecondary,
                        )
                    }
                    Switch(
                        checked = (field.initial as? StateValue.BoolValue)?.value ?: false,
                        onCheckedChange = { onChange(field.copy(initial = StateValue.BoolValue(it))) },
                        colors = SwitchDefaults.colors(checkedTrackColor = MirageColors.Accent),
                    )
                }

                // 文本和标签都是一行字。标签在状态栏上画成一串，但改的时候
                // 就是写一行内容，不单独做一套录入
                else -> Box(modifier = Modifier.padding(top = 10.dp)) {
                    FilledInput(
                        value = textOf(field.initial),
                        onValueChange = { onChange(field.copy(initial = StateValue.StringValue(it))) },
                    )
                }
            }

            IconRow(code = field.icon, onPick = onPickIcon)
        }
    }
}

/**
 * 往上 / 往下挪一位的小箭头。
 *
 * [onClick] 为 null 表示已经到头了，这时整个不画 —— 留一个点了没反应的
 * 箭头在那儿，用户会反复点它然后怀疑是卡了。
 */
@Composable
private fun MoveButton(icon: Int, description: Int, onClick: (() -> Unit)?) {
    if (onClick == null) {
        // 占住同样的宽度，不然到头那一项的删除键会左右跳
        Spacer(Modifier.width(26.dp))
        return
    }
    Image(
        painter = painterResource(icon),
        contentDescription = stringResource(description),
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .size(26.dp)
            .clickable(onClick = onClick)
            .padding(6.dp),
    )
}

/** 四选一：这一项在状态栏上画成什么样。 */
@Composable
private fun DisplayPicker(
    current: FieldDisplay,
    onPick: (FieldDisplay) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 标签形态不摆出来：它是给列表类的项用的，卡里本来就少，
    // 而且误点一下会把一串物品变成一行字
    val options = listOf(
        FieldDisplay.Number to R.string.card_edit_display_number,
        FieldDisplay.Gauge to R.string.card_edit_display_gauge,
        FieldDisplay.Text to R.string.card_edit_display_text,
        FieldDisplay.Toggle to R.string.card_edit_display_toggle,
    )

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        options.forEach { (display, labelRes) ->
            val selected = display == current ||
                // 标签形态没有自己的按钮，归到「文本」底下，免得一个都不高亮
                (current == FieldDisplay.Tags && display == FieldDisplay.Text)
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (selected) MirageColors.Surface else MirageColors.SurfaceVariant,
                border = if (selected) {
                    androidx.compose.foundation.BorderStroke(1.dp, MirageColors.Divider)
                } else {
                    null
                },
                modifier = Modifier.weight(1f).clickable { onPick(display) },
            ) {
                Text(
                    text = stringResource(labelRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) MirageColors.TextPrimary else MirageColors.TextSecondary,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
                )
            }
        }
    }
}

/** 图标那一行：圆形图标 + 说明 + 更换。 */
@Composable
private fun IconRow(code: String?, onPick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MirageColors.Surface,
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp).clickable(onClick = onPick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (code != null) {
                StateIconImage(code = code, size = 28.dp)
            } else {
                // 没选图标时放一个空的圆占位，这一行的高度才不会跳
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .padding(2.dp)
                        .background(MirageColors.SurfaceVariant, CircleShape),
                )
            }

            Spacer(Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    // 内置图标报它的名字；自己传的图统一叫「自定义」——
                    // 文件名是一串时间戳，显示出来没有任何意义
                    text = StateIcon.of(code)?.let { stringResource(it.label) }
                        ?: if (code != null) {
                            stringResource(R.string.icon_name_custom)
                        } else {
                            stringResource(R.string.card_edit_state_icon_none)
                        },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MirageColors.TextPrimary,
                )
                Text(
                    text = stringResource(R.string.card_edit_state_icon_sub),
                    style = MaterialTheme.typography.labelSmall,
                    color = MirageColors.TextSecondary,
                )
            }

            Text(
                text = stringResource(R.string.card_edit_state_icon_change),
                style = MaterialTheme.typography.bodySmall,
                color = MirageColors.TextSecondary,
            )
        }
    }
}

/** 带小标题的数字输入格。 */
@Composable
private fun NumberBox(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MirageColors.TextSecondary,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        FilledInput(value = value, onValueChange = onValueChange, numeric = true)
    }
}

/** 白底圆角输入框。 */
@Composable
private fun FilledInput(
    value: String,
    onValueChange: (String) -> Unit,
    numeric: Boolean = false,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MirageColors.Surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = numeric,
                keyboardOptions = if (numeric) {
                    KeyboardOptions(keyboardType = KeyboardType.Number)
                } else {
                    KeyboardOptions.Default
                },
                textStyle = MaterialTheme.typography.bodyMedium
                    .copy(color = MirageColors.TextPrimary),
                cursorBrush = SolidColor(MirageColors.Accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** 没有底色的输入框，用在那种「看着像标题、其实能改」的地方。 */
@Composable
private fun PlainInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    style: androidx.compose.ui.text.TextStyle,
    bold: Boolean = false,
) {
    Box {
        if (value.isEmpty()) {
            Text(text = placeholder, style = style, color = MirageColors.TextTertiary)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = style.copy(
                color = MirageColors.TextPrimary,
                fontWeight = if (bold) FontWeight.Medium else FontWeight.Normal,
            ),
            cursorBrush = SolidColor(MirageColors.Accent),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * 换形态时把开局值也转过去。
 *
 * 不转的话会出现「形态是开关、值却是一句话」，存回卡里就是一项前后矛盾的内容。
 * 转不过去的（把一段文字改成数字）退回 0，而不是留着原值。
 */
private fun switchDisplay(field: EditableStateField, display: FieldDisplay): EditableStateField {
    val initial = when (display) {
        FieldDisplay.Toggle -> StateValue.BoolValue(
            (field.initial as? StateValue.BoolValue)?.value ?: false,
        )

        FieldDisplay.Number, FieldDisplay.Gauge ->
            field.initial as? StateValue.IntValue
                ?: field.initial as? StateValue.DoubleValue
                ?: StateValue.IntValue(numberText(field.initial).toLongOrNull() ?: 0)

        else -> StateValue.StringValue(textOf(field.initial))
    }
    // 从进度条换走之后，上下限就没有意义了 —— 留着的话它们还在卡里生效，
    // 而界面上已经看不到这两个格子，用户没法改也不知道它们存在
    return if (display == FieldDisplay.Gauge) {
        field.copy(display = display, initial = initial)
    } else {
        field.copy(display = display, initial = initial, min = null, max = null)
    }
}

/** 值显示成一行字，给文本框用。 */
private fun textOf(value: StateValue): String = when (value) {
    is StateValue.StringValue -> value.value
    is StateValue.IntValue -> value.value.toString()
    is StateValue.DoubleValue -> trimNumber(value.value)
    is StateValue.BoolValue -> value.value.toString()
    else -> ""
}

/** 值显示成数字，非数字的给空串。 */
private fun numberText(value: StateValue): String = when (value) {
    is StateValue.IntValue -> value.value.toString()
    is StateValue.DoubleValue -> trimNumber(value.value)
    else -> ""
}

/**
 * 数字输入转回值。
 *
 * 输到一半（空串、只有一个负号）时保持原值不动，不然会在打字途中被改成 0，
 * 光标还会跳。整数就存整数 —— 存成小数的话状态栏上会显示「60.0」。
 */
private fun parseNumber(text: String, fallback: StateValue): StateValue {
    val trimmed = text.trim()
    if (trimmed.isEmpty() || trimmed == "-") return fallback
    trimmed.toLongOrNull()?.let { return StateValue.IntValue(it) }
    trimmed.toDoubleOrNull()?.let { return StateValue.DoubleValue(it) }
    return fallback
}

/** 小数去掉无意义的尾零。 */
private fun trimNumber(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()
