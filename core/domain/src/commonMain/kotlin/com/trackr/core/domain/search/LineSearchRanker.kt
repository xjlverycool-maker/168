package com.trackr.core.domain.search

/**
 * 线路编号 query-aware 排序器。
 *
 * 与无查询上下文的 [com.trackr.core.domain.math.RouteProjectionMath.compareLineNames] 配合：
 * 先按「当前 query 的相关度分层」，同层再按短名优先，最后退回自然排序。
 * 分层遵循 1(精确无前缀) > 2(精确含前缀/数字等价) > 3(无前缀延伸) >
 * 4(有前缀延伸) > 5(中间包含) > 6(兜底)，非纯数字分支额外保留带前缀精确置顶（如 "夜23"）。
 */
object LineSearchRanker {
    private val BRACKET_REGEX = Regex("[\\(（].*?[\\)）]")
    private val SUFFIX_REGEX = Regex("(路|线|快线|专线|支线|夜线|环线|区间|高峰|内环|外环|接驳线|接驳专线)+$")
    private val PREFIX_REGEX = Regex("^(夜|专|快|支|临|高峰|旅游|社区|接驳|定制|[A-Za-z]+)")

    /** 返回线路名相对 [rawQuery] 的相关度等级，数值越小越靠前；空 query 返回 99。 */
    fun computeTier(rawQuery: String, lineName: String): Int {
        val q = rawQuery.trim().lowercase()
        if (q.isEmpty()) return 99
        val noBracket = lineName.replace(BRACKET_REGEX, "").trim()
        val noSuffixWithPrefix = noBracket.replace(SUFFIX_REGEX, "").trim().lowercase()
        val noSuffix = noSuffixWithPrefix.replace(PREFIX_REGEX, "").trim()
        val pureDigits = noSuffix.filter { it.isDigit() }
        val hasPrefix = PREFIX_REGEX.containsMatchIn(noSuffixWithPrefix)

        // 1. 纯数字搜索（如 "1", "10", "5", "50", "8", "80", "500", "740"）
        if (q.all { it.isDigit() }) {
            return when {
                !hasPrefix && noSuffix == q -> 1
                pureDigits == q -> 2
                !hasPrefix && noSuffix.startsWith(q) -> 3
                pureDigits.startsWith(q) -> 4
                noSuffix.contains(q) || pureDigits.contains(q) -> 5
                else -> 6
            }
        }

        // 2. 非纯数字搜索（如 "夜23", "M194", "K10", "钟楼"）
        return when {
            noSuffixWithPrefix == q || lineName.trim().lowercase() == q -> 1
            noSuffixWithPrefix.startsWith(q) -> 2
            lineName.lowercase().contains(q) -> 3
            else -> 4
        }
    }

    /** query-aware 比较器；[naturalComparator] 使用既有的自然排序保证同档稳定、可预期。 */
    fun comparator(
        rawQuery: String,
        naturalComparator: Comparator<String>
    ): Comparator<String> = Comparator { nameA, nameB ->
        val tierA = computeTier(rawQuery, nameA)
        val tierB = computeTier(rawQuery, nameB)
        if (tierA != tierB) return@Comparator tierA.compareTo(tierB)
        val cleanLenA = nameA.replace(BRACKET_REGEX, "").trim().length
        val cleanLenB = nameB.replace(BRACKET_REGEX, "").trim().length
        if (cleanLenA != cleanLenB) return@Comparator cleanLenA.compareTo(cleanLenB)
        naturalComparator.compare(nameA, nameB)
    }
}
