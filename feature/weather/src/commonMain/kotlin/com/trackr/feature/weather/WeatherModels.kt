package com.trackr.feature.weather

import androidx.compose.runtime.Immutable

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
 * @param id 城市 id（[com.trackr.core.network.weather.WeatherCity.id]）、`custom`（自定义坐标）
 *   或 `current`（我的位置）/ `fallback-xian`
 * @param needsLabel 坐标没有现成名字：先用「我的位置」/「自定义位置」占位，再异步解析区县名
 */
@Immutable
data class WeatherLocation(
    val id: String,
    val name: String,
    val longitude: Double,
    val latitude: Double,
    val needsLabel: Boolean = false,
) {
    val isCustomCoordinate: Boolean get() = id == "custom" || id == "current"
}
