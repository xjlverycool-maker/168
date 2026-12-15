package com.trackr.feature.bus.notice

import com.trackr.core.model.NoticeArticle
import com.trackr.core.model.NoticeSection
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 海报副标题摘要的取值顺序：编号小标题 → 涉及线路 → 首段正文。
 *
 * 用真实公告的标题形态做夹具：西安篇是「一、调整23路」这类带顿号的中文序号小标题，
 * 乌鲁木齐篇是「PART 02」「新增站点」这种没有顿号的小标题——后者不能进摘要。
 */
class NoticeRouteSummaryTest {

    private fun article(
        sections: List<NoticeSection>,
        relatedLines: List<String> = emptyList()
    ) = NoticeArticle(
        url = "https://www.chelaile.net.cn/nt4web/202612/017f551fd56f4ace891f6eca27484c25.html",
        title = "23路等3条线路调整",
        sections = sections,
        relatedLines = relatedLines
    )

    @Test
    fun joinsNumberedHeadingsAfterDunhao() {
        val a = article(
            listOf(
                NoticeSection.Heading("一、调整23路"),
                NoticeSection.Paragraph("为优化线网…"),
                NoticeSection.Heading("二、调整50路"),
                NoticeSection.Heading("三、调整157路")
            )
        )
        assertEquals("调整23路 · 调整50路 · 调整157路", noticeRouteSummary(a))
    }

    @Test
    fun ignoresHeadingsWithoutDunhaoAndFallsBackToRelatedLines() {
        val a = article(
            sections = listOf(
                NoticeSection.Heading("PART 02"),
                NoticeSection.Heading("新增站点"),
                NoticeSection.Paragraph("…")
            ),
            relatedLines = listOf("23路", "50路", "157路")
        )
        assertEquals("23路 · 50路 · 157路", noticeRouteSummary(a))
    }

    @Test
    fun fallsBackToFirstParagraphWhenNoHeadingsOrLines() {
        val a = article(
            listOf(
                NoticeSection.Paragraph("  受道路施工影响，自2026年12月5日起，部分线路临时停运，恢复时间另行通知，请乘客留意站牌公告。  "),
                NoticeSection.Paragraph("第二条不参与摘要")
            )
        )
        val summary = noticeRouteSummary(a)
        assertEquals(48, summary.length)
        assertEquals(true, summary.startsWith("受道路施工影响"))
    }

    @Test
    fun blankWhenNothingUsable() {
        assertEquals("", noticeRouteSummary(article(emptyList())))
    }

    @Test
    fun duplicateHeadingsAreCollapsed() {
        val a = article(
            listOf(
                NoticeSection.Heading("一、调整23路"),
                NoticeSection.Heading("二、调整23路")
            )
        )
        assertEquals("调整23路", noticeRouteSummary(a))
    }
}
