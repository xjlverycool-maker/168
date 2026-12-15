/*
 * 公告正文的公文排版：首行缩进 2em、1.5 倍行高、线路号与日期/票制关键词高亮。
 *
 * 对齐官方 H5 实测参数（Chrome DevTools 手机模拟器）：
 * - body: font 18px "Noto Sans CJK SC"，line-height 27px（1.5 倍），padding 15px；
 * - 正文段 `<p style="text-indent: 2em">` 首行缩进两个汉字宽度；作者行与落款不缩进；
 * - 注意不能用 `String.trim()` 后再加缩进：官方有的模板把 `\u3000\u3000` 直接写在文本里，
 *   不先剥掉会和 TextIndent 叠加成 4 个字符。这里只剥开头空白，尾部保持原样。
 *
 * 行高与字号用 18sp / 27sp 而不是 17sp / 26sp：前者才是 18px × 1.5 的严格换算，
 * 且 `sp` 会跟随系统字号缩放；首行缩进用 `2.em` 同样随字号自适应。
 */
package com.trackr.feature.bus.notice

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** 地铁线路号（`2号线`、`11号线`）与公交线路号（`23路`、`M194路`），前后缀不拆开 */
internal val NOTICE_LINE_NUMBER_PATTERN = Regex("""(?<![0-9A-Za-z])(?:[A-Za-z]?\d+路|\d+号线)""")

/** 首末班时间、票制与日期：用 tertiary 色 SemiBold 做次级强调，不与 primary 的线路号抢主次 */
private val NOTICE_INFO_PATTERN =
    Regex("""(首班|末班)\d{1,2}:\d{2}|两元一票制|一票制|\d{1,2}月\d{1,2}日""")

/** 短于该长度的段落视为短句（如「特此公告」），不做首行缩进 */
private const val MIN_INDENT_LENGTH = 10

/** 落款、备注、特此公告这类标签式段落顶格排版，避免出现「来源」也缩进两格 */
private val NON_INDENT_PREFIXES = listOf("来源：", "来源:", "特此公告", "备注：", "备注:")

/** 剥掉 HTML 文本开头残留的半角/全角空格、NBSP、零宽字符与换行；只剥开头，避免改变原文内容 */
internal fun stripLeadingNoticePadding(text: String): String =
    text.trimStart(' ', '\t', '\n', '\r', '\u00A0', '\u3000', '\u200B')

/**
 * 正文段落是否需要首行缩进：
 * 长正文缩进 2em；「来源：」「特此公告」「备注：」等短句/落款顶格。
 */
internal fun shouldIndentFirstLine(text: String): Boolean {
    val clean = stripLeadingNoticePadding(text)
    return clean.length > MIN_INDENT_LENGTH && NON_INDENT_PREFIXES.none { clean.startsWith(it) }
}

/**
 * 生成带缩进与高亮的正文 [AnnotatedString]，纯函数便于单元测试。
 *
 * @param indentFirstLine 是否首行缩进 2em；由 [shouldIndentFirstLine] 决定
 * @param lineColor 线路号高亮色（主题 primary）
 * @param infoColor 日期/票制关键词强调色（主题 tertiary）
 */
internal fun buildHighlightedNoticeText(
    text: String,
    lineColor: androidx.compose.ui.graphics.Color,
    infoColor: androidx.compose.ui.graphics.Color,
    indentFirstLine: Boolean
): AnnotatedString {
    val clean = stripLeadingNoticePadding(text)
    return buildAnnotatedString {
        if (indentFirstLine) {
            withStyle(ParagraphStyle(textIndent = TextIndent(firstLine = 2.em))) {
                append(clean)
            }
        } else {
            append(clean)
        }
        NOTICE_LINE_NUMBER_PATTERN.findAll(clean).forEach { match ->
            addStyle(
                style = SpanStyle(color = lineColor, fontWeight = FontWeight.Bold),
                start = match.range.first,
                end = match.range.last + 1
            )
        }
        NOTICE_INFO_PATTERN.findAll(clean).forEach { match ->
            addStyle(
                style = SpanStyle(color = infoColor, fontWeight = FontWeight.SemiBold),
                start = match.range.first,
                end = match.range.last + 1
            )
        }
    }
}

/**
 * 公告正文段落文本：首行缩进 2em + 1.5 倍行高 + 线路号/日期票制高亮。
 *
 * 只负责文字排版，外层是否套 Surface 卡片由调用方决定。
 */
@Composable
internal fun HighlightedNoticeText(
    text: String,
    modifier: Modifier = Modifier
) {
    val lineColor = MaterialTheme.colorScheme.primary
    val infoColor = MaterialTheme.colorScheme.tertiary
    val cleanText = remember(text) { stripLeadingNoticePadding(text) }
    val indent = remember(cleanText) { shouldIndentFirstLine(cleanText) }
    val annotatedText = remember(cleanText, indent, lineColor, infoColor) {
        buildHighlightedNoticeText(
            text = cleanText,
            lineColor = lineColor,
            infoColor = infoColor,
            indentFirstLine = indent
        )
    }
    Text(
        text = annotatedText,
        // 官方 mobile.css：18px / 27px = 1.5 倍行高；Word 里大致对应小四/固定 20 磅的阅读密度
        style = MaterialTheme.typography.bodyLarge.copy(
            fontSize = 18.sp,
            lineHeight = 27.sp
        ),
        modifier = modifier
    )
}
