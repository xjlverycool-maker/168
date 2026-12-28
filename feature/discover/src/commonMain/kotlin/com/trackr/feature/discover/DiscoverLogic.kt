package com.trackr.feature.discover

import com.trackr.core.model.DiscoverContentItem
import com.trackr.core.model.DiscoverFeed
import com.trackr.core.model.DiscoverMemeItem

/** 官方「发现身边好玩」的分类顺序：只有这四类保持原始 tag，其余全部归入「其他」 */
internal val DiscoverContentCategories: List<String> = listOf("展览", "话剧", "脱口秀", "演唱会", "其他")

internal data class DiscoverContentGroup(
    val category: String,
    val items: List<DiscoverContentItem>,
)

/** 官方 H5 `L(tag)` 规则：展览 / 话剧 / 脱口秀 / 演唱会 原样保留，空标签与「沉浸剧场」「戏曲艺术」「相声」等都归「其他」 */
internal fun contentCategoryOf(tag: String): String {
    val normalized = tag.trim()
    return if (normalized in DiscoverContentCategories && normalized != "其他") normalized else "其他"
}

/** 按官方顺序分组并去掉空分类；至少有一组时页面才显示「发现身边好玩」 */
internal fun groupContentsByCategory(contents: List<DiscoverContentItem>): List<DiscoverContentGroup> =
    DiscoverContentCategories.map { category ->
        DiscoverContentGroup(
            category = category,
            items = contents.filter { contentCategoryOf(it.tag) == category },
        )
    }.filter { it.items.isNotEmpty() }

/** 板块右上角的「MM/DD更新」：取接口 dt（yyyy-MM-dd 或 yyyy/MM/dd），无法解析时不显示 */
internal fun updateLabel(dt: String): String {
    val match = Regex("""(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})""").find(dt.trim()) ?: return ""
    val month = match.groupValues[2].toIntOrNull() ?: return ""
    val day = match.groupValues[3].toIntOrNull() ?: return ""
    if (month !in 1..12 || day !in 1..31) return ""
    return "${month.toString().padStart(2, '0')}/${day.toString().padStart(2, '0')}更新"
}

private val WEEKDAY_LABELS = listOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")

/** 机票日期：官方显示「MM-DD 周X」，解析失败时原样返回（如 "2026-12-23" → "12-23 周三"） */
internal fun prettyAirDate(raw: String): String {
    val text = raw.trim()
    val match = Regex("""^(\d{4})-(\d{1,2})-(\d{1,2})""").find(text) ?: return text
    val year = match.groupValues[1].toIntOrNull() ?: return text
    val month = match.groupValues[2].toIntOrNull() ?: return text
    val day = match.groupValues[3].toIntOrNull() ?: return text
    if (month !in 1..12 || day !in 1..31) return text
    val weekday = weekdayIndex(year, month, day)
    return "${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')} ${WEEKDAY_LABELS[weekday]}"
}

/** Sakamoto 算法：0=周日 … 6=周六（commonMain 无 java.time，手算避免额外依赖） */
private fun weekdayIndex(year: Int, month: Int, day: Int): Int {
    val offsets = intArrayOf(0, 3, 2, 5, 0, 3, 5, 1, 4, 6, 2, 4)
    val y = if (month < 3) year - 1 else year
    return ((y + y / 4 - y / 100 + y / 400 + offsets[month - 1] + day) % 7 + 7) % 7
}

/** 段子页大标题：去掉官方标题外层的「」 */
internal fun memeHeadline(title: String): String = title.trim().trim('「', '」').trim()

/**
 * 发现页模块筛选胶囊：按当前城市实际下发的非空模块动态生成，缺失模块不显示对应胶囊；
 * 只有一类模块时返回空列表（不需要筛选条）。「本地热点」含 Hotspot 头图 / 天气 / hots / 热搜。
 */
enum class DiscoverModuleFilter(val label: String) {
    ALL("全部"),
    /** 标签用「热点」而不是「本地热点」：避免与 Hotspot 卡片里的「本地热点」徽章文案重名 */
    HOTSPOT("热点"),
    SHOW("演出展览"),
    FLIGHT("特价机票"),
    RECRUIT("本地招聘"),
    STROLL("段子速递"),
}

internal fun availableModuleFilters(feed: DiscoverFeed): List<DiscoverModuleFilter> {
    val categories = buildList {
        if (feed.showsHotspotCard || feed.hasWeather || feed.hots.isNotEmpty() || feed.wbs.isNotEmpty()) {
            add(DiscoverModuleFilter.HOTSPOT)
        }
        if (feed.contents.isNotEmpty()) add(DiscoverModuleFilter.SHOW)
        if (feed.airs.isNotEmpty()) add(DiscoverModuleFilter.FLIGHT)
        if (feed.recruits.isNotEmpty()) add(DiscoverModuleFilter.RECRUIT)
        if (feed.memes.isNotEmpty()) add(DiscoverModuleFilter.STROLL)
    }
    return if (categories.size <= 1) emptyList() else listOf(DiscoverModuleFilter.ALL) + categories
}

/** 段子点赞的稳定 key（接口没有 id，用序号 + 标题 + 正文前缀，刷新后同一条仍能保持点赞态） */
internal fun memeLikeKey(index: Int, item: DiscoverMemeItem): String =
    "$index:${item.title}:${item.memeContent.take(32)}"
