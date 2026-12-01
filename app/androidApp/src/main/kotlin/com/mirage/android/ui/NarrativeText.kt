package com.mirage.android.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.mirage.engine.text.InlineMarkup
import com.mirage.engine.text.MarkupStyle
import com.mirage.android.ui.theme.MirageColors

/**
 * 把正文的标记渲染成带样式的文字。
 *
 * 解析在引擎那边做（纯算、有单测），这里只负责「每种样式长什么样」——
 * 颜色和字重是跟着主题走的，放进引擎就改不动了。
 *
 * ## 三层文字
 *
 * 读的人要能一眼分清「谁在说话」和「发生了什么」，所以正文分三层：
 *
 * - **叙述**：正常颜色，占大多数；
 * - **「对话」**：比叙述更深，台词从段落里跳出来；
 * - ***动作***：比叙述更淡 + 斜体，像舞台提示，不跟台词抢注意力。
 *
 * 台词刻意**不用强调色**：强调色是给按钮和可点的东西用的，
 * 正文里出现一片橙字，会让人以为那些字能点。
 */
@Composable
fun narrativeText(raw: String): AnnotatedString {
    val marked = InlineMarkup.parse(raw)

    return buildAnnotatedString {
        append(marked.text)
        marked.spans.forEach { span ->
            // 解析出来的范围理论上一定落在文字里，但这里仍然裁一次：
            // 范围越界会直接抛异常，而一段正文显示不出来比样式不对严重得多
            val start = span.start.coerceIn(0, marked.text.length)
            val end = span.end.coerceIn(start, marked.text.length)
            if (start == end) return@forEach

            val style = when (span.style) {
                MarkupStyle.Bold -> SpanStyle(
                    fontWeight = FontWeight.SemiBold,
                    color = MirageColors.DialogueText,
                )

                // 动作：淡一档 + 斜体
                MarkupStyle.Italic -> SpanStyle(
                    fontStyle = FontStyle.Italic,
                    color = MirageColors.ActionText,
                )

                // 台词：只加深，不换色系
                MarkupStyle.Quote -> SpanStyle(
                    color = MirageColors.DialogueText,
                    fontWeight = FontWeight.Medium,
                )

                MarkupStyle.Code -> SpanStyle(fontFamily = FontFamily.Monospace)
            }
            addStyle(style, start, end)
        }
    }
}
