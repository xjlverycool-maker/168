package com.trackr.feature.bus.notice

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 公文正文排版的行为锁：剥前导空白、2em 首行缩进、线路号与日期/票制高亮。
 */
class HighlightedNoticeTextTest {

    private val lineColor = Color(0xFF1D4ED8)
    private val infoColor = Color(0xFF0F766E)

    @Test
    fun `开头全角空格与NBSP会被剥掉，首行缩进严格 2em`() {
        val raw = "\u3000\u3000\u00A0 今年冬至是12月22日（星期二），12月12日为祭扫高峰日。"
        val clean = stripLeadingNoticePadding(raw)
        assertEquals("今年冬至是12月22日（星期二），12月12日为祭扫高峰日。", clean, "只剥开头空白，正文一个字不改")
        assertTrue(shouldIndentFirstLine(clean))

        val result = buildHighlightedNoticeText(
            text = raw,
            lineColor = lineColor,
            infoColor = infoColor,
            indentFirstLine = true
        )
        assertEquals(clean, result.text)
        val paragraph = result.paragraphStyles.single()
        assertEquals(0, paragraph.start)
        assertEquals(clean.length, paragraph.end)
        assertEquals(2.em, paragraph.item.textIndent?.firstLine, "首行缩进必须是当前字号下的 2 个汉字宽")
    }

    @Test
    fun `短句与落款顶格不缩进`() {
        listOf("特此公告", "备注：短驳车 20 分钟一班", "来源：上海交通", "来源: 平谷交通局").forEach { text ->
            assertFalse(shouldIndentFirstLine(text), "「$text」不该首行缩进")
            val result = buildHighlightedNoticeText(text, lineColor, infoColor, indentFirstLine = false)
            assertTrue(result.paragraphStyles.isEmpty(), "「$text」不该带 ParagraphStyle")
            assertEquals(text, result.text)
        }
    }

    @Test
    fun `线路号用 primary 加粗，日期与票制用 tertiary 强调`() {
        val source = "2号线、11号线换乘23路，12月22日首班05:30两元一票制。"
        val result = buildHighlightedNoticeText(
            text = source,
            lineColor = lineColor,
            infoColor = infoColor,
            indentFirstLine = true
        )
        assertEquals(source, result.text, "高亮只加 SpanStyle，不改写原文")

        val spans = result.spanStyles.map { span ->
            Triple(source.substring(span.start, span.end), span.item.color, span.item.fontWeight)
        }
        assertEquals(
            listOf("2号线", "11号线", "23路"),
            spans.filter { it.second == lineColor }.map { it.first }
        )
        assertTrue(spans.filter { it.second == lineColor }.all { it.third == FontWeight.Bold })

        assertEquals(
            listOf("12月22日", "首班05:30", "两元一票制"),
            spans.filter { it.second == infoColor }.map { it.first }
        )
        assertTrue(spans.filter { it.second == infoColor }.all { it.third == FontWeight.SemiBold })
        assertNotNull(result.spanStyles.firstOrNull())
    }
}
