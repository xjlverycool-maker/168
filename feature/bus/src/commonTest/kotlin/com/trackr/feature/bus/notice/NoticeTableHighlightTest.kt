package com.trackr.feature.bus.notice

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 表格单元格的地铁/公交线路号高亮：只加 SpanStyle，不改动文本。
 */
class NoticeTableHighlightTest {

    private val highlight = Color(0xFF2563EB)

    @Test
    fun `地铁线路号整段高亮且原文一个字符不变`() {
        val source = "11号线上海赛车场站"
        val result = highlightLineNumbers(source, highlight)
        assertEquals(source, result.text)
        val span = result.spanStyles.single()
        assertEquals("11号线", source.substring(span.start, span.end))
        assertEquals(highlight, span.item.color)
        assertTrue(span.item.fontWeight != null, "高亮文本应为粗体")
    }

    @Test
    fun `一个单元格里的多个线路号各自高亮`() {
        val source = "2号线、11号线换乘"
        val result = highlightLineNumbers(source, highlight)
        assertEquals(source, result.text)
        assertEquals(
            listOf("2号线", "11号线"),
            result.spanStyles.map { source.substring(it.start, it.end) }
        )
    }

    @Test
    fun `公交线路号与带字母前缀的线路号一并高亮`() {
        val source = "23路、M194路接驳"
        val result = highlightLineNumbers(source, highlight)
        assertEquals(source, result.text)
        assertEquals(
            listOf("23路", "M194路"),
            result.spanStyles.map { source.substring(it.start, it.end) }
        )
    }

    @Test
    fun `没有线路号的单元格不产生高亮范围`() {
        assertEquals(emptyList(), highlightLineNumbers("永安公墓、乐乡公墓", highlight).spanStyles)
        assertEquals(emptyList(), highlightLineNumbers("12月22日冬至", highlight).spanStyles)
    }
}
