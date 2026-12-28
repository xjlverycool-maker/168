package com.trackr.core.data.repository

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class WeatherPlaceKind {
    /** 用户明确选择的离线城市目录条目；[WeatherPlace.cityId] 是真实城市 ID。 */
    CATALOG_CITY,

    /** 「我的位置」或自定义坐标；必须逆地理回查目录后才有可用的城市 ID。 */
    DEVICE_LOCATION,
}

/** 天气页与发现页共享的最近一次位置选择。 */
data class WeatherPlace(
    val kind: WeatherPlaceKind,
    val name: String,
    val longitude: Double = 0.0,
    val latitude: Double = 0.0,
    val cityId: String = "",
)

interface WeatherPlaceRepository {
    val selected: StateFlow<WeatherPlace?>
    fun remember(place: WeatherPlace)

    /**
     * 清除残留的设备定位选择（[WeatherPlaceKind.DEVICE_LOCATION]）。
     * 位置隐私拒绝同意 / 切到手动或关闭时由发现页调用；当前不是设备定位地点时保持不变。
     */
    fun forgetDeviceLocation()
}

/** 进程内共享；冷启动无值时发现页回退到当前公交城市对应的城市目录条目。 */
class InMemoryWeatherPlaceRepository : WeatherPlaceRepository {
    private val _selected = MutableStateFlow<WeatherPlace?>(null)
    override val selected: StateFlow<WeatherPlace?> = _selected.asStateFlow()

    override fun remember(place: WeatherPlace) {
        _selected.value = place
    }

    override fun forgetDeviceLocation() {
        if (_selected.value?.kind == WeatherPlaceKind.DEVICE_LOCATION) {
            _selected.value = null
        }
    }
}
