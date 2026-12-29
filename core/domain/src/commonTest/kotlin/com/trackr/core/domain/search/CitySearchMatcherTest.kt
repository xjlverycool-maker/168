package com.trackr.core.domain.search

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CitySearchMatcherTest {

    @Test
    fun `pinyin full spelling and initials both match district and city`() {
        assertTrue(
            CitySearchMatcher.matches(
                query = "bl",
                cityName = "碑林区",
                pinyin = "BeiLinQu",
                prefecture = "西安市",
                province = "陕西"
            )
        )
        assertTrue(
            CitySearchMatcher.matches(
                query = "beilin",
                cityName = "碑林区",
                pinyin = "BeiLinQu",
                prefecture = "西安市",
                province = "陕西"
            )
        )
        assertTrue(
            CitySearchMatcher.matches(
                query = "xas",
                cityName = "西安市",
                pinyin = "XiAnShi",
                prefecture = null,
                province = "陕西"
            )
        )
    }

    @Test
    fun `exact hits rank before prefix and contains`() {
        val q = "xa"
        assertEquals(
            1,
            CitySearchMatcher.rank(q, "西安", "XiAn", null, "陕西"),
            "首字母精确命中置顶"
        )
        assertEquals(
            2,
            CitySearchMatcher.rank(q, "西安县", "XiAnXian", "西安市", "陕西"),
            "首字母前缀次之"
        )
        assertEquals(
            99,
            CitySearchMatcher.rank(q, "碑林区", "BeiLinQu", "西安市", "陕西"),
            "上级与省份按汉字匹配，不参与拼音匹配"
        )
        assertEquals(
            4,
            CitySearchMatcher.rank("陕西", "碑林区", "BeiLinQu", "西安市", "陕西"),
            "省份包含兜底"
        )
        assertEquals(
            4,
            CitySearchMatcher.rank("西安", "碑林区", "BeiLinQu", "西安市", "陕西"),
            "上级地级市包含兜底"
        )
        assertFalse(
            CitySearchMatcher.matches("zzzz", "碑林区", "BeiLinQu", "西安市", "陕西")
        )
    }

    @Test
    fun `blank query is neutral`() {
        assertEquals(0, CitySearchMatcher.rank("  ", "西安市", "XiAnShi", null, "陕西"))
        assertEquals("xas", CitySearchMatcher.initialsOf("XiAnShi"))
    }
}
