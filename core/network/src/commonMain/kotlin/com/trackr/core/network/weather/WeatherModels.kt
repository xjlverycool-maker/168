package com.trackr.core.network.weather

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/** 生活指数 8 类字段，顺序与 H5 页面和服务端请求一致。 */
val LIFE_INDEX_FIELDS: List<String> = listOf(
    "SportIndex",
    "RoadConditionIndex",
    "UltravioletIndex",
    "DressingIndex",
    "ColdRiskIndex",
    "TravelIndex",
    "AnglingIndex",
    "CarWashingIndex",
)

/** 天气接口的 JSON 配置：容忍上游新增字段、字段类型宽松、null 回落默认值。 */
val WeatherJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
}

@Serializable
data class WeatherReport(
    val weather: CaiyunWeatherResponse,
    val lifeIndices: CaiyunLifeIndexResponse,
)

@Serializable
data class CaiyunWeatherResponse(
    val status: String = "",
    @SerialName("api_version") val apiVersion: String = "",
    @SerialName("api_status") val apiStatus: String = "",
    val lang: String = "",
    val unit: String = "",
    val tzshift: Int = 0,
    val timezone: String = "Asia/Shanghai",
    @SerialName("server_time") val serverTime: Long = 0,
    val location: List<Double> = emptyList(),
    val result: WeatherResult = WeatherResult(),
)

@Serializable
data class WeatherResult(
    val alert: WeatherAlertBlock = WeatherAlertBlock(),
    val realtime: RealtimeWeather = RealtimeWeather(),
    val minutely: MinutelyWeather = MinutelyWeather(),
    val hourly: HourlyWeather = HourlyWeather(),
    val daily: DailyWeather = DailyWeather(),
    val primary: Int = 0,
    @SerialName("forecast_keypoint") val forecastKeypoint: String = "",
)

/**
 * 分钟级降水短临预报（彩云 v2.5 `result.minutely`）：
 * - [description]：短临摘要（如「未来两小时不会下雨」）；
 * - [precipitation2h]：未来 2 小时降水强度序列（每 [interval] 分钟一个点，单位 mm/h）；
 * - [precipitation] / [probability]：近 1 小时逐分钟降水与降水概率（部分响应缺失）。
 */
@Serializable
data class MinutelyWeather(
    val datasource: String = "",
    val description: String = "",
    @SerialName("precipitation_2h") val precipitation2h: List<Double> = emptyList(),
    val precipitation: List<Double> = emptyList(),
    val probability: List<Double> = emptyList(),
    val interval: Int = 0,
)

@Serializable
data class Wind(
    val speed: Double = 0.0,
    val direction: Double = 0.0,
)

@Serializable
data class IndexDesc(
    val index: Int = 0,
    val desc: String = "",
)

@Serializable
data class AqiPair(
    val chn: Int = 0,
    val usa: Int = 0,
)

@Serializable
data class AqiDescription(
    val chn: String = "",
    val usa: String = "",
)

@Serializable
data class AirQuality(
    val pm25: Double = 0.0,
    val pm10: Double = 0.0,
    val o3: Double = 0.0,
    val so2: Double = 0.0,
    val no2: Double = 0.0,
    val co: Double = 0.0,
    val obs_time: Long = 0,
    val aqi: AqiPair = AqiPair(),
    val description: AqiDescription = AqiDescription(),
)

@Serializable
data class RealtimeWeather(
    val status: String = "",
    val temperature: Double = 0.0,
    val humidity: Double = 0.0,
    val cloudrate: Double = 0.0,
    val skycon: String = "",
    val visibility: Double = 0.0,
    val dswrf: Double = 0.0,
    val wind: Wind = Wind(),
    val pressure: Double = 0.0,
    @SerialName("apparent_temperature") val apparentTemperature: Double = 0.0,
    @SerialName("air_quality") val airQuality: AirQuality = AirQuality(),
    @SerialName("life_index") val lifeIndex: RealtimeLifeIndex = RealtimeLifeIndex(),
)

@Serializable
data class RealtimeLifeIndex(
    val ultraviolet: IndexDesc = IndexDesc(),
    val comfort: IndexDesc = IndexDesc(),
)

@Serializable
data class WeatherAlert(
    val province: String = "",
    val status: String = "",
    val code: String = "",
    val description: String = "",
    val regionId: String = "",
    val county: String = "",
    val pubtimestamp: Long = 0,
    val latlon: List<Double> = emptyList(),
    val city: String = "",
    val alertId: String = "",
    val title: String = "",
    val adcode: String = "",
    val source: String = "",
    val location: String = "",
    @SerialName("request_status") val requestStatus: String = "",
)

@Serializable
data class WeatherAlertBlock(
    val status: String = "",
    val content: List<WeatherAlert> = emptyList(),
)

@Serializable
data class TimePoint<T>(
    val datetime: String = "",
    val value: T? = null,
)

@Serializable
data class HourlyWeather(
    val status: String = "",
    val description: String = "",
    val precipitation: List<TimePoint<Double>> = emptyList(),
    val temperature: List<TimePoint<Double>> = emptyList(),
    val humidity: List<TimePoint<Double>> = emptyList(),
    val skycon: List<TimePoint<String>> = emptyList(),
    val visibility: List<TimePoint<Double>> = emptyList(),
    val wind: List<HourlyWind> = emptyList(),
    /** 逐小时降水概率（0..1 或百分数，部分上游响应缺失） */
    val probability: List<TimePoint<Double>> = emptyList(),
)

@Serializable
data class HourlyWind(
    val datetime: String = "",
    val speed: Double = 0.0,
    val direction: Double = 0.0,
)

@Serializable
data class DailyRange(
    val date: String = "",
    val max: Double = 0.0,
    val min: Double = 0.0,
    val avg: Double = 0.0,
)

@Serializable
data class DailySkycon(
    val date: String = "",
    val value: String = "",
)

@Serializable
data class DailyLifeIndexValue(
    val date: String = "",
    val index: String = "",
    val desc: String = "",
)

@Serializable
data class DailyLifeIndex(
    val ultraviolet: List<DailyLifeIndexValue> = emptyList(),
    val carWashing: List<DailyLifeIndexValue> = emptyList(),
    val dressing: List<DailyLifeIndexValue> = emptyList(),
    val comfort: List<DailyLifeIndexValue> = emptyList(),
    val coldRisk: List<DailyLifeIndexValue> = emptyList(),
)

@Serializable
data class AstroTime(
    val time: String = "",
)

@Serializable
data class DailyAstro(
    val date: String = "",
    val sunrise: AstroTime = AstroTime(),
    val sunset: AstroTime = AstroTime(),
)

@Serializable
data class DailyWeather(
    val status: String = "",
    val astro: List<DailyAstro> = emptyList(),
    val precipitation: List<DailyRange> = emptyList(),
    val temperature: List<DailyRange> = emptyList(),
    val humidity: List<DailyRange> = emptyList(),
    val cloudrate: List<DailyRange> = emptyList(),
    val pressure: List<DailyRange> = emptyList(),
    val visibility: List<DailyRange> = emptyList(),
    val skycon: List<DailySkycon> = emptyList(),
    @SerialName("life_index") val lifeIndex: DailyLifeIndex = DailyLifeIndex(),
)

@Serializable
data class LifeIndexEntry(
    val datetime: String = "",
    val level: Int = 0,
    val desc: String = "",
    val detail: String = "",
)

@Serializable
data class LifeIndexMeta(
    @SerialName("created_at") val createdAt: Long = 0,
)

@Serializable
data class LifeIndexResult(
    val SportIndex: List<LifeIndexEntry> = emptyList(),
    val RoadConditionIndex: List<LifeIndexEntry> = emptyList(),
    val UltravioletIndex: List<LifeIndexEntry> = emptyList(),
    val DressingIndex: List<LifeIndexEntry> = emptyList(),
    val ColdRiskIndex: List<LifeIndexEntry> = emptyList(),
    val TravelIndex: List<LifeIndexEntry> = emptyList(),
    val AnglingIndex: List<LifeIndexEntry> = emptyList(),
    val CarWashingIndex: List<LifeIndexEntry> = emptyList(),
    val meta: LifeIndexMeta = LifeIndexMeta(),
) {
    /** 按 [LIFE_INDEX_FIELDS] 的顺序取某类生活指数；未知字段返回空表。 */
    fun entriesOf(field: String): List<LifeIndexEntry> = when (field) {
        "SportIndex" -> SportIndex
        "RoadConditionIndex" -> RoadConditionIndex
        "UltravioletIndex" -> UltravioletIndex
        "DressingIndex" -> DressingIndex
        "ColdRiskIndex" -> ColdRiskIndex
        "TravelIndex" -> TravelIndex
        "AnglingIndex" -> AnglingIndex
        "CarWashingIndex" -> CarWashingIndex
        else -> emptyList()
    }
}

@Serializable
data class CaiyunLifeIndexResponse(
    val status: String = "",
    val result: LifeIndexResult = LifeIndexResult(),
)

@Serializable
data class VehicleLimitRule(
    val limitType: JsonElement? = null,
    val limitArea: String = "",
    val limitTime: String = "",
    val limitRule: String = "",
    val limitNumber: String = "",
)

@Serializable
data class VehicleLimitDay(
    val cityName: String = "",
    val date: String = "",
    val limits: List<VehicleLimitRule> = emptyList(),
)

@Serializable
data class CaiyunVehicleLimitResponse(
    val status: String = "",
    val result: List<VehicleLimitDay> = emptyList(),
)

@Serializable
data class CaiyunCoord2TextResponse(
    val status: String = "",
    val address: String = "",
)

/** 只读地理编码候选区县（Starplucker `/v3/geo/geocode` 的 `items[]` 或 `/v3/geo/reverse` 的单条结果）。 */
@Serializable
data class GeoPlace(
    val name: String = "",
    val address: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
) {
    /** 是否带有可用于天气请求的合法坐标（正向候选必须有；逆向只有地名） */
    val hasCoordinates: Boolean
        get() {
            val lat = latitude ?: return false
            val lng = longitude ?: return false
            return lat.isFinite() && lng.isFinite() && lat in -90.0..90.0 && lng in -180.0..180.0
        }
}

@Serializable
internal data class GeoCodeResponse(
    val items: List<GeoCodeItem> = emptyList(),
)

@Serializable
internal data class GeoCodeItem(
    val name: String = "",
    val address: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
)

@Serializable
internal data class GeoReverseResponse(
    val name: String = "",
    val address: String = "",
)

/** 定位名称解析结果：高德优先，失败或未配置时回退彩云 coord2text。 */
data class ResolvedLocation(
    val address: String,
    val source: String,
    val fullAddress: String? = null,
    /** 逆地理返回的城市名（高德 addressComponent.city，直辖市区为空时取 province）；彩云回退通常没有 */
    val cityName: String? = null,
    val adcode: String? = null,
)

/** 高德坐标点（经度在前）。 */
data class AmapCoordinate(
    val longitude: Double,
    val latitude: Double,
)

/** 高德逆地理编码后用于展示的结果。 */
data class AmapRegeoResult(
    val address: String,
    val formattedAddress: String? = null,
    val cityName: String? = null,
    val adcode: String? = null,
)

/** 天气功能对上游失败的分类，界面据此给出可读提示。 */
sealed class WeatherException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Configuration(message: String) : WeatherException(message)

    class Http(val status: Int, val body: String = "", message: String = "天气服务请求失败（HTTP $status）") :
        WeatherException(message)

    class Api(val status: String, message: String = "天气服务返回失败：$status") : WeatherException(message)

    class InvalidResponse(message: String = "天气服务返回了无法识别的数据") : WeatherException(message)

    class Network(cause: Throwable) : WeatherException("网络异常，请检查网络后重试", cause)
}
