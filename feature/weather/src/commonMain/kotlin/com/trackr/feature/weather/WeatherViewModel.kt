package com.trackr.feature.weather

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.trackr.core.data.repository.LocationRepository
import com.trackr.core.network.weather.CaiyunWeatherResponse
import com.trackr.core.network.weather.CityCatalog
import com.trackr.core.network.weather.WeatherApi
import com.trackr.feature.weather.WeatherLogic.toLocation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 天气页 ViewModel（对应参考项目 `public/app.js` 的状态与流程）。
 *
 * - 冷启动：读离线城市表 → 解析初始位置（`cityId` / 坐标 / 默认西安）→ 并行取天气 + 生活指数；
 * - 天气拿到后再请求限行（限行卡片的「今天」用天气接口的 `server_time + tzshift` 算）；
 * - 每次请求带序号，切换城市 / 刷新后旧响应直接丢弃，避免旧数据覆盖新选择；
 * - 已有内容时刷新失败只提示「更新失败」，首次加载失败显示整页错误态 + 重新加载；
 * - 「使用我的位置」走 [LocationRepository.bestFix]，先显示「我的位置」，再异步用 `locationName` 换成区县名。
 */
class WeatherViewModel(
    private val api: WeatherApi,
    private val cityCatalogRepository: CityCatalogRepository,
    private val locationRepository: LocationRepository? = null,
    private val args: WeatherArgs = WeatherArgs(),
) : ViewModel() {

    private val _uiState = MutableStateFlow(WeatherUiState())
    val uiState: StateFlow<WeatherUiState> = _uiState.asStateFlow()

    private var catalog: CityCatalog? = null
    private var requestSeq = 0
    private var messageSeq = 0L

    init {
        viewModelScope.launch {
            val loaded = loadCatalog()
            val location = WeatherLogic.resolveInitialLocation(loaded ?: CityCatalog.EMPTY, args)
            _uiState.update { it.copy(location = location) }
            if (loaded == null) {
                postMessage("本地城市数据加载失败，用默认位置展示")
            }
            loadWeather(resetContent = true)
            if (location.needsLabel) {
                resolveLocationName(location)
            }
        }
    }

    fun onEvent(event: WeatherEvent) {
        when (event) {
            WeatherEvent.Back -> Unit
            WeatherEvent.Refresh -> loadWeather(resetContent = false)
            WeatherEvent.Retry -> loadWeather(resetContent = true)
            WeatherEvent.OpenCityPicker -> openCityPicker()
            WeatherEvent.CloseCityPicker -> _uiState.update { it.copy(cityPicker = null) }
            is WeatherEvent.CityQueryChanged -> updateCityQuery(event.query)
            is WeatherEvent.SelectCity -> selectCity(event.cityId)
            WeatherEvent.UseMyLocation -> useMyLocation()
            is WeatherEvent.DismissMessage -> _uiState.update { state ->
                if (state.message?.id == event.id) state.copy(message = null) else state
            }
        }
    }

    private suspend fun loadCatalog(): CityCatalog? {
        catalog?.let { return it }
        return try {
            cityCatalogRepository.get().also { catalog = it }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            null
        }
    }

    private fun openCityPicker() {
        viewModelScope.launch {
            val loaded = loadCatalog()
            if (loaded == null) {
                postMessage("本地城市数据加载失败，请稍后重试")
                return@launch
            }
            _uiState.update { it.copy(cityPicker = CityPickerUi()) }
            publishCityPicker(query = "", loaded = loaded, loading = false, failed = false)
        }
    }

    private fun updateCityQuery(query: String) {
        val loaded = catalog
        if (_uiState.value.cityPicker == null) return
        if (loaded == null) {
            _uiState.update { it.copy(cityPicker = it.cityPicker?.copy(query = query)) }
            return
        }
        _uiState.update { it.copy(cityPicker = it.cityPicker?.copy(query = query)) }
        publishCityPicker(query = query, loaded = loaded, loading = false, failed = false)
    }

    private fun publishCityPicker(query: String, loaded: CityCatalog, loading: Boolean, failed: Boolean) {
        _uiState.update { state ->
            val current = state.cityPicker ?: return@update state
            state.copy(
                cityPicker = current.copy(
                    query = query,
                    results = loaded.search(query),
                    totalCities = loaded.cities.size,
                    loading = loading,
                    failed = failed,
                    selectedCityId = WeatherLogic.selectedCityId(loaded, state.location),
                )
            )
        }
    }

    private fun selectCity(cityId: String) {
        val loaded = catalog ?: return
        val city = loaded.byId(cityId) ?: return
        _uiState.update { it.copy(location = city.toLocation(), cityPicker = null) }
        loadWeather(resetContent = true)
    }

    private fun useMyLocation() {
        if (_uiState.value.locating) return
        _uiState.update { it.copy(cityPicker = null, locating = true) }
        viewModelScope.launch {
            val fix = try {
                locationRepository?.bestFix(forceFresh = true)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                null
            }
            if (fix == null) {
                _uiState.update { it.copy(locating = false) }
                postMessage("定位不可用，请选择城市或检查定位权限")
                return@launch
            }
            val location = WeatherLocation(
                id = "current",
                name = WeatherLogic.MY_LOCATION_NAME,
                longitude = fix.lng,
                latitude = fix.lat,
                needsLabel = true,
            )
            _uiState.update { it.copy(location = location, locating = false) }
            loadWeather(resetContent = true)
            resolveLocationName(location)
        }
    }

    private fun loadWeather(resetContent: Boolean) {
        val location = _uiState.value.location ?: return
        val seq = ++requestSeq
        _uiState.update { state ->
            val previous = state.content
            state.copy(
                content = if (resetContent || previous !is WeatherContentState.Content) {
                    WeatherContentState.Loading
                } else {
                    // 刷新期间保留旧天气内容，但不沿用旧限行，避免旧城市/旧日期的限行冒充新结果。
                    previous.copy(vehicleLimit = null)
                },
                refreshing = true,
            )
        }
        viewModelScope.launch {
            val report = try {
                api.report(location.longitude, location.latitude)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (seq != requestSeq) return@launch
                val message = WeatherLogic.weatherErrorMessage(error)
                _uiState.update { state ->
                    if (state.content is WeatherContentState.Content) {
                        state.copy(refreshing = false)
                    } else {
                        state.copy(content = WeatherContentState.Error(message), refreshing = false)
                    }
                }
                if (_uiState.value.content is WeatherContentState.Content) {
                    postMessage("更新失败：$message")
                }
                return@launch
            }
            if (seq != requestSeq) return@launch
            _uiState.update { state ->
                state.copy(
                    content = WeatherContentState.Content(
                        report = WeatherLogic.mapReport(report),
                        vehicleLimit = null,
                    ),
                    refreshing = false,
                )
            }
            requestVehicleLimit(seq, location, report.weather)
        }
    }

    private fun requestVehicleLimit(seq: Int, location: WeatherLocation, weather: CaiyunWeatherResponse) {
        viewModelScope.launch {
            val payload = try {
                api.vehicleLimit(location.longitude, location.latitude)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                null
            }
            if (seq != requestSeq || payload == null) return@launch
            val limit = WeatherLogic.buildVehicleLimitUi(
                payload = payload,
                fallbackCityName = location.name,
                todayKey = WeatherLogic.todayKeyOf(weather),
            )
            _uiState.update { state ->
                val content = state.content as? WeatherContentState.Content ?: return@update state
                state.copy(content = content.copy(vehicleLimit = limit))
            }
        }
    }

    private fun resolveLocationName(location: WeatherLocation) {
        viewModelScope.launch {
            val resolved = try {
                api.locationName(location.longitude, location.latitude)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                null
            }
            val address = resolved?.address?.trim().orEmpty()
            if (address.isEmpty()) return@launch
            _uiState.update { state ->
                if (!WeatherLogic.isSameLocation(state.location, location)) return@update state
                state.copy(location = state.location?.copy(name = address, needsLabel = false))
            }
        }
    }

    private fun postMessage(text: String) {
        val message = WeatherMessage(++messageSeq, text)
        _uiState.update { it.copy(message = message) }
    }
}
