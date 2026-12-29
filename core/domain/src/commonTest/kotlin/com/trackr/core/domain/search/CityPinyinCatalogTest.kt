package com.trackr.core.domain.search

import kotlin.test.Test
import kotlin.test.assertEquals

class CityPinyinCatalogTest {

    private fun initialsOf(camelPinyin: String): String = CitySearchMatcher.initialsOf(camelPinyin)

    @Test
    fun `ambiguous syllable boundary cities split accurately`() {
        assertEquals("XiAnShi", CityPinyinCatalog.findPinyinByAdcode("610100"))
        assertEquals("xas", initialsOf(CityPinyinCatalog.findPinyinByAdcode("610100")))

        assertEquals("LuAnShi", CityPinyinCatalog.findPinyinByAdcode("341500"))
        assertEquals("las", initialsOf(CityPinyinCatalog.findPinyinByAdcode("341500")))

        assertEquals("JiAnShi", CityPinyinCatalog.findPinyinByAdcode("360800"))
        assertEquals("JiNingShi", CityPinyinCatalog.findPinyinByAdcode("370800"))
        assertEquals("XiNingShi", CityPinyinCatalog.findPinyinByAdcode("630100"))
        assertEquals("ChongQingShi", CityPinyinCatalog.findPinyinByAdcode("500000"))
    }

    @Test
    fun `district adcode resolves directly or falls back to prefecture city`() {
        assertEquals("BeiLinQu", CityPinyinCatalog.findPinyinByAdcode("610103"))
        assertEquals("blq", initialsOf(CityPinyinCatalog.findPinyinByAdcode("610103")))

        // 未知区县码时自动回退到所属地级市 610100
        assertEquals("XiAnShi", CityPinyinCatalog.findPinyinByAdcode("610199"))
    }

    @Test
    fun `full catalog size covers prefecture cities and districts`() {
        assertEquals(3361, CityPinyinCatalog.CODE_TO_CAMEL_PINYIN.size)
        assertEquals("DongChengQu", CityPinyinCatalog.findPinyinByAdcode("110101"))
    }
}
