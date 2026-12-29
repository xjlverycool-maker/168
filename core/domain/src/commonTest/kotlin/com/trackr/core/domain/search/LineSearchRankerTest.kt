package com.trackr.core.domain.search

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 线路编号搜索排序（LineSearchRanker）边界单测（core:domain commonTest）。
 * 覆盖：
 * 1. 短数字边界：1、10、5、50、8、80
 * 2. 长数字边界：500、740
 * 3. 非纯数字带前缀精确置顶：夜23、M194、K10
 */
class LineSearchRankerTest {

    /** 模拟仓库现有的自然排序比较器（按提取的数值段比较大小，确保 "10路" 排在 "100路" 之前）。 */
    private val naturalLineComparator = Comparator<String> { a, b ->
        val numA = a.filter { it.isDigit() }.toLongOrNull() ?: Long.MAX_VALUE
        val numB = b.filter { it.isDigit() }.toLongOrNull() ?: Long.MAX_VALUE
        if (numA != numB) numA.compareTo(numB) else a.compareTo(b)
    }

    private fun rank(query: String, candidates: List<String>): List<String> {
        val comparator = LineSearchRanker.comparator(query, naturalLineComparator)
        return candidates.sortedWith(comparator)
    }

    @Test
    fun `query 1 ranks exact 1 line first and orders 10 before 100`() {
        val candidates = listOf(
            "100路", "21路", "10路", "K1路", "1路区间", "1路", "夜102路", "1A"
        )
        assertEquals(
            listOf("1路", "1路区间", "1A", "K1路", "10路", "100路", "夜102路", "21路"),
            rank("1", candidates)
        )
    }

    @Test
    fun `query 10 ranks exact 10 line above 100 and 110`() {
        val candidates = listOf("110路", "100路", "10路(开往火车站)", "10路", "夜10路", "210路")
        assertEquals(
            listOf("10路", "10路(开往火车站)", "夜10路", "100路", "110路", "210路"),
            rank("10", candidates)
        )
    }

    @Test
    fun `query 5 ranks exact 5 line above 50 and 500`() {
        val candidates = listOf("500路", "50路", "15路", "专5路", "5路", "5路快线")
        assertEquals(
            listOf("5路", "5路快线", "专5路", "50路", "500路", "15路"),
            rank("5", candidates)
        )
    }

    @Test
    fun `query 50 ranks exact 50 line above 500 and 150`() {
        val candidates = listOf("150路", "500路", "501路", "K50路", "50路", "50B")
        assertEquals(
            listOf("50路", "50B", "K50路", "500路", "501路", "150路"),
            rank("50", candidates)
        )
    }

    @Test
    fun `query 8 and 80 isolate exact matches from extensions and suffixes`() {
        val candidates8 = listOf("800路", "80路", "18路", "夜8路", "8路")
        assertEquals(
            listOf("8路", "夜8路", "80路", "800路", "18路"),
            rank("8", candidates8)
        )

        val candidates80 = listOf("180路", "808路", "80路区间", "80路", "快80路")
        assertEquals(
            listOf("80路", "80路区间", "快80路", "808路", "180路"),
            rank("80", candidates80)
        )
    }

    @Test
    fun `query 500 and 740 rank exact lines at top`() {
        val candidates500 = listOf("1500路", "5001路", "K500路", "500路", "500路区间")
        assertEquals(
            listOf("500路", "500路区间", "K500路", "5001路", "1500路"),
            rank("500", candidates500)
        )

        val candidates740 = listOf("7401路", "兴740路", "740路", "1740路")
        assertEquals(
            listOf("740路", "兴740路", "7401路", "1740路"),
            rank("740", candidates740)
        )
    }

    @Test
    fun `non-numeric prefix queries like 夜23 and M194 rank exact match at Tier 1`() {
        val candidatesYe23 = listOf("夜230路", "夜23路区间", "夜23路", "23路")
        assertEquals(
            listOf("夜23路", "夜23路区间", "夜230路", "23路"),
            rank("夜23", candidatesYe23)
        )
        assertEquals(1, LineSearchRanker.computeTier("夜23", "夜23路"))
        assertEquals(1, LineSearchRanker.computeTier("夜23", "夜23路区间"))
        assertEquals(2, LineSearchRanker.computeTier("夜23", "夜230路"))

        val candidatesM194 = listOf("M1941路", "M194路", "194路")
        assertEquals(listOf("M194路", "M1941路", "194路"), rank("m194", candidatesM194))

        val candidatesK10 = listOf("K100路", "K10路", "10路")
        assertEquals(listOf("K10路", "K100路", "10路"), rank("K10", candidatesK10))
    }

    @Test
    fun `empty query returns neutral tier`() {
        assertEquals(99, LineSearchRanker.computeTier("  ", "1路"))
    }
}
