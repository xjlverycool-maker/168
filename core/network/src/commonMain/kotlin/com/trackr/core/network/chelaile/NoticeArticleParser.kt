/*
 * 车来了公告页 HTML → 结构化区块。
 *
 * 为什么要单独一个解析器，而不是直接用 WebView：
 * 公告详情是运营用后台富文本编辑器排的 WAP 页，首尾各挂一张引流图、正文里混着
 * 「一、调整23路」这种伪标题和「新增站点4个：…」这种列表句。直接塞 WebView 会带来
 * 白屏闪烁、字体不跟随系统、深色模式不可控、无法离线等问题。
 *
 * 实测三种体裁（样本见 androidHostTest/resources/chelaile）：
 * 1. 西安 017f551f：h1 + div.chelaile2022 + 26 个 <p>，小标题写成「一、调整23路」，
 *    正文 3 张线路图（`image.chelaile.net.cn/universe/`）+ 头图 banner + 尾部 GIF
 * 2. 北京 3f5f5c1f（临时停运）：h1 + <p><div.chelaile2022>…</div></p> + 1 个正文 <p>，无小标题无图
 * 3. 北京 ec0ee83f（站点优化）：h1 + 135 编辑器多层 <section> 嵌套，小标题是叶子 <section>（PART 02 / 新增站点 / 站点更名 / 迁移站点），无日期 div
 * 4. 上海 483d7e69（冬至祭扫）：前 4 段 + 一张 2 列 × 18 行的 `<table>`（轨道交通站点 ↔ 对应墓园）+ 后 5 段 + 右对齐
 *    落款「来源：上海交通」+ 尾部 GIF；表格由 [parseTable] 抽成 `NoticeSection.DataTable`，落款抽成
 *    `NoticeSection.SourceSignOff`，表格内后代不再作为普通段落重复收集，落款也保持在尾部 GIF 之前
 * 5. 惠州 666B（惠阳 666B 路开通试运行）：`<section>` 包 h1 + 两张没有 `<th>` 的 `<table>`——
 *    第一张两列单元格里各塞了几十个 `<p>` 站名（上行 51 站 ↔ 下行 50 站），第二张整表只有
 *    一行、每个格子两段（「上车刷卡（码）」+ 说明）。[parseTable] 会把单元格里的块级段落
 *    拆成多行再按列对齐，避免 `td.text()` 把整列站名拼成一大段。
 *
 * 前三篇的共同点是：**没有 h2/h3**。按标签名找小标题会一条都找不到（正文不会丢，但层级全塌），
 * 所以这里按「文本形态」识别，而不是按标签。
 *
 * 图片策略（2026-12-14 修正）：**不做域名白名单**。
 * 旧实现只留 `/universe/` 且排除 `.gif`，当时的理由是「一屏最多一张图」——这个前提是错的：
 * 西安 23 路那篇有 5 张可见图，单张线路图 514 KB、尾部 GIF 1.38 MB。
 * 现在按结构判断：跳过 `display:none` 的隐藏统计像素与隐藏 logo 表，其余全部保留、保序、
 * 去重，并把 `http://`、`//` 统一升级为 `https://`（Android 9+ 默认禁明文、iOS ATS 也拦）。
 */
package com.trackr.core.network.chelaile

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Element
import com.trackr.core.model.NoticeArticle
import com.trackr.core.model.NoticeChangeType
import com.trackr.core.model.NoticeSection

object NoticeArticleParser {

    /** 「一、调整23路」「二、调整50路」——中文序号 + 顿号/点 */
    private val CHINESE_HEADING = Regex("""^[一二三四五六七八九十百]+[、.．]""")

    /** 135 编辑器的排版编号，单独出现没有语义（后面通常紧跟真正的小标题） */
    private val PART_HEADING = Regex("""^PART\s*\d+$""", RegexOption.IGNORE_CASE)

    /** 「来源：西安市公共交通集团有限公司」 */
    private val SOURCE_LINE = Regex("""^来源\s*[：:]""")

    /**
     * 「新增站点4个：…」「取消1处站点：…」「调整站点1个：…」「站点更名」「迁移站点」
     * 动词后到冒号之间限制 8 个字符，避免把正文里带冒号的叙述句误判成变更块。
     */
    private val CHANGE_LINE = Regex("""^(新增|取消|调整|更名|迁移)[^：:]{0,8}[：:]""")

    private val WHITESPACE_RUN = Regex("""\s+""")
    private val TRAILING_PUNCTUATION = charArrayOf('。', '；', ';', '，', ',')

    /** 查找隐藏祖先的最大深度：够覆盖 `div > table > tbody > tr > td > img`，又不会在畸形 DOM 上跑飞 */
    private const val MAX_ANCESTOR_DEPTH = 12

    /** colspan 上限：畸形属性（`colspan="999"`）不应把一行撑成几千列 */
    private const val MAX_TABLE_COLSPAN = 8

    /**
     * 表格单元格里会承载「多行内容」的块级标签：`<p>`/`<li>` 各算一行，
     * `<section>`/`<div>`/`<ul>`/`<ol>` 是富文本编辑器套在外面的容器，继续向下拆。
     */
    private val TABLE_CELL_BLOCK_TAGS = setOf("p", "li", "section", "div", "ul", "ol")

    /**
     * 解析一页公告。
     *
     * @return 标题与正文都取到时返回模型；HTML 为空、解析器崩掉、或正文为空（只有图片墙/脚本）时返回 null，
     *   调用方据此降级到 PlatformWebView，不要用「空卡片」冒充成功。
     */
    fun parse(url: String, html: String): NoticeArticle? {
        if (html.isBlank()) return null
        val document = runCatching { Ksoup.parse(html) }.getOrNull() ?: return null

        // 标题：正文里的 h1 比 <title> 更完整（<title> 有时被截断），取不到再退 <title>
        val title = document.select("h1").firstOrNull()?.text()?.cleanText()?.takeIf { it.isNotEmpty() }
            ?: document.select("title").firstOrNull()?.text()?.cleanText()?.takeIf { it.isNotEmpty() }
            ?: return null

        // 元信息：「车来了 2026年12月1日」。该 div 可能和 h1 同级，也可能被包在 <p> 里，也可能整个缺失
        val meta = document.select("div.chelaile2022").firstOrNull()?.text()?.cleanText().orEmpty()
        val (author, publishDate) = splitAuthorAndDate(meta)

        val relatedLines = document.select("input#hidzy").firstOrNull()
            ?.attr("value").orEmpty()
            .split('、', '，', ',')
            .map { it.cleanText() }
            .filter { it.isNotEmpty() }

        // 官方 cllforshare.js 用它当分享封面；西安那篇是空串，表示运营没配
        val shareImageUrl = document.select("input#icon4share").firstOrNull()
            ?.attr("value").orEmpty()
            .toAbsoluteHttps()
            .orEmpty()

        var source = ""
        val blocks = mutableListOf<NoticeSection>()
        // 同一张图可能在正文与「相关阅读」里各出现一次，按 URL 去重但保持首次出现的位置
        val seenImages = mutableSetOf<String>()

        // 一次按文档顺序遍历：select 保证文档序，<p><img/></p> 会先给出空 p（被丢弃）再给出 img，
        // 因此图片不会被重复收集，且图片与前后文字的相对位置保持原样。
        //
        // 表格（2026-12-15 修正）：上海《多条线路冬至祭扫保障安排》在正文里插了一张
        // 「轨道交通站点 ↔ 对应墓园」18 行对照表，旧实现只 select("p, img, section")，
        // 整张表被静默跳过。现在把 table 也纳入选择，并在表格分支统一解析后，
        // 跳过所有「祖先里有 table」的 p/img/section——否则 `<td><p>…</p></td>` 会把
        // 单元格文本再当成普通段落收一遍（重复卡片）。
        document.select("p, img, section, table").forEach { element ->
            val tag = element.tagName()
            if (tag != "table" && element.parents().any { it.tagName() == "table" }) return@forEach
            when (tag) {
                "table" -> {
                    // 隐藏品牌表 / 统计表：与隐藏图片同一判定，不进正文
                    if (element.isHidden()) return@forEach
                    parseTable(element)?.let { blocks += it }
                }

                "img" -> noticeImage(element)?.let { image ->
                    if (seenImages.add(image.url)) blocks += image
                }

                "section" -> {
                    // 135 编辑器把正文裹在多层 section 里，父级 text() 会重复整段正文，
                    // 只有「没有元素子节点」的叶子才是真正的小标题（PART 02 / 新增站点 / 站点更名）
                    if (element.children().isNotEmpty()) return@forEach
                    val text = element.text().cleanText()
                    if (text.isNotEmpty()) blocks += NoticeSection.Heading(text)
                }

                "p" -> {
                    // 元信息已经由 div.chelaile2022 取走，别再生成一条「车来了 2026年12月14日」的段落
                    if (element.select("div.chelaile2022").isNotEmpty()) return@forEach
                    val text = element.text().cleanText()
                    if (text.isEmpty()) return@forEach
                    when {
                        // 落款按 DOM 顺序留在 sections 里：上海篇「来源：上海交通」后面紧跟尾部 GIF，
                        // 只写 article.source 会让 UI 把来源排到 GIF 之后，和原网页顺序不一致
                        SOURCE_LINE.containsMatchIn(text) -> {
                            source = text.replace(SOURCE_LINE, "").cleanText()
                            blocks += NoticeSection.SourceSignOff(text)
                        }

                        CHANGE_LINE.containsMatchIn(text) -> blocks += parseStationChange(text)
                        CHINESE_HEADING.containsMatchIn(text) -> blocks += NoticeSection.Heading(text)
                        else -> blocks += NoticeSection.Paragraph(text)
                    }
                }
            }
        }

        val sections = mergePartHeadings(blocks)
        // 正文为空说明这页不是图文公告（或模板又变了），交给 WebView；只有表格的页面也算有正文
        if (sections.none {
                it is NoticeSection.Paragraph || it is NoticeSection.Image || it is NoticeSection.DataTable
            }
        ) return null

        return NoticeArticle(
            url = url,
            title = title,
            author = author,
            publishDate = publishDate,
            source = source,
            relatedLines = relatedLines,
            shareImageUrl = shareImageUrl,
            sections = sections
        )
    }

    /**
     * 把一张 `<table>` 解析成 [NoticeSection.DataTable]。
     *
     * 兼容五种写法：
     * - 标准写法：首行 `<th>` 表头 + 若干 `<td>` 数据行（上海冬至篇：2 列 × 18 行）；
     * - 无 `<th>`：把首行数据提升为表头，避免 UI 把第一行线路当成普通数据；
     * - 单元格里嵌多段 `<p>` / `<section>`：按段落拆成多行、各列按行号对齐（惠州 666B 篇：
     *   上行 51 站、下行 50 站各放在一个 `<td>` 里，拆成 51 行后短的一列右补 `""`；
     *   刷卡提示表整表只有一行、每格两段，拆开后自然成为「表头行 + 说明行」）；
     * - `colspan`：文本放首列，其余列补 `""` 占位，保证后面的列不对位。
     *
     * 行宽不齐（某行少写一个 `td`）时统一右补空串到最大列数；整张表没有任何非空文本、
     * 或只有隐藏行时返回 null，不生成空卡片。
     */
    private fun parseTable(table: Element): NoticeSection.DataTable? {
        var headerCells: List<String>? = null
        val bodyRows = mutableListOf<List<String>>()
        var columns = 0

        table.select("tr").forEach { row ->
            // 嵌套表格：只取属于当前这张表的直接行，内层表格的行由外层单元格文本一并覆盖
            val owner = row.parents().firstOrNull { it.tagName() == "table" }
            if (owner != null && owner !== table) return@forEach
            if (row.isHidden()) return@forEach

            val cells = row.children().filter { it.tagName() == "th" || it.tagName() == "td" }
            if (cells.isEmpty()) return@forEach

            // 每个逻辑列 → 该单元格拆出的多行文本；colspan 在右侧补单行空串占位
            val columnLines = cells.flatMap { cell ->
                val lines = cell.cellLines()
                val span = cell.attr("colspan").toIntOrNull()?.coerceIn(1, MAX_TABLE_COLSPAN) ?: 1
                if (span == 1) listOf(lines) else listOf(lines) + List(span - 1) { listOf("") }
            }
            if (columnLines.all { lines -> lines.all { it.isEmpty() } }) return@forEach

            columns = maxOf(columns, columnLines.size)
            val hasHeaderCell = cells.any { it.tagName() == "th" }
            when {
                // 第一条表头行作 headers；单元格里若有多段，用空格拼成单个表头（headers 只有一行）
                hasHeaderCell && headerCells == null -> {
                    headerCells = columnLines.map { lines ->
                        lines.filter { it.isNotEmpty() }.joinToString(" ")
                    }
                }
                // 其余行按各列最长的段数拆成多行：短列后面补空串，和网页上「两列参差不齐」一致；
                // 后续的分组表头 th 行也走这里，文本不丢
                else -> {
                    val lineCount = columnLines.maxOfOrNull { it.size } ?: 1
                    repeat(lineCount) { lineIndex ->
                        val texts = columnLines.map { lines -> lines.getOrElse(lineIndex) { "" } }
                        if (texts.any { it.isNotEmpty() }) bodyRows += texts
                    }
                }
            }
        }

        // 整表没有 <th>：首行提升为表头
        if (headerCells == null && bodyRows.isNotEmpty()) {
            headerCells = bodyRows.removeAt(0)
        }
        val headers = headerCells.orEmpty()
        if (headers.isEmpty() && bodyRows.isEmpty()) return null

        return NoticeSection.DataTable(
            headers = headers.padTo(columns),
            rows = bodyRows.map { it.padTo(columns) }
        )
    }

    /**
     * 把单元格拆成多行文本。
     *
     * 老模板一个 `<td>` 只有一段文本（或单个 `<p>`），整格就是一行；但富文本编辑器允许在
     * 单元格里连续放几十个 `<p>`（惠州 666B 篇的上行/下行站名清单），也可能套一层
     * `<section>` 再放标题 + 说明两段。直接 `td.text()` 会把它们用空格拼成一整段，
     * 这里只沿块级容器下钻：`<p>` / `<li>` 各算一行，`<section>` / `<div>` / `<ul>` / `<ol>`
     * 递归展开，纯行内内容或空单元格回退为单行（至少返回一个元素，便于调用方按行号对齐）。
     */
    private fun Element.cellLines(): List<String> {
        if (children().none { it.tagName() in TABLE_CELL_BLOCK_TAGS }) {
            return listOf(text().cleanText())
        }
        val lines = mutableListOf<String>()

        fun visit(container: Element) {
            val own = container.ownText().cleanText()
            if (own.isNotEmpty()) lines += own
            container.children().forEach { child ->
                when {
                    child.tagName() == "p" || child.tagName() == "li" -> {
                        val line = child.text().cleanText()
                        if (line.isNotEmpty()) lines += line
                    }
                    child.tagName() in TABLE_CELL_BLOCK_TAGS -> visit(child)
                    else -> {
                        // 其它子元素（span / a / img / 嵌套表…）并入文本，不单独拆行
                        val inline = child.text().cleanText()
                        if (inline.isNotEmpty()) lines += inline
                    }
                }
            }
        }
        visit(this)
        return lines.ifEmpty { listOf("") }
    }

    /** 右补空串到 [columns] 列（`colspan` 占位与行宽不齐都靠它对齐） */
    private fun List<String>.padTo(columns: Int): List<String> =
        if (size >= columns) this else this + List(columns - size) { "" }

    /**
     * 「车来了 2026年12月1日」→ ("车来了", "2026年12月1日")。
     *
     * 只按最后一个空白切分不够稳：机构名可能是「西安公交集团 运营部」。这里以
     * 「带年份 / 今天 / 昨天」作为日期特征，从尾部认出日期，前面整体当作者。
     */
    private fun splitAuthorAndDate(meta: String): Pair<String, String> {
        if (meta.isBlank()) return "" to ""
        val parts = meta.split(' ').filter { it.isNotBlank() }
        if (parts.size <= 1) return meta to ""
        val last = parts.last()
        val looksLikeDate = last.contains('年') || last.contains('月') ||
            last == "今天" || last == "昨天" || last == "前天"
        return if (looksLikeDate) {
            parts.dropLast(1).joinToString(" ") to last
        } else {
            meta to ""
        }
    }

    /**
     * 正文图判定。
     *
     * 只按结构过滤，不按域名：
     * - `display:none`（含祖先）→ 隐藏统计像素 `3IRCbjgq.png`、隐藏品牌表里的 logo `de0036…`
     * - `data:` / 空 src / 相对路径 → 不是可请求的远程图
     * - 协议统一升到 https
     *
     * 其余一律保留：头部 banner（`cdn.smartimg.chelaile.net.cn/…imageslim`）、
     * 正文线路图（`image.chelaile.net.cn/universe/…`）、尾部引流 GIF（`image3.chelaile.net.cn/….gif`）。
     * 运营换图床不会让整篇公告变成无图。
     */
    private fun noticeImage(image: Element): NoticeSection.Image? {
        if (image.isHidden()) return null
        val raw = image.attr("src").ifBlank { image.attr("_src") }.ifBlank { image.attr("data-src") }
        val url = raw.toAbsoluteHttps() ?: return null
        return NoticeSection.Image(
            url = url,
            isAnimated = url.isGif(),
            caption = image.standaloneCaption()
        )
    }

    /**
     * 图片说明文字：只有「这个段落里就这一张图、且段落里有文字」时才取。
     *
     * 多图段落取 parent.text() 会把同一段说明复制到每张图上，宁可空着。
     */
    private fun Element.standaloneCaption(): String {
        val parent = parent() ?: return ""
        if (parent.tagName() != "p" && parent.tagName() != "section") return ""
        if (parent.select("img").size != 1) return ""
        val text = parent.text().cleanText()
        return if (text.length in 1..120) text else ""
    }

    /** 自身或祖先写了 `display:none` / `hidden` 即为隐藏（隐藏像素、隐藏品牌表都在其中） */
    private fun Element.isHidden(): Boolean {
        var node: Element? = this
        var depth = 0
        while (node != null && depth < MAX_ANCESTOR_DEPTH) {
            if (node.hasAttr("hidden")) return true
            val style = node.attr("style").replace(" ", "").lowercase()
            if (style.contains("display:none")) return true
            node = node.parent()
            depth++
        }
        return false
    }

    /**
     * 统一成绝对 https 地址。
     *
     * 公告里的配图写死成 `http://`，而 Android 9+ 默认禁明文、iOS ATS 也默认拦。
     * 同一个 CDN 的 https 实测 200 且字节数一致，所以升级协议而不是去改网络安全配置。
     */
    private fun String.toAbsoluteHttps(): String? {
        val trimmed = trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("data:", ignoreCase = true)) return null
        if (trimmed.startsWith("javascript:", ignoreCase = true)) return null
        return when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("http://", ignoreCase = true) -> "https://" + trimmed.substring(7)
            // 相对路径需要页面 base，当前三套模板里没有出现；宁可不显示也不猜一个错地址
            else -> null
        }
    }

    private fun String.isGif(): Boolean =
        substringBefore('?').substringBefore('#').endsWith(".gif", ignoreCase = true)

    /** 「新增站点4个：A、B、C。」→ 变更块；label 保留原文（UI 直接显示，运营改写法也不会失真） */
    private fun parseStationChange(text: String): NoticeSection.StationChange {
        val colonIndex = text.indexOfFirst { it == '：' || it == ':' }
        val label = if (colonIndex > 0) text.substring(0, colonIndex).cleanText() else text
        val body = if (colonIndex > 0) text.substring(colonIndex + 1) else ""

        val type = when {
            text.startsWith("新增") -> NoticeChangeType.ADDED
            text.startsWith("取消") -> NoticeChangeType.REMOVED
            text.startsWith("更名") -> NoticeChangeType.RENAMED
            text.startsWith("迁移") -> NoticeChangeType.MOVED
            else -> NoticeChangeType.MODIFIED
        }

        val stations = body.split('、', '，')
            .map { it.trim().trimEnd(*TRAILING_PUNCTUATION).cleanText() }
            .filter { it.isNotEmpty() }

        return NoticeSection.StationChange(type = type, label = label, stations = stations)
    }

    /**
     * 合并 135 编辑器的排版编号：「PART 03」单独成块没有意义，紧跟其后的小标题才是语义所在。
     * 只在前者是 PART 编号、后者也是 Heading 时合并，其余情况原样保留，避免吞掉真实内容。
     */
    private fun mergePartHeadings(blocks: List<NoticeSection>): List<NoticeSection> {
        val merged = mutableListOf<NoticeSection>()
        var index = 0
        while (index < blocks.size) {
            val current = blocks[index]
            val next = blocks.getOrNull(index + 1)
            if (current is NoticeSection.Heading && next is NoticeSection.Heading &&
                PART_HEADING.matches(current.text)
            ) {
                merged += next
                index += 2
                continue
            }
            merged += current
            index++
        }
        return merged
    }

    /**
     * 归一化文本。
     *
     * `&nbsp;` 必须显式换成普通空格：它解析出来是 U+00A0，而 Kotlin 的 `isBlank()` 基于
     * `Char.isWhitespace()`，U+00A0 属于 Zs 但**不算** whitespace——实测 `<p>&nbsp;</p>`
     * 会骗过 isBlank 检查，在列表里渲染成一张空白卡片。零宽空格同理。
     */
    private fun String.cleanText(): String =
        replace('\u00A0', ' ')
            .replace("\u200B", "")
            .replace(WHITESPACE_RUN, " ")
            .trim()
}
