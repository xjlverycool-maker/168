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
 *
 * 三篇的共同点是：**没有 h2/h3**。按标签名找小标题会一条都找不到（正文不会丢，但层级全塌），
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
        document.select("p, img, section").forEach { element ->
            when (element.tagName()) {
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
                        SOURCE_LINE.containsMatchIn(text) ->
                            source = text.replace(SOURCE_LINE, "").cleanText()

                        CHANGE_LINE.containsMatchIn(text) -> blocks += parseStationChange(text)
                        CHINESE_HEADING.containsMatchIn(text) -> blocks += NoticeSection.Heading(text)
                        else -> blocks += NoticeSection.Paragraph(text)
                    }
                }
            }
        }

        val sections = mergePartHeadings(blocks)
        // 正文为空说明这页不是图文公告（或模板又变了），交给 WebView
        if (sections.none { it is NoticeSection.Paragraph || it is NoticeSection.Image }) return null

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
