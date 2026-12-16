package com.trackr.core.network.weather

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** 城市目录：解析过滤、名称/省份/拼音/首字母搜索、附近城市匹配。 */
class CityCatalogTest {

    private val json = """
        [
          {"id":"027","name":"北京","pinyin":"BeiJing","province":"北京","lat":39.9223,"lng":116.383027,"hot":true},
          {"id":"076","name":"西安","pinyin":"XiAn","province":"陕西","lat":34.073274,"lng":108.96799,"hot":true},
          {"id":"bad1","name":"缺坐标","pinyin":"Que","province":"测试"},
          {"id":"bad2","name":"字符串坐标","pinyin":"Zi","province":"测试","lat":"34.0","lng":108.0},
          {"id":"140","name":"长治","pinyin":"ChangZhi","province":"山西","lat":36.195386,"lng":113.116255}
        ]
    """.trimIndent()

    private val catalog = CityCatalog.parse(json)

    @Test
    fun parse_skipsMalformedRecords() {
        assertEquals(listOf("027", "076", "140"), catalog.cities.map { it.id })
        assertEquals(true, catalog.cities.first().hot)
        assertEquals(false, catalog.cities.last().hot)
    }

    @Test
    fun parse_rejectsNonArrayRoot() {
        assertFailsWith<IllegalArgumentException> { CityCatalog.parse("""{"cities":[]}""") }
    }

    @Test
    fun search_byNameProvincePinyinAndInitials() {
        assertEquals(listOf("西安"), catalog.search("西安").map { it.name })
        assertEquals(listOf("西安"), catalog.search("陕西").map { it.name })
        assertEquals(listOf("北京"), catalog.search("北京").map { it.name })
        assertEquals(listOf("长治"), catalog.search("changzhi").map { it.name })
        assertEquals(listOf("长治"), catalog.search("c").map { it.name })
        assertEquals(listOf("长治"), catalog.search("cz").map { it.name })
        assertEquals(listOf("西安"), catalog.search("xa").map { it.name })
        assertEquals(listOf("西安"), catalog.search("xian").map { it.name })
        assertEquals(listOf("西安"), catalog.search("  Xi An ").map { it.name })
        assertTrue(catalog.search("不存在的城市").isEmpty())
    }

    @Test
    fun search_emptyQuery_returnsAllInOriginalOrder() {
        assertEquals(listOf("北京", "西安", "长治"), catalog.search("  ").map { it.name })
    }

    @Test
    fun byId_andNearest() {
        assertEquals("西安", catalog.byId("076")?.name)
        assertEquals(null, catalog.byId("nope"))
        assertEquals("西安", catalog.nearest(108.97, 34.07)?.name)
        assertEquals(null, catalog.nearest(121.47, 31.23))
        assertNotNull(catalog.byId("140"))
    }

    @Test
    fun initials_onlyUppercaseLetters_likeReferenceJs() {
        assertEquals("bj", WeatherCity("1", "北京", "BeiJing", "北京", 0.0, 0.0).initials)
        assertEquals("xa", WeatherCity("2", "西安", "XiAn", "陕西", 0.0, 0.0).initials)
        assertEquals("cq", WeatherCity("3", "重庆", "ChongQing", "重庆", 0.0, 0.0).initials)
    }
}
