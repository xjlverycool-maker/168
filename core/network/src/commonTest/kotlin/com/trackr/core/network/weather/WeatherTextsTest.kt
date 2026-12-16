package com.trackr.core.network.weather

import kotlin.test.Test
import kotlin.test.assertEquals

class WeatherTextsTest {

    @Test
    fun skycon_knownAndUnknown() {
        assertEquals("晴", WeatherTexts.skyconLabel("CLEAR_DAY"))
        assertEquals("小雪", WeatherTexts.skyconLabel("LIGHT_SNOW"))
        assertEquals("☀️", WeatherTexts.skycon("CLEAR_DAY").icon)
        assertEquals("未知天气", WeatherTexts.skyconLabel(null))
        assertEquals("CUSTOM", WeatherTexts.skyconLabel("CUSTOM"))
    }

    @Test
    fun temperature_roundsAndAvoidsNegativeZero() {
        assertEquals("1°C", WeatherTexts.formatTemperature(0.6))
        assertEquals("0°C", WeatherTexts.formatTemperature(0.06))
        assertEquals("-3°C", WeatherTexts.formatTemperature(-3.3))
        assertEquals("0°C", WeatherTexts.formatTemperature(-0.4))
        assertEquals("-1°", WeatherTexts.formatDegrees(-0.83))
    }

    @Test
    fun metrics_formatting() {
        assertEquals("83%", WeatherTexts.formatHumidity(0.83))
        assertEquals("3.8 m/s", WeatherTexts.formatWindSpeed(3.83))
        assertEquals("北风", WeatherTexts.windDirection(0.0))
        assertEquals("西北风", WeatherTexts.windDirection(310.43))
        assertEquals("北风", WeatherTexts.windDirection(360.0))
        assertEquals("9.5 km", WeatherTexts.formatVisibility(9.54))
    }

    @Test
    fun limitNumber_andAqiTone() {
        assertEquals("3、8", WeatherTexts.formatLimitNumber("3,8"))
        assertEquals("W", WeatherTexts.formatLimitNumber("W"))
        assertEquals("—", WeatherTexts.formatLimitNumber("  "))
        assertEquals(AqiTone.GOOD, WeatherTexts.aqiTone(50))
        assertEquals(AqiTone.FAIR, WeatherTexts.aqiTone(51))
        assertEquals(AqiTone.WARN, WeatherTexts.aqiTone(102))
        assertEquals(AqiTone.BAD, WeatherTexts.aqiTone(151))
    }

    @Test
    fun lifeIndexLabels_coverAllEightFields() {
        assertEquals(8, LIFE_INDEX_FIELDS.size)
        assertEquals(listOf("运动", "路况", "紫外线", "穿衣", "感冒", "旅游", "钓鱼", "洗车"), LIFE_INDEX_FIELDS.map(WeatherTexts::lifeIndexLabel))
        assertEquals("红色", WeatherTexts.alertColor("大风红色预警"))
        assertEquals(null, WeatherTexts.alertColor("道路结冰预警"))
    }
}
