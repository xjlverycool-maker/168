/*
 * 公告解析器的行为锁：样本全部是**真实线上页面**，不是手写 HTML。
 *
 * 七个样本对应六种体裁（sha256 见 resources/chelaile/SOURCES.md）：
 * - xian-017f551f      西安：h1 + 同级 div.chelaile2022 + 27 个 <p>，含「一、二、三」伪标题、3 张 /universe/ 线路图
 * - beijing-fbb4c571   北京：h1 + <p> 包住 div.chelaile2022 + 1 段正文 + 「来源：北京公交集团」
 * - urumqi-3f5f5c1f    乌鲁木齐：同上但没有来源行，正文只有一段「因下雪…15:00 暂时停运」
 * - urumqi-ec0ee83f    乌鲁木齐：135 编辑器多层 <section> 嵌套，没有日期 div
 * - shanghai-483d7e69  上海：正文中间一张 2 列 × 18 行 <table>（轨道交通站点 ↔ 对应墓园）
 * - huizhou-666b       惠州：两张无 <th> 的 <table>，单元格里塞几十个 <p> 站名 / 一段标题+一段说明
 *
 * 这些用例专门盯住那些「看起来能过、实际上会静默出错」的点：NBSP 空段落、
 * 元信息 div 被包在 <p> 里、正文图混在引流图中间、135 编辑器的 PART 编号、
 * <table> 整块丢失、<td> 多段落拼成一大段与 <td><p> 重复成段。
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
            is NoticeSection.DataTable -> (it.headers + it.rows.flatten()).joinToString(" | ")
            is NoticeSection.SourceSignOff -> it.text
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
    fun `上海冬至篇 — 表格解析为 1 个 DataTable，表头与 18 行完整`() {
        val article = parse("shanghai-483d7e69.html")
        assertEquals("多条线路冬至祭扫保障安排", article.title)
        assertEquals("车来了", article.author)
        assertEquals("2026年12月14日", article.publishDate)
        assertEquals("上海交通", article.source)
        assertEquals(8, article.relatedLines.size)

        // 2 张可见图（头部 banner + 尾部 GIF；隐藏统计像素不算）+ 9 段 + 1 表 + 1 落款 = 13 个区块，
        // 且落款必须按 DOM 顺序排在末段正文之后、尾部 GIF 之前（不能等 UI 固定挂到列表最底部）
        assertEquals(
            listOf(
                "image",
                "paragraph", "paragraph", "paragraph", "paragraph",
                "data_table",
                "paragraph", "paragraph", "paragraph", "paragraph", "paragraph",
                "source_signoff",
                "image"
            ),
            article.sections.map {
                when (it) {
                    is NoticeSection.Image -> "image"
                    is NoticeSection.Paragraph -> "paragraph"
                    is NoticeSection.DataTable -> "data_table"
                    is NoticeSection.Heading -> "heading"
                    is NoticeSection.StationChange -> "station_change"
                    is NoticeSection.SourceSignOff -> "source_signoff"
                }
            },
            "实际区块：${article.sections.map { it::class.simpleName }}"
        )
        assertEquals(2, article.images.size, "头部 banner 与尾部 GIF 都要保留")
        assertTrue(article.images.first().url.startsWith("https://cdn.smartimg.chelaile.net.cn/"))
        assertTrue(article.images.last().isAnimated, "尾部 GIF 应标记为动图")

        val signOff = article.sections.filterIsInstance<NoticeSection.SourceSignOff>().single()
        assertEquals("来源：上海交通", signOff.text)
        assertEquals("上海交通", article.source, "article.source 仍保留去掉前缀的机构名，供分享/旧调用使用")
        assertEquals(article.sections.lastIndex - 1, article.sections.indexOf(signOff), "落款在尾部 GIF 之前")

        val tables = article.sections.filterIsInstance<NoticeSection.DataTable>()
        assertEquals(1, tables.size, "正文那张「轨道交通站点 ↔ 对应墓园」表格必须成为一个 DataTable")
        val table = tables.single()
        assertEquals(listOf("轨道交通站点", "对应墓园"), table.headers)
        assertEquals(18, table.rows.size)
        assertEquals(listOf("2号线华夏东路站", "永安公墓、乐乡公墓"), table.rows.first())
        assertEquals(listOf("18号线航头站", "华南公墓"), table.rows.last())
        assertTrue(table.rows.all { it.size == 2 }, "每行都应是 2 列")
    }

    @Test
    fun `上海冬至篇 — 表格单元格不重复成段落，且保持在正文原位置`() {
        val article = parse("shanghai-483d7e69.html")
        val table = article.sections.filterIsInstance<NoticeSection.DataTable>().single()
        val paragraphs = article.sections.filterIsInstance<NoticeSection.Paragraph>().map { it.text }

        // 表格前后各 4 / 5 段（首尾 banner、隐藏统计图、空 <p><br/></p> 都不算段落）
        assertEquals(9, paragraphs.size, "实际段落：$paragraphs")

        // 表格在「…短驳对照信息如下：」之后、「备注：…」之前，顺序不能乱
        val tableIndex = article.sections.indexOfFirst { it is NoticeSection.DataTable }
        val before = article.sections[tableIndex - 1] as NoticeSection.Paragraph
        val after = article.sections[tableIndex + 1] as NoticeSection.Paragraph
        assertTrue(before.text.endsWith("对照信息如下："), "表格前一段应为引导句，实际：${before.text}")
        assertTrue(after.text.startsWith("备注："), "表格后一段应为备注，实际：${after.text}")

        // 单元格文本不得再作为普通段落出现（防 <td><p> 重复解析）。
        // 注意不能拿表头「轨道交通站点」做 includes 判定：引导句「轨道交通站点与墓园短驳对照信息如下：」
        // 本来就包含这四个字，只能比整段相等；数据行单元格则必须完全不出现在任何段落里。
        assertTrue(
            paragraphs.none { it == "轨道交通站点" || it == "对应墓园" },
            "表头被当成独立段落了：$paragraphs"
        )
        val dataCells = table.rows.flatten().filter { it.length > 4 }
        assertTrue(
            dataCells.none { cell -> paragraphs.any { it.contains(cell) } },
            "表格单元格被重复解析成段落：${paragraphs.filter { p -> dataCells.any { p.contains(it) } }}"
        )
    }

    @Test
    fun `表格 — 无 th 时首行提升为表头，缺列右补空串`() {
        val html = """
            <html><body><h1>表格测试</h1>
            <p>正文段落。</p>
            <table>
              <tr><td>站点</td><td>墓园</td><td>备注</td></tr>
              <tr><td>1号线A站</td><td>甲墓园</td></tr>
            </table>
            </body></html>
        """.trimIndent()
        val article = assertNotNull(
            NoticeArticleParser.parse("https://www.chelaile.net.cn/nt4web/202612/table.html", html)
        )
        val table = article.sections.filterIsInstance<NoticeSection.DataTable>().single()
        assertEquals(listOf("站点", "墓园", "备注"), table.headers)
        assertEquals(listOf(listOf("1号线A站", "甲墓园", "")), table.rows, "缺列的行要右补空串对齐")
    }

    @Test
    fun `表格 — td 内嵌 p 不重复成段落，colspan 用空串占位`() {
        val html = """
            <html><body><h1>嵌套表格测试</h1>
            <p>表格前的说明。</p>
            <table>
              <tr><th colspan="2">线路与站点</th></tr>
              <tr><td colspan="2"><p>2号线全线</p></td></tr>
              <tr><td><p>2号线A站</p></td><td><p>甲墓园</p></td></tr>
            </table>
            </body></html>
        """.trimIndent()
        val article = assertNotNull(
            NoticeArticleParser.parse("https://www.chelaile.net.cn/nt4web/202612/table2.html", html)
        )
        assertEquals(
            listOf("表格前的说明。"),
            article.sections.filterIsInstance<NoticeSection.Paragraph>().map { it.text },
            "td 里的 <p> 不能变成普通段落"
        )
        val table = article.sections.filterIsInstance<NoticeSection.DataTable>().single()
        assertEquals(listOf("线路与站点", ""), table.headers, "表头 colspan=2 → 第二列补空串")
        assertEquals(
            listOf(listOf("2号线全线", ""), listOf("2号线A站", "甲墓园")),
            table.rows
        )
    }

    @Test
    fun `表格 — 仅表格也算有正文，隐藏表格与空表格不生成卡片`() {
        val url = "https://www.chelaile.net.cn/nt4web/202612/table3.html"

        val tableOnly = """
            <html><body><h1>仅表格</h1>
            <table><tr><th>站</th><th>园</th></tr><tr><td>A站</td><td>甲园</td></tr></table>
            </body></html>
        """.trimIndent()
        val article = assertNotNull(NoticeArticleParser.parse(url, tableOnly))
        assertTrue(article.hasBody, "只有表格的公告也要走原生渲染，不能降级 WebView")
        assertEquals(1, article.sections.filterIsInstance<NoticeSection.DataTable>().size)

        val hidden = """
            <html><body><h1>隐藏表格</h1>
            <p>正文段落。</p>
            <table style="display:none"><tr><th>隐藏</th></tr><tr><td>不该出现</td></tr></table>
            </body></html>
        """.trimIndent()
        val hiddenArticle = assertNotNull(NoticeArticleParser.parse(url, hidden))
        assertTrue(hiddenArticle.sections.filterIsInstance<NoticeSection.DataTable>().isEmpty())

        val empty = """
            <html><body><h1>空表格</h1>
            <p>正文段落。</p>
            <table><tr><td>&nbsp;</td><td> </td></tr></table>
            </body></html>
        """.trimIndent()
        val emptyArticle = assertNotNull(NoticeArticleParser.parse(url, empty))
        assertTrue(emptyArticle.sections.filterIsInstance<NoticeSection.DataTable>().isEmpty())
    }

    @Test
    fun `惠州666B篇 — 两张多段单元格表格拆成逐行对照，站名不再拼成一大段`() {
        val article = parse("huizhou-666b.html")
        assertEquals("12月05日，惠阳666B路（惠阳高铁站 ⇋ 梅龙湖产业园）开通试运行", article.title)
        assertEquals("车来了", article.author)
        assertEquals("2026年12月3日", article.publishDate)
        assertEquals("惠阳公共交通", article.source)
        assertEquals(listOf("惠阳666B路（惠阳高铁站 ⇋ 梅龙湖产业园）"), article.relatedLines)

        // 4 张可见图：头部 banner + 2 张线路走向图（原 HTML 写死 http，需升级 https）+ 尾部 GIF
        val images = article.sections.filterIsInstance<NoticeSection.Image>()
        assertEquals(4, images.size, "实际图片：${images.map { it.url }}")
        assertTrue(images.all { it.url.startsWith("https://") }, "明文图必须升级为 https")
        assertEquals(2, images.count { it.url.contains("/universe/20261203/") })
        assertTrue(images.last().isAnimated)

        val tables = article.sections.filterIsInstance<NoticeSection.DataTable>()
        assertEquals(2, tables.size, "沿线站点对照表 + 上下车刷卡提示表")

        // 第一张：两列各 50+ 个 <p>，拆成 51 行（左 51 站、右 50 站，最后一行右列补空串）
        val stops = tables[0]
        assertEquals(listOf("上行：开往梅龙湖产业园", "下行：开往惠阳高铁站"), stops.headers)
        assertEquals(51, stops.rows.size, "51 个站名必须各自成行，而不是拼成一个单元格")
        assertEquals(listOf("1. 高铁惠阳站", "1. 梅龙湖产业园"), stops.rows.first())
        assertEquals(listOf("50. 东风市场", "50. 高铁惠阳站"), stops.rows[49])
        assertEquals(listOf("51. 梅龙湖产业园", ""), stops.rows.last(), "下行少一站，最后一列右补空串")
        assertTrue(stops.rows.all { it.size == 2 }, "每行都应是 2 列")
        assertTrue(
            stops.rows.none { cell -> cell.contains("51. 梅龙湖产业园 2.") },
            "单元格内多个 <p> 不能被空格拼在一起"
        )

        // 第二张：整表一行、每格两段 → 首行提升为表头，第二行是说明
        val swipe = tables[1]
        assertEquals(listOf("上车刷卡（码）", "下车刷卡（码）"), swipe.headers)
        assertEquals(
            listOf(listOf("仅标记站点，不扣费", "依据乘坐区间自动计费扣款")),
            swipe.rows
        )

        // 表格区块位置与落款顺序：落款在尾部 GIF 之前
        val signOff = article.sections.filterIsInstance<NoticeSection.SourceSignOff>().single()
        assertEquals("来源：惠阳公共交通", signOff.text)
        assertEquals(article.sections.lastIndex - 1, article.sections.indexOf(signOff))

        // 表格单元格文本不得被当成普通段落再收一遍
        val paragraphs = article.sections.filterIsInstance<NoticeSection.Paragraph>()
        assertEquals(30, paragraphs.size, "实际段落：${paragraphs.map { it.text }}")
        assertTrue(
            paragraphs.none { it.text.contains("高铁惠阳站") || it.text.contains("上车刷卡（码）") },
            "单元格内容被重复解析成段落"
        )
    }

    @Test
    fun `表格 — 单元格多段按行拆开并对齐，单行两段自然拆成表头与说明`() {
        val html = """
            <html><body><h1>多段单元格</h1>
            <p>正文。</p>
            <table>
              <tr><td><section>上行</section></td><td><section>下行</section></td></tr>
              <tr>
                <td><p>1. A站</p><p>2. B站</p><p>3. C站</p></td>
                <td><p>1. X站</p><p>2. Y站</p></td>
              </tr>
            </table>
            <table>
              <tr>
                <td><section><p>上车刷卡</p><p>仅标记站点</p></section></td>
                <td><section><p>下车刷卡</p><p>按区间扣费</p></section></td>
              </tr>
            </table>
            </body></html>
        """.trimIndent()
        val article = assertNotNull(
            NoticeArticleParser.parse("https://www.chelaile.net.cn/nt4web/202612/table4.html", html)
        )
        val tables = article.sections.filterIsInstance<NoticeSection.DataTable>()
        assertEquals(2, tables.size)
        assertEquals(listOf("上行", "下行"), tables[0].headers)
        assertEquals(
            listOf(
                listOf("1. A站", "1. X站"),
                listOf("2. B站", "2. Y站"),
                listOf("3. C站", "")
            ),
            tables[0].rows,
            "两列按行号对齐，短的一列后面补空串"
        )
        assertEquals(listOf("上车刷卡", "下车刷卡"), tables[1].headers)
        assertEquals(listOf(listOf("仅标记站点", "按区间扣费")), tables[1].rows)
    }

    @Test
    fun `所有样本 — 不残留 NBSP 与空白区块`() {
        listOf(
            "xian-017f551f.html",
            "beijing-fbb4c571.html",
            "beijing-f94ac76e.html",
            "urumqi-3f5f5c1f.html",
            "urumqi-ec0ee83f.html",
            "shanghai-483d7e69.html",
            "huizhou-666b.html"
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
