package com.trackr.feature.weather

import com.trackr.core.network.weather.AqiTone
import com.trackr.core.network.weather.WeatherCity

/** 进入天气页时带的初始位置参数（对应网页的 `?cityId=` 或 `?lng=&lat=&name=`）。 */
data class WeatherArgs(
    val cityId: String = "",
    val lng: Double? = null,
    val lat: Double? = null,
    val name: String = "",
)

/**
 * 当前展示的位置。
 *
 * @param id 城市 id（[WeatherCity.id]）、`custom`（自定义坐标）或 `current`（我的位置）/ `fallback-xian`
 * @param needsLabel 坐标没有现成名字：先用「我的位置」/「自定义位置」占位，再异步解析区县名
 */
data class WeatherLocation(
    val id: String,
    val name: String,
    val longitude: Double,
    val latitude: Double,
    val needsLabel: Boolean = false,
) {
    val isCustomCoordinate: Boolean get() = id == "custom" || id == "current"
}

/** 顶部当前天气。 */
data class CurrentWeatherUi(
    val icon: String,
    val condition: String,
    val temperature: Int,
    val feelsLike: Int,
    val keypoint: String,
    val humidity: String,
    val windSpeed: String,
    val windDirection: String,
    val aqi: Int,
    val aqiDescription: String,
    val aqiTone: AqiTone,
    val visibility: String,
    val updatedAt: String,
)

data class AlertUi(
    val title: String,
    val description: String,
    val sourceLine: String,
)

data class HourlyPointUi(
    val hourLabel: String,
    val isNow: Boolean,
    val dayLabel: String,
    val icon: String,
    val temperature: String,
    val rain: String?,
)

data class DailyPointUi(
    val dayLabel: String,
    val dateLabel: String,
    val icon: String,
    val condition: String,
    val low: String,
    val high: String,
    /** 温度条相对位置与宽度（0–100 的百分比，7 天共用同一温标）。 */
    val rangeLeft: Float,
    val rangeWidth: Float,
)

data class LifeIndexUi(
    val field: String,
    val label: String,
    val icon: String,
    val level: Int,
    val desc: String,
    val detail: String,
)

data class LifeIndicesUi(
    val dateLabel: String,
    val items: List<LifeIndexUi>,
)

data class VehicleLimitRuleUi(
    val limitNumber: String,
    val limitTime: String,
    val limitArea: String,
    val limitRule: String,
)

enum class VehicleEmptyReason { NO_TODAY_INFO, FREE_TODAY }

data class VehicleLimitUi(
    val cityName: String,
    val date: String,
    val rules: List<VehicleLimitRuleUi> = emptyList(),
    val emptyReason: VehicleEmptyReason? = null,
)

/** 一次完整天气响应映射后的展示数据（不含单独请求的限行）。 */
data class WeatherReportUi(
    val current: CurrentWeatherUi,
    val alerts: List<AlertUi>,
    val hourlyDescription: String,
    val hourly: List<HourlyPointUi>,
    val daily: List<DailyPointUi>,
    val life: LifeIndicesUi,
)

sealed interface WeatherContentState {
    data object Loading : WeatherContentState
    data class Error(val message: String) : WeatherContentState
    data class Content(
        val report: WeatherReportUi,
        val vehicleLimit: VehicleLimitUi?,
    ) : WeatherContentState
}

data class WeatherMessage(val id: Long, val text: String)

/** 城市选择弹层状态；为 null 表示弹层关着。 */
data class CityPickerUi(
    val query: String = "",
    val results: List<WeatherCity> = emptyList(),
    val totalCities: Int = 0,
    val loading: Boolean = false,
    val failed: Boolean = false,
    val selectedCityId: String? = null,
)

data class WeatherUiState(
    val location: WeatherLocation? = null,
    val content: WeatherContentState = WeatherContentState.Loading,
    /** 已有内容时再次刷新：保留页面内容，只转刷新按钮 / 顶部指示 */
    val refreshing: Boolean = false,
    val locating: Boolean = false,
    val cityPicker: CityPickerUi? = null,
    val message: WeatherMessage? = null,
)

sealed interface WeatherEvent {
    data object Back : WeatherEvent
    data object Refresh : WeatherEvent
    data object Retry : WeatherEvent
    data object OpenCityPicker : WeatherEvent
    data object CloseCityPicker : WeatherEvent
    data class CityQueryChanged(val query: String) : WeatherEvent
    data class SelectCity(val cityId: String) : WeatherEvent
    data object UseMyLocation : WeatherEvent
    data class DismissMessage(val id: Long) : WeatherEvent
}
