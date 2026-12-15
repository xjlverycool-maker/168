/*
 * 车来了「公告页」的结构化模型。
 *
 * 背景：公告详情实际是 `www.chelaile.net.cn/nt4web/<yyyymm>/<hash>.html` 的 WAP 页面，
 * 由运营在后台用富文本编辑器（西安那批是纯 <p>，乌鲁木齐那批是 135 编辑器的 <section> 嵌套）
 * 排版，没有 schema、没有 h2/h3、元信息 div 有时在 <p> 里有时根本不存在。
 * 因此这里只建模「稳定可抽取」的语义，解析不出正文时由解析器返回 null，页面降级为 WebView。
 *
 * 全部 @Serializable：公告缓存要把 sections 整段序列化进 SQLite 的单个 TEXT 列，
 * 避免为多态区块建关联表。
 */
package com.trackr.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 一篇解析后的公交公告。
 *
 * @param url 原始公告地址（同时作为缓存主键）
 * @param title 标题：优先取页面 `<h1>`（正文里的标题比 `<title>` 更完整），取不到退 `<title>`
 * @param author 发布者，来自 `div.chelaile2022` 的前半段（通常是「车来了」）；该 div 缺失时为空
 * @param publishDate 发布日期文本，来自 `div.chelaile2022` 的后半段（如「2026年12月1日」）；缺失时为空
 * @param source 正文结尾「来源：…」里的发布机构（如「西安市公共交通集团有限公司」）。
 *   与 [author] 不同：author 是车来了这个转发平台，source 才是真正发文的公交集团，
 *   两者实测同时存在，且 source 缺失的公告（临时停运）确实没有这一行。
 * @param relatedLines 涉及线路，来自隐藏域 `input#hidzy` 的 `value`（顿号分隔），与列表页 summary 同源
 * @param shareImageUrl 分享缩略图，来自隐藏域 `input#icon4share` 的 `value`。
 *   官方 `cllforshare.js` 把它当作分享封面，为空时网页端回退到一张写死的 logo；
 *   这里为空就留空，由 [coverImageUrl] 按正文首图回退——比 logo 更有信息量。
 * @param sections 正文区块，按文档顺序（图片也在其中，与文字保持原始相对位置）
 */
@Serializable
data class NoticeArticle(
    val url: String,
    val title: String,
    val author: String = "",
    val publishDate: String = "",
    val source: String = "",
    val relatedLines: List<String> = emptyList(),
    val shareImageUrl: String = "",
    val sections: List<NoticeSection> = emptyList()
) {
    /** 有正文才值得渲染成原生卡片；否则调用方应走 WebView 兜底 */
    val hasBody: Boolean
        get() = sections.any {
            it is NoticeSection.Paragraph || it is NoticeSection.Image || it is NoticeSection.DataTable
        }

    /** 正文里的全部图片，保持文档顺序 */
    val images: List<NoticeSection.Image> get() = sections.filterIsInstance<NoticeSection.Image>()

    /**
     * 分享封面：优先 `#icon4share`，其次第一张静态图，最后退第一张（可能是 GIF）。
     *
     * GIF 只作兜底：微信/QQ 的分享卡片对 GIF 封面支持不一致，静态首图命中率更高。
     */
    val coverImageUrl: String
        get() = shareImageUrl.ifBlank {
            images.firstOrNull { !it.isAnimated }?.url ?: images.firstOrNull()?.url.orEmpty()
        }

    /**
     * 分享描述。
     *
     * 与官方 `cllforshare.js` 对齐：它把 `#hidzy`（涉及线路）当 `desc`，而不是正文摘要。
     * 微信分享卡片上「23路、50路、157路」比一段截断的正文更利于判断要不要点开。
     */
    val shareDescription: String
        get() = relatedLines.joinToString("、").ifBlank {
            sections.filterIsInstance<NoticeSection.Paragraph>().firstOrNull()?.text?.take(60).orEmpty()
        }
}

/**
 * 正文区块。
 *
 * 用 `@SerialName` 固定多态判别值：缓存里存过一次之后，类名重构不能让旧缓存反序列化失败。
 */
@Serializable
sealed interface NoticeSection {

    /**
     * 小标题。实测有两种来源，语义相同：
     * - 西安体裁：`<p>一、调整23路</p>`、`<p>二、调整50路</p>`
     * - 乌鲁木齐体裁：`<section>PART 02</section>` 后紧跟 `<section>新增站点</section>`
     */
    @Serializable
    @SerialName("heading")
    data class Heading(val text: String) : NoticeSection

    /** 普通正文段落（含走向描述、站点清单、首末班与票制说明） */
    @Serializable
    @SerialName("paragraph")
    data class Paragraph(val text: String) : NoticeSection

    /**
     * 正文配图。
     *
     * 不做域名白名单过滤：车来了的图床已经在 `chelaile.net.cn` 与 `smartimg.chelaile.net.cn`
     * 之间漂移过，正文里还出现 `image.chelaile.net.cn/universe/`、`image3.chelaile.net.cn`、
     * `cdn.smartimg.chelaile.net.cn` 三种来源。按域名筛会漏图（实测西安 23 路那篇
     * 有 5 张可见图，旧实现只留下 3 张线路图）。
     *
     * @param url 绝对 https 地址（解析时已把 `http://` 与 `//` 统一升级）
     * @param isAnimated 是否 GIF。UI 用角标标出「动图」，也用于分享封面回退时优先静态图
     * @param caption 图片前后的说明文字（目前仅在图片位于同一段落且段内有文字时取），可为空
     */
    @Serializable
    @SerialName("image")
    data class Image(
        val url: String,
        val isAnimated: Boolean = false,
        val caption: String = ""
    ) : NoticeSection

    /**
     * 正文表格（如上海冬至祭扫公告的「轨道交通站点 ↔ 对应墓园」18 行对照表）。
     *
     * 旧解析器只按 `p / img / section` 抽正文，`<table>` 整块被跳过——表格里的信息
     * 在详情页直接消失。运营后台富文本编辑器提供了表格工具，后续还会有城市使用，
     * 因此这里保留行列结构，交给 [NoticeTableCard] 用原生 M3 卡片渲染。
     *
     * 约束：所有行都补齐到相同列数（短行右补 `""`），UI 可以直接按列索引对齐。
     *
     * @param headers 表头：优先取 `<th>` 行；整张表没有 `<th>` 时把首行数据提升为表头
     * @param rows 数据行（不含被提升为表头的首行）；每行单元格数为 `max(headers.size, 各行单元格数)`
     */
    @Serializable
    @SerialName("data_table")
    data class DataTable(
        val headers: List<String> = emptyList(),
        val rows: List<List<String>> = emptyList()
    ) : NoticeSection

    /**
     * 公文落款（如「来源：上海交通」）。
     *
     * 单独建模而不是放在 [NoticeArticle.source] 里只给底部兜底：官方 HTML 里落款是
     * 正文末尾、尾部引流 GIF **之前**的一个 `<p style="text-align: right">`。若只在列表
     * 最底部渲染，落款会跑到 GIF 后面，和网页 DOM 顺序对不上。这里保留整行原文（含
     * 「来源：」前缀），UI 直接右对齐渲染；[NoticeArticle.source] 仍保存去掉前缀的机构名，
     * 供分享文案等旧字段继续使用。
     */
    @Serializable
    @SerialName("source_signoff")
    data class SourceSignOff(val text: String) : NoticeSection

    /**
     * 站点变更块。
     *
     * @param label 原文标签，如「新增站点4个」「取消1处站点」「站点更名」——保留原文，便于 UI 直接显示
     * @param stations 拆出的站点名；原文用「、」分隔，末尾可能带句号或空格
     */
    @Serializable
    @SerialName("station_change")
    data class StationChange(
        val type: NoticeChangeType,
        val label: String,
        val stations: List<String> = emptyList()
    ) : NoticeSection
}

/**
 * 站点变更类型。
 *
 * 比「新增/取消/调整」多两种：乌鲁木齐那篇出现了「站点更名」「迁移站点」，
 * 若都塞进 MODIFIED，M3 上就无法用不同色彩角色区分，运营也会觉得漏了信息。
 */
@Serializable
enum class NoticeChangeType {
    /** 新增站点 */
    ADDED,

    /** 取消站点 */
    REMOVED,

    /** 调整站点（走向/位置微调，但站点仍存在） */
    MODIFIED,

    /** 站点更名 */
    RENAMED,

    /** 站点迁移（位置移动，名称不变） */
    MOVED
}
