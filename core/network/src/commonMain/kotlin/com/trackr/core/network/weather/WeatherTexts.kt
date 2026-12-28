package com.trackr.core.network.weather

import kotlin.math.roundToInt

/**
 * 天空状况的展示信息：仅中文名。
 *
 * 图标不再以 emoji 字符串形式存在于数据层：界面统一按 skycon code 映射
 * `:core:designsystem` 的 `TrackrIcons` 矢量图标（Phosphor Icons, MIT）。
 */
data class SkyconMeta(val label: String)

private val SKYCON_LABELS: Map<String, String> = mapOf(
    "CLEAR_DAY" to "晴",
    "CLEAR_NIGHT" to "晴",
    "PARTLY_CLOUDY_DAY" to "多云",
    "PARTLY_CLOUDY_NIGHT" to "多云",
    "CLOUDY" to "阴",
    "LIGHT_HAZE" to "轻度雾霾",
    "MODERATE_HAZE" to "中度雾霾",
    "HEAVY_HAZE" to "重度雾霾",
    "LIGHT_RAIN" to "小雨",
    "MODERATE_RAIN" to "中雨",
    "HEAVY_RAIN" to "大雨",
    "STORM_RAIN" to "暴雨",
    "FOG" to "雾",
    "LIGHT_SNOW" to "小雪",
    "MODERATE_SNOW" to "中雪",
    "HEAVY_SNOW" to "大雪",
    "STORM_SNOW" to "暴雪",
    "DUST" to "浮尘",
    "SAND" to "沙尘",
    "WIND" to "大风",
)

private val LIFE_INDEX_LABELS: Map<String, String> = mapOf(
    "SportIndex" to "运动",
    "RoadConditionIndex" to "路况",
    "UltravioletIndex" to "紫外线",
    "DressingIndex" to "穿衣",
    "ColdRiskIndex" to "感冒",
    "TravelIndex" to "旅游",
    "AnglingIndex" to "钓鱼",
    "CarWashingIndex" to "洗车",
)

private val WIND_DIRECTIONS = listOf("北风", "东北风", "东风", "东南风", "南风", "西南风", "西风", "西北风")

object WeatherTexts {
    fun skycon(code: String?): SkyconMeta =
        SkyconMeta(SKYCON_LABELS[code] ?: code?.takeIf { it.isNotBlank() } ?: "未知天气")

    fun skyconLabel(code: String?): String = skycon(code).label

    fun lifeIndexLabel(field: String): String = LIFE_INDEX_LABELS[field] ?: field

    /** 四舍五入取整；-0.4 这类结果归零，避免界面出现 "-0°"。 */
    fun roundTemperature(celsius: Double): Int {
        val rounded = celsius.roundToInt()
        return if (rounded == 0) 0 else rounded
    }

    fun formatTemperature(celsius: Double): String = "${roundTemperature(celsius)}°C"

    fun formatDegrees(celsius: Double): String = "${roundTemperature(celsius)}°"

    fun formatHumidity(humidity: Double): String = "${(humidity * 100).roundToInt()}%"

    fun formatWindSpeed(speed: Double): String = "${(speed * 10).roundToInt() / 10.0} m/s"

    fun windDirection(degrees: Double): String {
        val normalized = ((degrees % 360.0) + 360.0) % 360.0
        val index = ((normalized / 45.0).roundToInt()) % WIND_DIRECTIONS.size
        return WIND_DIRECTIONS[index]
    }

    fun formatVisibility(visibilityKm: Double): String = "${(visibilityKm * 10).roundToInt() / 10.0} km"

    /** 限行尾号：`3,8` 展示为 `3、8`。 */
    fun formatLimitNumber(value: String?): String {
        val text = value?.trim().orEmpty()
        if (text.isEmpty()) return "—"
        if (',' !in text) return text
        return text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.joinToString("、")
    }

    fun aqiTone(aqi: Int): AqiTone = when {
        aqi <= 50 -> AqiTone.GOOD
        aqi <= 100 -> AqiTone.FAIR
        aqi <= 150 -> AqiTone.WARN
        else -> AqiTone.BAD
    }

    /** 预警颜色级别（按标题里的颜色词推断；识别不到时为 null）。 */
    fun alertColor(title: String): String? = listOf("红色", "橙色", "黄色", "蓝色").firstOrNull { it in title }
}

enum class AqiTone { GOOD, FAIR, WARN, BAD }
