package com.trackr.core.data.city

import com.trackr.core.model.CityBaseline
import com.trackr.core.model.CityCatalogValidator
import com.trackr.core.model.CityDataEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 远端城市列表校验：拒绝非法/不完整数据，保留合法数据（防止坏数据覆盖城市选择器）。 */
class CityCatalogValidatorTest {

    private fun city(
        id: String = "021",
        name: String = "上海",
        pinyin: String = "Shanghai",
        province: String = "上海",
        adcode: String? = "310000",
        lat: Double? = 31.23,
        lng: Double? = 121.47,
        logoUrl: String? = null,
        parent: String? = null
    ) = CityDataEntry(
        cityId = id,
        cityName = name,
        pinyin = pinyin,
        supportSubway = true,
        isHot = false,
        cityCode = adcode,
        province = province,
        parentCity = parent,
        logoUrl = logoUrl,
        latitude = lat,
        longitude = lng
    )

    private fun reason(input: List<CityDataEntry>): String =
        CityCatalogValidator.validate(input).exceptionOrNull()?.message ?: "应当校验失败"

    @Test
    fun validEntries_passAndAreTrimmed() {
        val result = CityCatalogValidator.validate(
            listOf(city(id = " 021 ", name = " 上海 ", pinyin = "Shanghai", province = " 上海 "), city(id = "010", name = "北京", pinyin = "", province = "北京", adcode = null))
        )
        assertTrue(result.isSuccess)
        val entries = result.getOrThrow()
        assertEquals(2, entries.size)
        assertEquals("021", entries[0].cityId)
        assertEquals("上海", entries[0].cityName)
        assertEquals("上海", entries[0].province)
        // pinyin 可空（协议 v1 可省），空值不报错
        assertEquals("", entries[1].pinyin)
        assertEquals(null, entries[1].cityCode)
    }

    @Test
    fun emptyList_rejected() {
        assertEquals("城市列表为空", reason(emptyList()))
    }

    @Test
    fun duplicateCityId_rejected() {
        assertTrue(reason(listOf(city(), city())) .contains("重复"))
    }

    @Test
    fun blankCityId_name_province_rejected() {
        assertTrue(reason(listOf(city(id = " "))).contains("cityId 为空"))
        assertTrue(reason(listOf(city(name = " "))).contains("城市名称为空"))
        assertTrue(reason(listOf(city(province = " "))).contains("省份为空"))
        assertTrue(reason(listOf(city(id = "a b"))).contains("非法字符"))
        assertTrue(reason(listOf(city(name = "上\n海"))).contains("城市名称不合法"))
    }

    @Test
    fun invalidPinyin_adcode_logoUrl_rejected() {
        assertTrue(reason(listOf(city(pinyin = "上海话"))).contains("拼音不合法"))
        assertTrue(reason(listOf(city(pinyin = "a/b"))).contains("拼音不合法"))
        assertTrue(reason(listOf(city(adcode = "31000"))).contains("6 位数字"))
        assertTrue(reason(listOf(city(logoUrl = "http://example.com/logo.png"))).contains("HTTPS"))
        assertTrue(reason(listOf(city(logoUrl = "https://example.com/a b.png"))).contains("HTTPS"))
    }

    @Test
    fun invalidCoordinates_rejected() {
        assertTrue(reason(listOf(city(lat = 31.0, lng = null))).contains("同时提供"))
        assertTrue(reason(listOf(city(lat = null, lng = 121.0))).contains("同时提供"))
        assertTrue(reason(listOf(city(lat = 91.0, lng = 121.0))).contains("纬度超出范围"))
        assertTrue(reason(listOf(city(lat = 31.0, lng = 181.0))).contains("经度超出范围"))
        assertTrue(reason(listOf(city(lat = 0.0, lng = 0.0))).contains("不能同时为 0"))
        assertTrue(reason(listOf(city(lat = Double.NaN, lng = 121.0))).contains("有效数字"))
        assertTrue(reason(listOf(city(lat = Double.POSITIVE_INFINITY, lng = 121.0))).contains("有效数字"))
    }

    @Test
    fun optionalCoordinates_absentIsAllowed() {
        val result = CityCatalogValidator.validate(listOf(city(lat = null, lng = null)))
        assertTrue(result.isSuccess)
        assertEquals(null, result.getOrThrow().single().latitude)
    }

    @Test
    fun baseline_isValidAndNonEmpty() {
        assertTrue(CityBaseline.entries.isNotEmpty())
        val validated = CityCatalogValidator.validate(CityBaseline.entries)
        assertTrue(validated.isSuccess, validated.exceptionOrNull()?.message)
        assertEquals(CityBaseline.entries.size, CityBaseline.cities.size)
        assertEquals(CityBaseline.entries.size, validated.getOrThrow().size)
    }
}
