package com.trackr.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 掌上公交地铁页城市码/站点提示补全逻辑（mybus.subway.js 逆向）的纯函数测试。 */
class MetroModelsTest {

    private val beijing = MetroCity(
        cityCode = "1100", cityName = "北京市", adcode = "1100", spell = "beijing",
        legacyCityCode = "010"
    )
    private val xian = MetroCity(
        cityCode = "6101", cityName = "西安市", adcode = "6101", spell = "xian",
        legacyCityCode = "029"
    )

    @Test
    fun normalizeCityCode_defaultsTrimsUnderscoresAndDropsTrailingZeros() {
        assertEquals("010", normalizeMetroCityCode(null))
        assertEquals("010", normalizeMetroCityCode("  "))
        assertEquals("0755", normalizeMetroCityCode("0755"))
        assertEquals("4403", normalizeMetroCityCode("4403_00"))
        assertEquals("1100", normalizeMetroCityCode("110000"))
        // 长度不超过 4 的区号即使以 00 结尾也不裁剪
        assertEquals("0100", normalizeMetroCityCode("0100"))
    }

    @Test
    fun aliasCityCode_appliesXianAndWenzhouSpecialsOnly() {
        assertEquals("029", aliasMetroCityCode("02901"))
        assertEquals("0577", aliasMetroCityCode("057703"))
        assertEquals("010", aliasMetroCityCode("010"))
        assertEquals("029010", aliasMetroCityCode("029010"))
    }

    @Test
    fun findByCityCode_matchesAdcodeLegacyCodeAndNormalizedInputs() {
        val cities = listOf(xian, beijing)
        assertEquals(beijing, cities.findByCityCode("1100"))
        assertEquals(beijing, cities.findByCityCode("010"))
        assertEquals(beijing, cities.findByCityCode("110000"))
        assertEquals(xian, cities.findByCityCode("029"))
        assertEquals(xian, cities.findByCityCode("02901"))
        assertNull(cities.findByCityCode(""))
        assertNull(cities.findByCityCode(null))
        assertNull(cities.findByCityCode("9999"))
    }

    @Test
    fun attachLegacyCityCodes_prefersSameCityNameOverSameAdcodeDistricts() {
        val legacy = listOf(
            MetroLegacyCity("01001", "顺义区", "1100", "http://icon/beijing.png"),
            MetroLegacyCity("010", "北京市", "1100", "http://icon/beijing.png"),
            MetroLegacyCity("029", "西安市", "6101", "http://icon/xian.png"),
        )
        val merged = listOf(
            MetroCity("1100", "北京市", "1100", "beijing"),
            MetroCity("6101", "西安市", "6101", "xian"),
            MetroCity("3100", "上海市", "3100", "shanghai"),
        ).attachLegacyCityCodes(legacy)

        assertEquals("010", merged[0].legacyCityCode)
        assertEquals("029", merged[1].legacyCityCode)
        assertEquals("", merged[2].legacyCityCode)
        // 原有字段不受影响
        assertEquals("beijing", merged[0].spell)
        assertEquals("1100", merged[0].cityCode)
    }

    @Test
    fun attachLegacyCityCodes_fallsBackToFirstDistrictEntryWhenNoNameMatches() {
        val legacy = listOf(MetroLegacyCity("01001", "顺义区", "1100"))
        val merged = listOf(MetroCity("1100", "北京市", "1100", "beijing")).attachLegacyCityCodes(legacy)
        assertEquals("01001", merged.single().legacyCityCode)
    }

    @Test
    fun attachLegacyCityCodes_emptyLegacyReturnsUnchangedList() {
        val cities = listOf(beijing, xian)
        assertEquals(cities, cities.attachLegacyCityCodes(emptyList()))
    }

    @Test
    fun withStationHints_overridesCoordinatesAndFillsFullName() {
        val network = MetroNetwork(
            cityCode = "1100",
            cityName = "北京市",
            lines = listOf(
                MetroLine(
                    name = "1号线", fullName = "地铁1号线", colorHex = "A42E83", order = 1,
                    stops = listOf(
                        MetroStop("四惠东", MetroPoint(0f, 0f), 116.515000, 39.908000, false),
                        MetroStop("苹果园", MetroPoint(1f, 0f), 116.178674, 39.925853, false),
                    )
                )
            ),
            stations = listOf(
                MetroStation("四惠东", MetroPoint(0f, 0f), 116.515000, 39.908000, listOf("1号线"), listOf("A42E83"), false),
                MetroStation("苹果园", MetroPoint(1f, 0f), 116.178674, 39.925853, listOf("1号线"), listOf("A42E83"), false),
            ),
            bounds = MetroBounds(0f, 1f, 0f, 0f)
        )
        val hints = mapOf(
            "四惠东" to MetroStationHint("四惠东（地铁站）", 116.515663, 39.908491),
            "苹果园" to MetroStationHint("苹果园（地铁站）", 0.0, 0.0),
        )

        val merged = network.withStationHints(hints)

        val station = merged.stations.first { it.name == "四惠东" }
        assertEquals(116.515663, station.lng)
        assertEquals(39.908491, station.lat)
        assertEquals("四惠东（地铁站）", station.fullName)
        val stop = merged.lines.single().stops.first { it.name == "四惠东" }
        assertEquals(116.515663, stop.lng)
        assertEquals(39.908491, stop.lat)

        // (0,0) 视为无效提示：坐标保持不变但仍补全站名
        val invalid = merged.stations.first { it.name == "苹果园" }
        assertEquals(116.178674, invalid.lng)
        assertEquals(39.925853, invalid.lat)
        assertEquals("苹果园（地铁站）", invalid.fullName)
        assertEquals(116.178674, merged.lines.single().stops.first { it.name == "苹果园" }.lng)

        // 没有提示的站不受影响
        val noHints = network.withStationHints(emptyMap())
        assertEquals(network, noHints)
        assertTrue(network.withStationHints(mapOf("不存在" to MetroStationHint("X", 1.0, 2.0))).stations.all { it.fullName.isEmpty() })
    }

    @Test
    fun findMetroCity_keepsMatchingByBusCityNameAndCode() {
        val cities = listOf(xian).attachLegacyCityCodes(listOf(MetroLegacyCity("029", "西安市", "6101")))
        val byName = cities.findMetroCity(TransitCity(cityId = "6101", cityName = "西安市", cityCode = "610100"))
        assertEquals("6101", byName?.cityCode)
        val byLegacyCode = cities.findMetroCity(TransitCity(cityId = "x", cityName = "西安", cityCode = "029"))
        assertEquals("6101", byLegacyCode?.cityCode)
        assertNull(cities.findMetroCity(TransitCity(cityId = "9999", cityName = "未知城", cityCode = "999900")))
    }
}
