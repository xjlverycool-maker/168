/*
 * 公告解析器的行为锁：样本全部是**真实线上页面**，不是手写 HTML。
 *
 * 五个样本对应四种体裁（sha256 见 resources/chelaile/SOURCES.md）：
 * - xian-017f551f      西安：h1 + 同级 div.chelaile2022 + 27 个 <p>，含「一、二、三」伪标题、3 张 /universe/ 线路图
 * - beijing-fbb4c571   北京：h1 + <p> 包住 div.chelaile2022 + 1 段正文 + 「来源：北京公交集团」
 * - urumqi-3f5f5c1f    乌鲁木齐：同上但没有来源行，正文只有一段「因下雪…15:00 暂时停运」
 * - urumqi-ec0ee83f    乌鲁木齐：135 编辑器多层 <section> 嵌套，没有日期 div
 *
 * 这些用例专门盯住那些「看起来能过、实际上会静默出错」的点：NBSP 空段落、
 * 元信息 div 被包在 <p> 里、正文图混在引流图中间、135 编辑器的 PART 编号。
 */
package com.trackr.core.network.chelaile

import com.trackr.core.model.NoticeChangeType
import com.trackr.core.model.NoticeSection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class NoticeArticleParserTest {

    private fun sample(name: String): String =
        checkNotNull(javaClass.getResourceAsStream("/chelaile/$name")) { "缺少测试样本 $name" }
            .bufferedReader()
            .use { it.readText() }

    private fun parse(name: String) = assertNotNull(
        NoticeArticleParser.parse("https://www.chelaile.net.cn/nt4web/202612/$name", sample(name)),
        "样本 $name 应能解析出正文"
    )

    private fun com.trackr.core.model.NoticeArticle.allText(): List<String> = sections.map {
        when (it) {
            is NoticeSection.Heading -> it.text
            is NoticeSection.Paragraph -> it.text
            is NoticeSection.Image -> it.url
            is NoticeSection.StationChange -> it.label
        }
    }

    @Test
    fun `西安篇 — 标题、作者、日期、来源与涉及线路`() {
        val article = parse("xian-017f551f.html")
        assertEquals("23路等3条线路调整", article.title)
        assertEquals("车来了", article.author)
        assertEquals("2026年12月1日", article.publishDate)
        assertEquals("西安市公共交通集团有限公司", article.source)
        assertEquals(listOf("23路", "50路", "157路"), article.relatedLines)
        assertTrue(article.hasBody)
    }

    @Test
    fun `西安篇 — 五张可见图全部保留且协议统一升级`() {
        val images = parse("xian-017f551f.html").sections.filterIsInstance<NoticeSection.Image>()
        assertEquals(
            5, images.size,
            "头部 banner + 3 张线路图 + 尾部 GIF；按 /universe/ 或 .gif 过滤会漏图（旧实现的错误）"
        )
        assertTrue(images.all { it.url.startsWith("https://") }, "http:// 明文图必须升级为 https")
        assertEquals(3, images.count { it.url.contains("/universe/") }, "3 张线路图")
        assertEquals(1, images.count { it.isAnimated }, "尾部 GIF 必须标成动图，UI 要出「动图」角标")
        assertTrue(
            images.none { it.url.contains("3IRCbjgq") },
            "display:none 的统计像素不该进正文"
        )
        assertTrue(
            images.first().url.startsWith("https://cdn.smartimg.chelaile.net.cn/"),
            "首图应是头部 banner，实际：${images.first().url}"
        )
        assertTrue(images.last().isAnimated, "末图应是尾部 GIF，实际：${images.last().url}")
    }

    @Test
    fun `西安篇 — 分享参数对齐官方 cllforshare (desc=涉及线路)`() {
        val article = parse("xian-017f551f.html")
        // cllforshare.js: desc = document.getElementById('hidzy').value
        assertEquals("23路、50路、157路", article.shareDescription)
        // 该篇 #icon4share 为空，封面回退到第一张静态图（头部 banner），而不是 GIF
        assertEquals("", article.shareImageUrl)
        assertTrue(
            article.coverImageUrl.startsWith("https://cdn.smartimg.chelaile.net.cn/"),
            "分享封面应为首张静态图，实际：${article.coverImageUrl}"
        )
    }

    @Test
    fun `西安篇 — 中文序号伪标题识别为 Heading`() {
        val headings = parse("xian-017f551f.html").sections
            .filterIsInstance<NoticeSection.Heading>()
            .map { it.text }
        assertEquals(listOf("一、调整23路", "二、调整50路", "三、调整157路"), headings)
    }

    @Test
    fun `西安篇 — 新增取消调整三类站点变更都能拆出站点`() {
        val changes = parse("xian-017f551f.html").sections
            .filterIsInstance<NoticeSection.StationChange>()

        val added = changes.filter { it.type == NoticeChangeType.ADDED }
        assertEquals(2, added.size, "23 路与 50 路各有一段「新增站点4个」")
        assertTrue(added.all { it.stations.size == 4 })

        val removed = changes.filter { it.type == NoticeChangeType.REMOVED }
        assertEquals(3, removed.size)
        assertTrue(
            removed.any { it.stations.size == 11 },
            "157 路「取消站点11个」必须完整拆出 11 个站名"
        )

        val modified = changes.filter { it.type == NoticeChangeType.MODIFIED }
        assertEquals(1, modified.size)
        assertEquals("调整站点1个", modified.single().label)
    }

    @Test
    fun `西安篇 — 空段落被过滤且正文段落数正确`() {
        val article = parse("xian-017f551f.html")
        val paragraphs = article.sections.filterIsInstance<NoticeSection.Paragraph>()
        assertEquals(8, paragraphs.size, "含「特此公告」共 8 段；两个 &nbsp; 空段必须被丢掉")
        assertEquals("特此公告", paragraphs.last().text)
    }

    @Test
    fun `北京篇 — 元信息 div 被包在 p 里仍能取到日期`() {
        val article = parse("beijing-fbb4c571.html")
        assertEquals("12月16日起，25路、71路站点调整", article.title)
        assertEquals("车来了", article.author)
        // 这一条是重点：<p><div class="chelaile2022">车来了 2026年12月13日</div></p>
        assertEquals("2026年12月13日", article.publishDate)
        assertEquals("北京公交集团", article.source)
        assertEquals(listOf("25路", "71路"), article.relatedLines)
    }

    @Test
    fun `北京篇 — 只有首尾品牌图，正文没有线路图`() {
        val article = parse("beijing-fbb4c571.html")
        assertEquals(
            2, article.images.size,
            "头部 banner + 尾部 GIF：这篇正文没有配图，但首尾两张是可见内容，按「保留全部图片」应当留下"
        )
        assertTrue(article.images.none { it.url.contains("/universe/") })
        val paragraphs = article.sections.filterIsInstance<NoticeSection.Paragraph>()
        assertEquals(1, paragraphs.size)
        assertTrue(paragraphs.single().text.contains("友谊医院东"))
    }

    @Test
    fun `乌鲁木齐临时停运篇 — 无来源行时 source 为空而不是猜一个`() {
        val article = parse("urumqi-3f5f5c1f.html")
        assertEquals("8010路等8条线路临时停运", article.title)
        assertEquals("2026年12月14日", article.publishDate)
        assertEquals("", article.source, "该篇没有「来源：」行，留空即可，不要退回 author")
        assertEquals(8, article.relatedLines.size)
        assertEquals(1, article.sections.filterIsInstance<NoticeSection.Paragraph>().size)
    }

    @Test
    fun `乌鲁木齐优化篇 — 135 编辑器 section 小标题被识别且 PART 编号被合并`() {
        val headings = parse("urumqi-ec0ee83f.html").sections
            .filterIsInstance<NoticeSection.Heading>()
            .map { it.text }

        assertTrue(headings.contains("新增站点"), "实际标题：$headings")
        assertTrue(headings.contains("站点更名"), "实际标题：$headings")
        assertTrue(headings.contains("迁移站点"), "实际标题：$headings")
        assertTrue(
            headings.none { it.startsWith("PART") },
            "「PART 03」只是排版编号，必须与后一个标题合并而不是单独成块：$headings"
        )
    }

    @Test
    fun `乌鲁木齐优化篇 — 全文小标题不会漏，且没有日期 div 时 publishDate 为空`() {
        val article = parse("urumqi-ec0ee83f.html")
        assertEquals("2路、21路优化调整", article.title)
        assertEquals("", article.publishDate, "该篇没有 div.chelaile2022，日期应由调用方用列表接口的 time 补齐")
        assertTrue(article.sections.filterIsInstance<NoticeSection.Paragraph>().size > 10)
    }

    @Test
    fun `所有样本 — 不残留 NBSP 与空白区块`() {
        listOf(
            "xian-017f551f.html",
            "beijing-fbb4c571.html",
            "beijing-f94ac76e.html",
            "urumqi-3f5f5c1f.html",
            "urumqi-ec0ee83f.html"
        ).forEach { name ->
            val article = parse(name)
            val texts = article.allText()
            assertTrue(texts.isNotEmpty(), "$name 正文为空")
            assertTrue(
                texts.none { it.contains('\u00A0') },
                "$name 残留 U+00A0：Kotlin 的 isBlank() 不认 NBSP，会渲染成空白卡片"
            )
            assertTrue(texts.none { it.isBlank() }, "$name 含空白区块")
            assertFalse(article.title.isBlank(), "$name 标题为空")
        }
    }

    @Test
    fun `兜底 — 无正文或非法 HTML 返回 null 交给 WebView`() {
        assertEquals(null, NoticeArticleParser.parse("https://x", ""))
        assertEquals(null, NoticeArticleParser.parse("https://x", "<html><body><h1>只有标题</h1></body></html>"))
    }
}
