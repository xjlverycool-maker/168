package com.trackr.core.network.weather

import kotlin.test.Test
import kotlin.test.assertEquals

class WeatherTextsTest {

    @Test
    fun skycon_knownAndUnknown() {
        assertEquals("晴", WeatherTexts.skyconLabel("CLEAR_DAY"))
        assertEquals("小雪", WeatherTexts.skyconLabel("LIGHT_SNOW"))
        assertEquals("晴", WeatherTexts.skycon("CLEAR_DAY").label)
        assertEquals("未知天气", WeatherTexts.skyconLabel(null))
        assertEquals("CUSTOM", WeatherTexts.skyconLabel("CUSTOM"))
    }

    @Test
    fun weatherTexts_neverCarryEmojiIcons() {
        // 图标已全部迁移到 TrackrIcons 矢量（Phosphor Icons），文案层不得再残留 emoji
        val emojiRanges = listOf(
            0x1F000..0x1FAFF,
            0x2600..0x27BF,
            0xFE0F..0xFE0F,
            0x2B00..0x2BFF,
        )
        fun hasEmoji(text: String): Boolean = text.any { ch ->
            val cp = ch.code
            emojiRanges.any { cp in it }
        }
        val samples = listOf("CLEAR_DAY", "CLEAR_NIGHT", "PARTLY_CLOUDY_DAY", "PARTLY_CLOUDY_NIGHT", "CLOUDY", "LIGHT_RAIN", "STORM_SNOW", "WIND", null, "CUSTOM")
            .map { WeatherTexts.skycon(it).label } +
            LIFE_INDEX_FIELDS.map(WeatherTexts::lifeIndexLabel)
        samples.forEach { label ->
            assertEquals(false, hasEmoji(label), "文案不应包含 emoji：$label")
        }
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
