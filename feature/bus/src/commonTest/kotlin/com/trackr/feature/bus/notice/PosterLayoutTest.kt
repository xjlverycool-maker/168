package com.trackr.feature.bus.notice

import com.trackr.core.model.NoticeArticle
import com.trackr.core.model.NoticeSection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 海报排版纯逻辑锁：线路徽章提取、标题自适应字号与防孤字换行。
 *
 * 用真实公告的标题形态做夹具：上海冬至篇是 12 个汉字的标题 + 8 条涉及线路
 * （截图里 28sp 时「排」孤在第二行）；西安篇是带顿号的编号小标题。
 */
class PosterLayoutTest {

    private fun article(
        title: String = "多条线路冬至祭扫保障安排",
        relatedLines: List<String> = emptyList(),
        sections: List<NoticeSection> = emptyList()
    ) = NoticeArticle(
        url = "https://www.chelaile.net.cn/nt4web/202612/483d7e6926b2432fbec72f1e13b0063a.html",
        title = title,
        relatedLines = relatedLines,
        sections = sections
    )

    @Test
    fun `上海篇从涉及线路提取 8 个线路徽章并保持顺序`() {
        val tags = noticeRouteTags(
            article(
                relatedLines = listOf(
                    "2号线", "5号线", "8号线", "9号线",
                    "11号线", "16号线", "17号线", "18号线"
                )
            )
        )
        assertEquals(8, tags.size)
        assertEquals(listOf("2号线", "5号线", "8号线"), tags.take(3))
        assertEquals("18号线", tags.last())
    }

    @Test
    fun `西安篇从编号小标题提取公交线路徽章`() {
        val tags = noticeRouteTags(
            article(
                title = "23路等3条线路调整",
                sections = listOf(
                    NoticeSection.Heading("一、调整23路"),
                    NoticeSection.Heading("二、调整50路"),
                    NoticeSection.Heading("三、调整157路")
                )
            )
        )
        assertEquals(listOf("23路", "50路", "157路"), tags)
    }

    @Test
    fun `混合线路号去重且支持字母前缀`() {
        val tags = noticeRouteTags(
            article(
                title = "M194路与11号线接驳调整",
                sections = listOf(
                    NoticeSection.Heading("一、调整M194路"),
                    NoticeSection.Paragraph("自12月20日起，2号线、11号线、M194路同步调整，2号线首班不变。")
                )
            )
        )
        assertEquals(listOf("M194路", "11号线", "2号线"), tags)
    }

    @Test
    fun `12 字标题降一档字号即可单行放下`() {
        val title = "多条线路冬至祭扫保障安排"
        assertEquals(12, title.length)
        val fontSize = posterTitleFontSize(title.length)
        assertEquals(18, fontSize)
        assertTrue(fontSize * title.length <= 236, "236dp 内宽下 12 字标题必须能单行放下")
        assertEquals(title, balancePosterTitle(title), "能单行放下的标题不插换行")
    }

    @Test
    fun `长标题按行均分换行，不产生末尾孤字`() {
        val title = "关于2026年冬至期间部分公交线路临时调整的通告"
        assertEquals(24, title.length)
        val balanced = balancePosterTitle(title)
        val lines = balanced.split('\n')
        assertEquals(2, lines.size)
        assertTrue(lines.maxOf { it.length } - lines.minOf { it.length } <= 1)
        assertTrue(lines.all { it.length >= 2 })
        assertEquals(title, balanced.replace("\n", ""))
    }

    @Test
    fun `已有换行或超长标题保持原样`() {
        assertEquals("第一行\n第二行", balancePosterTitle("第一行\n第二行"))
        val veryLong = "一".repeat(60)
        assertFalse(balancePosterTitle(veryLong).contains('\n'))
        assertEquals(veryLong, balancePosterTitle(veryLong))
    }
}
