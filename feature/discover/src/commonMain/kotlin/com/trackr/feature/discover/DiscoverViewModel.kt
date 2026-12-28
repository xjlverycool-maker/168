package com.trackr.feature.discover

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.trackr.core.data.repository.CityCatalogRepository
import com.trackr.core.data.repository.DiscoverRepository
import com.trackr.core.data.repository.LocationPrivacyRepository
import com.trackr.core.data.repository.LocationRepository
import com.trackr.core.data.repository.SettingsRepository
import com.trackr.core.data.repository.WeatherPlace
import com.trackr.core.data.repository.WeatherPlaceKind
import com.trackr.core.data.repository.WeatherPlaceRepository
import com.trackr.core.domain.discovery.GetDiscoveryFeedUseCase
import com.trackr.core.domain.privacy.LocationPrivacyState
import com.trackr.core.domain.privacy.LocationPurpose
import com.trackr.core.domain.privacy.LocationSanitizer
import com.trackr.core.domain.privacy.NearbyLocateMode
import com.trackr.core.model.DiscoverFeed
import com.trackr.core.network.discover.DiscoverException
import com.trackr.core.network.weather.CityCatalog
import com.trackr.core.network.weather.WeatherApi
import com.trackr.core.network.weather.WeatherCity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
sealed interface DiscoverFeedUiState {
    /** 正在解析城市或首次加载信息流。 */
    data object Loading : DiscoverFeedUiState

    /** 当前定位/城市无法回查到真实城市 ID；底部页签仍可点击，页内引导选择城市。 */
    data class UnsupportedCity(
        val message: String = DiscoverViewModel.UNSUPPORTED_CITY_MESSAGE,
    ) : DiscoverFeedUiState

    /** 未配置支持发现页的本地规则：展示规则扩展功能引导空态。 */
    data class NotConfigured(
        val message: String = DiscoverViewModel.NOT_CONFIGURED_MESSAGE,
    ) : DiscoverFeedUiState

    /** 接口成功但没有热点、热搜和天气数据。 */
    data object Empty : DiscoverFeedUiState

    /** 网络/接口/解析失败，只在发现页内部展示重试。 */
    data class Error(val message: String) : DiscoverFeedUiState

    @Immutable
    data class Content(val feed: DiscoverFeed) : DiscoverFeedUiState
}

@Immutable
data class DiscoverUiState(
    val city: WeatherCity? = null,
    val feed: DiscoverFeedUiState = DiscoverFeedUiState.Loading,
    val isRefreshing: Boolean = false,
    val isLocating: Boolean = false,
    val isCityPickerOpen: Boolean = false,
    val cityQuery: String = "",
    val cityResults: List<WeatherCity> = emptyList(),
    /** 模块筛选胶囊（仅多类模块城市生效；换城市自动回到「全部」） */
    val selectedFilter: DiscoverModuleFilter = DiscoverModuleFilter.ALL,
    /** 已点赞的段子 key（见 [memeLikeKey]） */
    val likedMemeIds: Set<String> = emptySet(),
)

/** 一次性 UI 副作用：剪贴板复制 + Snackbar 提示，由路由入口统一消费 */
sealed interface DiscoverSideEffect {
    data class CopyText(val text: String, val message: String) : DiscoverSideEffect
}

sealed interface DiscoverEvent {
    data object Refresh : DiscoverEvent
    data object Retry : DiscoverEvent
    data object OpenCityPicker : DiscoverEvent
    data object DismissCityPicker : DiscoverEvent
    data class CityQueryChanged(val query: String) : DiscoverEvent
    data class SelectCity(val cityId: String) : DiscoverEvent
    data object UseDeviceLocation : DiscoverEvent
    data class SelectFilter(val filter: DiscoverModuleFilter) : DiscoverEvent
    data class ToggleMemeLike(val memeId: String) : DiscoverEvent
    data class CopyText(val text: String, val label: String) : DiscoverEvent
    data object OpenDataSource : DiscoverEvent
}

/**
 * 「发现」页独立状态机：
 * - 与天气页共享最近位置（WeatherPlaceRepository），也兼容冷启动直接点发现：回退当前公交城市；
 * - WeatherCity.id 是唯一允许发给发现接口的城市 ID；GPS/自定义坐标先逆地理再回查 494 城目录；
 * - 发现接口异常只写入本 ViewModel 的 feed 状态，不读取/修改天气主页面状态；
 * - 定位隐私门控：仅「已同意第三方定位 + AUTO」允许触发 `bestFix`；拒绝同意 / MANUAL / OFF 时
 *   不读取设备定位、不逆地理，并自动清除残留的 DEVICE_LOCATION 地点项（隔离其信息流）。
 */
class DiscoverViewModel(
    private val discoverRepository: DiscoverRepository,
    private val weatherApi: WeatherApi,
    private val cityCatalogRepository: CityCatalogRepository,
    private val settings: SettingsRepository,
    private val placeRepository: WeatherPlaceRepository,
    private val locationRepository: LocationRepository? = null,
    private val locationSanitizer: LocationSanitizer? = null,
    private val locationPrivacyRepository: LocationPrivacyRepository? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DiscoverUiState())
    val uiState: StateFlow<DiscoverUiState> = _uiState.asStateFlow()

    private val _sideEffects = MutableSharedFlow<DiscoverSideEffect>(extraBufferCapacity = 8)
    val sideEffects: SharedFlow<DiscoverSideEffect> = _sideEffects.asSharedFlow()

    private val getDiscoveryFeed = GetDiscoveryFeedUseCase(discoverRepository)
    private var catalog: CityCatalog? = null
    private var feedJob: Job? = null
    private var requestSeq = 0
    private var activeSourceKey: String? = null
    private var bound = false

    /** 是否因定位隐私限制清除了残留 DEVICE_LOCATION：为 true 时不回落到公交城市，保持「请选择城市」隔离态 */
    private var devicePlaceClearedByPrivacy = false

    /** 位置隐私状态流：未接入隐私仓库（测试 / 预览）时发射 null，表示不做设备定位门控 */
    private val privacyState: Flow<LocationPrivacyState?> =
        locationPrivacyRepository?.state?.map<LocationPrivacyState, LocationPrivacyState?> { it } ?: flowOf(null)

    init {
        viewModelScope.launch {
            val loaded = loadCatalog()
            if (loaded == null) {
                _uiState.value = DiscoverUiState(feed = DiscoverFeedUiState.Error("本地城市数据加载失败，请稍后重试"))
                return@launch
            }
            observePlace(loaded)
        }
    }

    fun onEvent(event: DiscoverEvent) {
        when (event) {
            DiscoverEvent.Refresh -> refresh(force = true)
            DiscoverEvent.Retry -> retry()
            DiscoverEvent.OpenCityPicker -> openCityPicker()
            DiscoverEvent.DismissCityPicker -> _uiState.update { it.copy(isCityPickerOpen = false) }
            is DiscoverEvent.CityQueryChanged -> updateCityQuery(event.query)
            is DiscoverEvent.SelectCity -> selectCity(event.cityId)
            DiscoverEvent.UseDeviceLocation -> useDeviceLocation()

            is DiscoverEvent.SelectFilter -> {
                val content = _uiState.value.feed as? DiscoverFeedUiState.Content ?: return
                val available = availableModuleFilters(content.feed)
                if (available.isEmpty() || event.filter in available) {
                    _uiState.update { it.copy(selectedFilter = event.filter) }
                }
            }

            is DiscoverEvent.ToggleMemeLike -> {
                _uiState.update { state ->
                    val liked = state.likedMemeIds
                    state.copy(
                        likedMemeIds = if (event.memeId in liked) liked - event.memeId else liked + event.memeId
                    )
                }
            }

            is DiscoverEvent.CopyText -> {
                val text = event.text.trim()
                if (text.isNotEmpty()) {
                    _sideEffects.tryEmit(
                        DiscoverSideEffect.CopyText(text = text, message = "已复制${event.label}")
                    )
                }
            }

            DiscoverEvent.OpenDataSource -> Unit
        }
    }

    private suspend fun loadCatalog(): CityCatalog? {
        catalog?.let { return it }
        return try {
            cityCatalogRepository.get().also { catalog = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            null
        }
    }

    private suspend fun observePlace(loaded: CityCatalog) {
        bound = true
        combine(
            placeRepository.selected,
            settings.selectedCity,
            privacyState,
        ) { place, transit, privacy -> Triple(place, transit, privacy) }
            .collectLatest { (place, transitCity, privacy) ->
                val allowed = isDeviceLocationAllowed(privacy)
                if (allowed) devicePlaceClearedByPrivacy = false
                if (place != null && place.kind == WeatherPlaceKind.DEVICE_LOCATION && !allowed) {
                    // 拒绝第三方定位同意 / 切到 MANUAL / OFF：自动清除残留的设备定位地点并隔离其信息流
                    placeRepository.forgetDeviceLocation()
                    devicePlaceClearedByPrivacy = true
                    if (activeSourceKey?.startsWith(DEVICE_SOURCE_PREFIX) == true) {
                        cancelFeed()
                        activeSourceKey = null
                    }
                    _uiState.update {
                        it.copy(
                            city = null,
                            feed = DiscoverFeedUiState.UnsupportedCity(LOCATION_DISABLED_MESSAGE),
                            isRefreshing = false,
                            isLocating = false,
                        )
                    }
                    // forgetDeviceLocation 会触发 combine 再次发射（place = null），由下方分支保持隔离态
                    return@collectLatest
                }
                if (place != null) {
                    devicePlaceClearedByPrivacy = false
                    applyPlace(place, loaded)
                } else {
                    val fallback = if (devicePlaceClearedByPrivacy) {
                        null
                    } else {
                        DiscoverCityResolver.fromTransitCity(loaded, transitCity)
                    }
                    if (fallback != null) {
                        applyCity(fallback, loaded, sourceKey = "city:${fallback.id}")
                    } else {
                        activeSourceKey = "fallback:${transitCity.cityName}"
                        cancelFeed()
                        _uiState.update {
                            it.copy(
                                city = null,
                                feed = DiscoverFeedUiState.UnsupportedCity(
                                    if (devicePlaceClearedByPrivacy) LOCATION_DISABLED_MESSAGE else UNSUPPORTED_CITY_MESSAGE,
                                ),
                                isRefreshing = false,
                                isLocating = false,
                            )
                        }
                    }
                }
            }
    }

    private suspend fun applyPlace(place: WeatherPlace, loaded: CityCatalog) {
        when (place.kind) {
            WeatherPlaceKind.CATALOG_CITY -> {
                val city = loaded.byId(place.cityId)
                if (city == null) {
                    activeSourceKey = "missing-city:${place.cityId}"
                    cancelFeed()
                    _uiState.update {
                        it.copy(city = null, feed = DiscoverFeedUiState.UnsupportedCity(), isRefreshing = false, isLocating = false)
                    }
                } else {
                    applyCity(city, loaded, sourceKey = "city:${city.id}")
                }
            }
            WeatherPlaceKind.DEVICE_LOCATION -> resolveDevicePlace(place, loaded)
        }
    }

    private suspend fun resolveDevicePlace(place: WeatherPlace, loaded: CityCatalog) {
        val key = "device:${place.longitude}:${place.latitude}"
        if (activeSourceKey == key && _uiState.value.feed !is DiscoverFeedUiState.Error) {
            _uiState.update { it.copy(isLocating = false) }
            return
        }
        activeSourceKey = key
        cancelFeed()
        _uiState.update {
            it.copy(city = null, feed = DiscoverFeedUiState.Loading, isRefreshing = false, isLocating = true, isCityPickerOpen = false)
        }
        // 关闭定位 / 未同意：不把设备坐标发往第三方，引导手动选城市
        if (!isDeviceLocationAllowed()) {
            _uiState.update {
                it.copy(city = null, feed = DiscoverFeedUiState.UnsupportedCity(LOCATION_DISABLED_MESSAGE), isLocating = false)
            }
            return
        }
        // 设备坐标按隐私档位脱敏后再发往逆地理接口（默认 3 位小数格网）
        val outbound = locationSanitizer?.sanitize(place.latitude, place.longitude, LocationPurpose.LOCATION_LABEL)
        val resolved = try {
            weatherApi.locationName(outbound?.lng ?: place.longitude, outbound?.lat ?: place.latitude)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            null
        }
        // 逆地理返回后用户可能又选了城市：只接受仍指向这次坐标的结果
        if (activeSourceKey != key) return
        val city = if (resolved == null) null else DiscoverCityResolver.fromReverseGeocode(
            catalog = loaded,
            cityName = resolved.cityName,
            address = resolved.address,
            longitude = place.longitude,
            latitude = place.latitude,
        )
        if (city == null) {
            _uiState.update {
                it.copy(city = null, feed = DiscoverFeedUiState.UnsupportedCity(), isLocating = false)
            }
            return
        }
        _uiState.update { it.copy(city = city, isLocating = false, selectedFilter = DiscoverModuleFilter.ALL) }
        loadFeed(city, force = false, loaded)
    }

    private fun applyCity(city: WeatherCity, loaded: CityCatalog, sourceKey: String) {
        if (activeSourceKey == sourceKey && (_uiState.value.feed is DiscoverFeedUiState.Content || _uiState.value.feed is DiscoverFeedUiState.Loading)) {
            _uiState.update { it.copy(isLocating = false) }
            return
        }
        activeSourceKey = sourceKey
        _uiState.update {
            it.copy(
                city = city,
                isLocating = false,
                isRefreshing = false,
                isCityPickerOpen = false,
                cityQuery = "",
                cityResults = emptyList(),
                selectedFilter = DiscoverModuleFilter.ALL,
            )
        }
        loadFeed(city, force = false, loaded)
    }

    private fun loadFeed(city: WeatherCity, force: Boolean, loaded: CityCatalog) {
        feedJob?.cancel()
        val seq = ++requestSeq
        val existing = _uiState.value.feed
        _uiState.update {
            it.copy(
                city = city,
                feed = if (force && existing is DiscoverFeedUiState.Content) existing else DiscoverFeedUiState.Loading,
                isRefreshing = true,
            )
        }
        feedJob = viewModelScope.launch {
            val result = getDiscoveryFeed(city.id, city.name, forceRefresh = force)
            if (seq != requestSeq || _uiState.value.city?.id != city.id) return@launch
            result.fold(
                onSuccess = { feed ->
                    val available = availableModuleFilters(feed)
                    _uiState.update { state ->
                        state.copy(
                            feed = if (feed.isEmpty) DiscoverFeedUiState.Empty else DiscoverFeedUiState.Content(feed),
                            isRefreshing = false,
                            selectedFilter = state.selectedFilter.takeIf { it in available } ?: DiscoverModuleFilter.ALL,
                        )
                    }
                },
                onFailure = { error ->
                    val feed = if (error is DiscoverException.NotConfigured) {
                        DiscoverFeedUiState.NotConfigured(error.message ?: NOT_CONFIGURED_MESSAGE)
                    } else {
                        DiscoverFeedUiState.Error(errorMessage(error))
                    }
                    _uiState.update { it.copy(feed = feed, isRefreshing = false) }
                },
            )
        }
    }

    private fun refresh(force: Boolean) {
        val state = _uiState.value
        val city = state.city ?: return
        val loaded = catalog ?: return
        loadFeed(city, force = force, loaded)
    }

    private fun retry() {
        val state = _uiState.value
        val city = state.city
        val loaded = catalog
        if (city != null && loaded != null) {
            loadFeed(city, force = true, loaded)
            return
        }
        if (loaded == null && !bound) {
            viewModelScope.launch {
                val reloaded = loadCatalog()
                if (reloaded == null) {
                    _uiState.update { it.copy(feed = DiscoverFeedUiState.Error("本地城市数据加载失败，请稍后重试")) }
                } else {
                    observePlace(reloaded)
                }
            }
        }
    }

    private fun openCityPicker() {
        val loaded = catalog ?: return
        _uiState.update {
            it.copy(
                isCityPickerOpen = true,
                cityQuery = "",
                cityResults = loaded.search(""),
            )
        }
    }

    private fun updateCityQuery(query: String) {
        val loaded = catalog ?: return
        _uiState.update {
            it.copy(cityQuery = query, cityResults = loaded.search(query))
        }
    }

    private fun selectCity(cityId: String) {
        val loaded = catalog ?: return
        val city = loaded.byId(cityId) ?: return
        _uiState.update { it.copy(isCityPickerOpen = false, cityQuery = "", cityResults = emptyList()) }
        placeRepository.remember(city.asCatalogPlace())
    }

    private fun useDeviceLocation() {
        if (_uiState.value.isLocating) return
        if (!isDeviceLocationAllowed()) {
            _uiState.update { it.copy(isLocating = false, feed = DiscoverFeedUiState.UnsupportedCity(LOCATION_DISABLED_MESSAGE)) }
            return
        }
        val location = locationRepository ?: return
        viewModelScope.launch {
            val fix = try {
                location.bestFix(forceFresh = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                null
            }
            // 取定位期间隐私状态可能已切换（拒绝同意 / MANUAL / OFF）：丢弃结果，不记住也不逆地理
            if (!isDeviceLocationAllowed()) {
                _uiState.update {
                    it.copy(isLocating = false, city = null, feed = DiscoverFeedUiState.UnsupportedCity(LOCATION_DISABLED_MESSAGE))
                }
                return@launch
            }
            if (fix == null) {
                _uiState.update { it.copy(isLocating = false, city = null, feed = DiscoverFeedUiState.UnsupportedCity()) }
                return@launch
            }
            _uiState.update { it.copy(isLocating = true, isCityPickerOpen = false) }
            placeRepository.remember(
                WeatherPlace(
                    kind = WeatherPlaceKind.DEVICE_LOCATION,
                    name = "我的位置",
                    longitude = fix.lng,
                    latitude = fix.lat,
                )
            )
        }
    }

    /**
     * 发现页取设备位置的准入：仅「已同意第三方定位 + AUTO」允许。
     * - 未接入隐私仓库（测试 / 预览）：放行；
     * - 未加载（DataStore 占位，consent = null，isLoaded = false）：保守拒绝；
     * - 拒绝同意 / MANUAL / OFF：不触发 [LocationRepository.bestFix]，也不再用残留设备坐标做逆地理。
     */
    private fun isDeviceLocationAllowed(
        privacy: LocationPrivacyState? = locationPrivacyRepository?.state?.value,
    ): Boolean {
        if (privacy == null) return true
        return privacy.consent == true && privacy.mode == NearbyLocateMode.AUTO
    }

    private fun cancelFeed() {
        feedJob?.cancel()
        feedJob = null
        requestSeq++
    }

    private fun errorMessage(error: Throwable): String = when (error) {
        is DiscoverException.Http -> "发现服务暂时不可用（HTTP ${error.status}）"
        is DiscoverException.Api -> error.message ?: "发现服务暂时不可用"
        is DiscoverException.InvalidResponse -> error.message ?: "发现页数据格式不正确"
        is DiscoverException.Network -> "网络异常，请检查网络后重试"
        is DiscoverException.InvalidCity -> UNSUPPORTED_CITY_MESSAGE
        else -> error.message?.takeIf { it.isNotBlank() } ?: "加载失败，请稍后重试"
    }

    companion object {
        const val UNSUPPORTED_CITY_MESSAGE: String = "当前定位城市暂不支持发现服务，请先选择具体城市"
        const val LOCATION_DISABLED_MESSAGE: String = "定位已关闭，请选择城市查看内容"
        const val NOT_CONFIGURED_MESSAGE: String = "发现页是本地规则的扩展功能，请先前往「我的 → 数据来源」导入支持发现页的规则"
        private const val DEVICE_SOURCE_PREFIX = "device:"
    }
}
