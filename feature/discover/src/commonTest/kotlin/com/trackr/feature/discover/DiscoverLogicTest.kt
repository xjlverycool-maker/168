package com.trackr.feature.discover

import com.trackr.core.model.DiscoverContentItem
import com.trackr.core.model.TransitCity
import com.trackr.core.network.weather.CityCatalog
import com.trackr.core.network.weather.WeatherCity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DiscoverLogicTest {
    private val catalog = CityCatalog(
        listOf(
            WeatherCity("076", "西安", "XiAn", "陕西", 34.2658, 108.9541),
            WeatherCity("027", "北京", "BeiJing", "北京", 39.9042, 116.4074),
            WeatherCity("034", "上海", "ShangHai", "上海", 31.2304, 121.4737),
        )
    )

    @Test
    fun transitCityNameWithSuffix_matchesCatalogEntry() {
        val city = DiscoverCityResolver.fromTransitCity(catalog, TransitCity(cityId = "bus-code", cityName = "西安市"))
        assertEquals("076", city?.id)
        assertEquals("上海", DiscoverCityResolver.fromTransitCity(catalog, TransitCity(cityId = "bus-code", cityName = "上海市"))?.name)
        assertNull(DiscoverCityResolver.fromTransitCity(catalog, TransitCity(cityId = "current", cityName = "current")))
    }

    @Test
    fun gpsUsesReverseGeocodedCityName_andRejectsUnknownCityEvenIfNearby() {
        assertEquals(
            "076",
            DiscoverCityResolver.fromReverseGeocode(catalog, "西安市", "长安区", longitude = 108.94, latitude = 34.26)?.id
        )
        // 高德返回了城市名但它不在 494 城里：不猜测临近城市，交页面空状态引导
        assertNull(DiscoverCityResolver.fromReverseGeocode(catalog, "不存在市", "某区", longitude = 108.94, latitude = 34.26))
        assertEquals("027", DiscoverCityResolver.fromReverseGeocode(catalog, "北京市", null, 116.4, 39.9)?.id)
    }

    @Test
    fun caiyunFallbackWithoutCityName_usesNearestCatalogCityOnlyWithinRange() {
        assertEquals("076", DiscoverCityResolver.fromReverseGeocode(catalog, null, "长安区", longitude = 108.94, latitude = 34.26)?.id)
        assertNull(DiscoverCityResolver.fromReverseGeocode(catalog, null, "区县", longitude = 0.0, latitude = 0.0))
        assertNull(DiscoverCityResolver.fromReverseGeocode(catalog, null, null, longitude = 108.94, latitude = 34.26))
    }

    @Test
    fun externalLinkPolicy_allowsOnlyAbsoluteHttpAndHttps() {
        val safe = listOf("https://example.com/a?x=1#y", "http://example.com", " HTTPS://m.weibo.cn/item ")
        safe.forEach { assertEquals(it.trim(), DiscoverLinkPolicy.safeHttpUrl(it)) }
        val rejected = listOf(
            "", "javascript:alert(1)", "trackr://weather?cityId=076", "data:text/html,hi", "file:///etc/passwd",
            "//example.com/a", "ftp://example.com/a", "https:///no-host", "https://example.com/a b", "https://example.com\\evil",
            "http:/single-slash", "intent://x#Intent;end", null
        )
        rejected.forEach { assertNull(DiscoverLinkPolicy.safeHttpUrl(it), "不应放行：$it") }
    }

    @Test
    fun timeFormatting_usesClockFromFeedDates() {
        assertEquals("07:05", clockOf("2026-12-19 07:05:00"))
        assertEquals("18:40", clockOf("18:40"))
        assertEquals("--:--", clockOf(""))
        assertEquals("12-19 08:30", "2026-12-19 08:30:12".prettyDateTime())
        assertTrue("2026-12-19 08:30:12".prettyDateTime().startsWith("12-19"))
    }

    @Test
    fun contentsGrouping_keepsFourOfficialCategories_andBucketsTheRestIntoOther() {
        val items = listOf(
            DiscoverContentItem(title = "a", tag = "展览"),
            DiscoverContentItem(title = "b", tag = "话剧"),
            DiscoverContentItem(title = "c", tag = "脱口秀"),
            DiscoverContentItem(title = "d", tag = "演唱会"),
            DiscoverContentItem(title = "e", tag = "沉浸剧场"),
            DiscoverContentItem(title = "f", tag = "戏曲艺术"),
            DiscoverContentItem(title = "g", tag = ""),
            DiscoverContentItem(title = "h", tag = " 展览 "),
        )
        val groups = groupContentsByCategory(items)
        assertEquals(
            listOf("展览" to 2, "话剧" to 1, "脱口秀" to 1, "演唱会" to 1, "其他" to 3),
            groups.map { it.category to it.items.size }
        )
        // 只有一类时不产生多余分类；空列表返回空
        assertEquals(listOf("其他"), groupContentsByCategory(listOf(DiscoverContentItem(tag = "相声"))).map { it.category })
        assertTrue(groupContentsByCategory(emptyList()).isEmpty())
    }

    @Test
    fun updateLabel_andAirDate_areFormattedLikeOfficialH5() {
        assertEquals("12/21更新", updateLabel("2026-12-21"))
        assertEquals("12/21更新", updateLabel("2026-12-21 08:00"))
        assertEquals("01/05更新", updateLabel("2026/1/5"))
        assertEquals("", updateLabel(""))
        assertEquals("", updateLabel("not-a-date"))

        assertEquals("12-23 周三", prettyAirDate("2026-12-23"))
        assertEquals("12-21 周一", prettyAirDate("2026-12-21"))
        assertEquals("12-27 周日", prettyAirDate("2026-12-27"))
        assertEquals("原样返回", prettyAirDate("原样返回"))
    }

    @Test
    fun memeHeadline_stripsBookTitleQuotes() {
        assertEquals("快乐速递：一秒笑喷合集", memeHeadline("「快乐速递：一秒笑喷合集」"))
        assertEquals("标题", memeHeadline(" 标题 "))
        assertEquals("", memeHeadline(""))
    }
}
