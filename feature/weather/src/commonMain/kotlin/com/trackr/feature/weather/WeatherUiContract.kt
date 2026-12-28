package com.trackr.feature.weather

import androidx.compose.runtime.Immutable
import com.trackr.core.domain.privacy.NearbyLocateMode
import com.trackr.core.network.weather.AqiTone
import com.trackr.core.network.weather.GeoPlace
import com.trackr.core.network.weather.WeatherCity
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/**
 * 天气页不可变状态树（UDF）：
 * - 主天气报告 [report] 与今日限行 [vehicleLimitState] 独立建模，限行失败不影响主天气渲染；
 * - 所有列表字段使用 [ImmutableList]，Compose 编译器可直接判定稳定，无需 compose_stability.conf；
 * - [syncableCity] 不为空表示当前选中位置命中离线城市目录，可一键同步到公交查询模块；
 * - [locateMode] / [isLocationEnabled] 反映附近站点定位模式，Hero 区标签可一键循环切换 自动/手动/关闭；
 * - [isHourlyExpanded] / [isDailyExpanded] 控制 120 小时 / 16 天列表的展开态（默认 24 小时 / 7 天）；
 * - [isOfflineCache] / [cacheUpdatedAtLabel] 描述当前报告的缓存新鲜度：30 分钟 ~ 24 小时的旧缓存先秒开并显示
 *   「缓存数据 · 更新于…」，后台刷新失败后变成「离线缓存 · 更新于…」，新鲜数据两者清零。
 */
@Immutable
data class WeatherUiState(
    val location: WeatherLocation = WeatherLogic.FALLBACK_XIAN_LOCATION,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val isLocating: Boolean = false,
    val errorMessage: String? = null,
    val report: WeatherReportUi? = null,
    val vehicleLimitState: VehicleLimitUiState = VehicleLimitUiState.Loading,
    val expandedLifeFields: Set<String> = emptySet(),
    val expandedAlertIndices: Set<Int> = emptySet(),
    val isHourlyExpanded: Boolean = false,
    val isDailyExpanded: Boolean = false,
    val locateMode: NearbyLocateMode = NearbyLocateMode.AUTO,
    val isLocationEnabled: Boolean = true,
    /** true 表示后台静默刷新失败 / 离线，当前报告来自 24 小时内的离线缓存 */
    val isOfflineCache: Boolean = false,
    /** 非空表示当前报告来自已过新鲜期的旧缓存，值为「更新于 …」的时间文案（配合 Hero 区角标） */
    val cacheUpdatedAtLabel: String? = null,
    val isCitySheetOpen: Boolean = false,
    val citySearchQuery: String = "",
    val filteredCities: ImmutableList<WeatherCity> = persistentListOf(),
    val hotCities: ImmutableList<WeatherCity> = persistentListOf(),
    val selectedCityId: String? = WeatherLogic.DEFAULT_CITY_ID,
    val syncableCity: WeatherCity? = null,
    /** 当前联动选中的生活指数日期（`yyyy-MM-dd`，与逐日预报行点击联动） */
    val selectedLifeDate: String? = null,
    /** 本地 494 城离线目录未命中时，Starplucker 正向地理编码返回的候选区县（最多 5 条） */
    val geoSearchResults: ImmutableList<GeoPlace> = persistentListOf(),
    /** 是否正在请求远程候选区县（防抖后、请求进行中） */
    val isGeoSearching: Boolean = false,
)

/** 今日限行独立子状态：接口失败或超时只影响限行卡片内部。 */
@Immutable
sealed interface VehicleLimitUiState {
    data object Loading : VehicleLimitUiState
    data class Loaded(val data: VehicleLimitUi) : VehicleLimitUiState
    data class Error(val message: String) : VehicleLimitUiState
}

@Immutable
data class WeatherReportUi(
    val current: CurrentWeatherUi,
    val alerts: ImmutableList<AlertUi> = persistentListOf(),
    /** 分钟级降水短临摘要；上游未返回时为 null（卡片整体隐藏） */
    val minutely: MinutelyRainUi? = null,
    val hourlyDescription: String = "",
    /** 昨天 · 今天 · 明天三日对比（上游返回 `begin = now - 86400` 时才包含昨天） */
    val threeDay: ImmutableList<ThreeDayPointUi> = persistentListOf(),
    /** 逐小时预报：最多 120 小时，界面默认展示前 24 小时并可一键展开 */
    val hourly: ImmutableList<HourlyPointUi> = persistentListOf(),
    /** 逐日预报：15~16 天（今天起），界面默认展示 7 天并可一键展开 */
    val daily: ImmutableList<DailyPointUi> = persistentListOf(),
    /** 当前选中的生活指数日期（默认今天；随逐日预报行点击联动切换） */
    val life: LifeIndicesUi = LifeIndicesUi(),
    /** 15 天逐日生活指数（`v1/lifeindex` 按 `yyyy-MM-dd` 分组，供日期联动切换） */
    val lifeDays: ImmutableList<LifeIndicesUi> = persistentListOf(),
)

@Immutable
data class CurrentWeatherUi(
    val skyconCode: String = "",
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
    val sunrise: String = "",
    val sunset: String = "",
)

@Immutable
data class AlertUi(
    val title: String,
    val description: String,
    val sourceLine: String,
    val colorLevel: String? = null,
)

/** 分钟级降水短临：摘要文案 + 未来 2 小时相对强度条（0..1）。 */
@Immutable
data class MinutelyRainUi(
    val description: String,
    val hasPrecipitation: Boolean,
    /** 2 小时内峰值降水强度（mm/h） */
    val peakIntensity: Double = 0.0,
    /** 未来 2 小时降水趋势条，每个元素为相对峰值归一化后的 0..1 */
    val bars: ImmutableList<Float> = persistentListOf(),
    /** 原始序列采样间隔（分钟） */
    val intervalMinutes: Int = 0,
)

@Immutable
data class HourlyPointUi(
    val hourLabel: String,
    val isNow: Boolean,
    val dayLabel: String,
    val skyconCode: String = "",
    val temperature: String,
    /** 数值温度（℃），用于逐小时温度折线 */
    val temperatureValue: Double = 0.0,
    /** 降水量文案，如 `0.4mm`；无降水为 null */
    val rain: String? = null,
    /** 降水概率（0..100），上游未给时为 null */
    val rainChance: Int? = null,
    val windSpeed: String = "",
    val windDirection: String = "",
)

@Immutable
data class DailyPointUi(
    val dayLabel: String,
    val dateLabel: String,
    val skyconCode: String = "",
    val condition: String,
    val low: String,
    val high: String,
    /** 数值最低温（℃） */
    val lowValue: Double = 0.0,
    /** 数值最高温（℃） */
    val highValue: Double = 0.0,
    val rangeLeft: Float,
    val rangeWidth: Float,
    val sunrise: String = "",
    val sunset: String = "",
    /** 该日日期键 `yyyy-MM-dd`，点击逐日行时用于联动生活指数 */
    val dateKey: String = "",
)

enum class ThreeDayRole { YESTERDAY, TODAY, TOMORROW }

/** 三日对比单日数据：突出与昨日的温度差及天气演变。 */
@Immutable
data class ThreeDayPointUi(
    val role: ThreeDayRole,
    val dayLabel: String,
    val dateLabel: String,
    val skyconCode: String = "",
    val condition: String,
    val low: String,
    val high: String,
    val lowValue: Double = 0.0,
    val highValue: Double = 0.0,
    /** 相对昨日最高温变化，如 `+2°` / `-1°`；昨日自身或无昨日数据时为 null */
    val highDelta: String? = null,
    /** 相对昨日最低温变化 */
    val lowDelta: String? = null,
    val rangeLeft: Float = 0f,
    val rangeWidth: Float = 0f,
)

@Immutable
data class LifeIndicesUi(
    val dateLabel: String = "",
    val items: ImmutableList<LifeIndexUi> = persistentListOf(),
    /** 该日日期键 `yyyy-MM-dd`，与预报日期 / 生活指数 entry.datetime 对齐 */
    val dateKey: String = "",
)

@Immutable
data class LifeIndexUi(
    val field: String,
    val label: String,
    val level: Int,
    val desc: String,
    val detail: String,
)

@Immutable
data class VehicleLimitUi(
    val cityName: String,
    val date: String,
    val rules: ImmutableList<VehicleLimitRuleUi> = persistentListOf(),
    val emptyReason: VehicleEmptyReason? = null,
)

@Immutable
data class VehicleLimitRuleUi(
    val limitNumber: String,
    val limitTime: String,
    val limitArea: String,
    val limitRule: String,
)

enum class VehicleEmptyReason {
    NO_TODAY_INFO,
    FREE_TODAY,
}

/** 一次性 UI 副作用：Snackbar 提示、同步城市到公交模块。 */
sealed interface WeatherSideEffect {
    data class ShowSnackbar(val message: String) : WeatherSideEffect
    data class SyncCityToBusModule(val city: WeatherCity) : WeatherSideEffect
}

sealed interface WeatherEvent {
    data object Back : WeatherEvent
    data object Refresh : WeatherEvent
    data object RetryVehicleLimit : WeatherEvent
    data object RequestCurrentLocation : WeatherEvent
    data object OpenCitySheet : WeatherEvent
    data object DismissCitySheet : WeatherEvent
    data object ToggleHourlyExpand : WeatherEvent
    data object ToggleDailyExpand : WeatherEvent
    data object CycleLocateMode : WeatherEvent
    data class UpdateCityQuery(val query: String) : WeatherEvent
    data class SelectCity(val city: WeatherCity) : WeatherEvent
    data class SelectGeoPlace(val place: GeoPlace) : WeatherEvent
    data class SelectLifeDate(val dateKey: String) : WeatherEvent
    data class ToggleLifeIndexExpand(val field: String) : WeatherEvent
    data class ToggleAlertExpand(val index: Int) : WeatherEvent
    data class SyncCityToBus(val city: WeatherCity) : WeatherEvent
}
