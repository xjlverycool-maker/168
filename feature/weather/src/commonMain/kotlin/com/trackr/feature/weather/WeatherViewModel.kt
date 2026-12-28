package com.trackr.feature.weather

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.trackr.core.data.repository.CityCatalogRepository
import com.trackr.core.data.repository.LocationPrivacyRepository
import com.trackr.core.data.repository.LocationRepository
import com.trackr.core.data.repository.SettingsRepository
import com.trackr.core.data.repository.WeatherPlace
import com.trackr.core.data.repository.WeatherPlaceKind
import com.trackr.core.data.repository.WeatherPlaceRepository
import com.trackr.core.domain.privacy.LocationPurpose
import com.trackr.core.domain.privacy.LocationSanitizer
import com.trackr.core.domain.privacy.NearbyLocateMode
import com.trackr.core.model.TransitCity
import com.trackr.core.network.weather.CachedWeatherRepository
import com.trackr.core.network.weather.CaiyunVehicleLimitResponse
import com.trackr.core.network.weather.CityCatalog
import com.trackr.core.network.weather.WeatherCity
import com.trackr.core.network.weather.WeatherReport
import com.trackr.core.network.weather.WeatherSnapshot
import com.trackr.feature.weather.WeatherLogic.toLocation
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 天气页 ViewModel：UDF 状态机。
 *
 * - 主天气报告经 [CachedWeatherRepository] 拉取：30 分钟内命中新鲜缓存；30 分钟 ~ 24 小时先返回旧缓存秒开
 *   （[WeatherUiState.cacheUpdatedAtLabel] 显示「更新于…」角标）并后台静默刷新，刷新成功后自动替换；
 *   离线时保留 ≤ 24 小时缓存并标记 [WeatherUiState.isOfflineCache]；
 * - 今日限行独立异步加载到 [WeatherUiState.vehicleLimitState]，失败/超时只在限行卡片内部降级，不阻塞主天气；
 * - 选中本地城市（命中离线目录）时状态给出 [WeatherUiState.syncableCity]，可一键同步为公交查询城市；
 * - 每次请求带序号，切换城市/刷新后旧响应直接丢弃；
 * - 已有报告时刷新失败保留原内容，仅发 Snackbar 副作用；首次失败进入整页错误态。
 */
class WeatherViewModel(
    private val repository: CachedWeatherRepository,
    private val cityCatalogRepository: CityCatalogRepository,
    private val locationRepository: LocationRepository? = null,
    private val args: WeatherArgs = WeatherArgs(),
    private val placeRepository: WeatherPlaceRepository? = null,
    private val settingsRepository: SettingsRepository? = null,
    /** 出网坐标脱敏（设备定位类天气坐标按档位收敛） */
    private val locationSanitizer: LocationSanitizer? = null,
    /** 位置隐私状态：未同意 / 关闭定位时禁止请求设备定位与发送任何设备坐标 */
    private val locationPrivacyRepository: LocationPrivacyRepository? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        WeatherUiState(
            location = WeatherLogic.FALLBACK_XIAN_LOCATION,
            isLoading = true,
            selectedCityId = WeatherLogic.DEFAULT_CITY_ID,
        )
    )
    val uiState: StateFlow<WeatherUiState> = _uiState.asStateFlow()

    private val _sideEffects = Channel<WeatherSideEffect>(Channel.BUFFERED)
    val sideEffects: Flow<WeatherSideEffect> = _sideEffects.receiveAsFlow()

    private var catalog: CityCatalog = CityCatalog.EMPTY
    private var latestRawReport: WeatherReport? = null
    private var weatherJob: Job? = null
    private var limitJob: Job? = null
    private var regeoJob: Job? = null
    private var requestSeq = 0

    init {
        // 隐私定位模式：Hero 区标签展示并可循环切换 自动/手动/关闭；关闭时禁止采集设备定位
        val privacyRepository = locationPrivacyRepository
        if (privacyRepository != null) {
            viewModelScope.launch {
                privacyRepository.state.collect { privacy ->
                    _uiState.update {
                        it.copy(
                            locateMode = privacy.mode,
                            isLocationEnabled = privacy.isLocationEnabled,
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            val loaded = loadCatalog()
            catalog = loaded ?: CityCatalog.EMPTY
            val location = WeatherLogic.resolveInitialLocation(catalog, args)
            val hotCities = catalog.cities.filter { it.hot }.toImmutableList()
            _uiState.update {
                it.copy(
                    location = location,
                    hotCities = hotCities,
                    filteredCities = catalog.cities.toImmutableList(),
                    selectedCityId = WeatherLogic.selectedCityId(catalog, location),
                    syncableCity = WeatherLogic.catalogCityOf(catalog, location),
                )
            }
            publishPlace(location, catalog)
            if (loaded == null) {
                emit(WeatherSideEffect.ShowSnackbar(MSG_CATALOG_FALLBACK))
            }
            loadAllForLocation(location, forceRefresh = false)
        }
    }

    fun onEvent(event: WeatherEvent) {
        when (event) {
            WeatherEvent.Back -> Unit
            WeatherEvent.Refresh -> refresh()
            WeatherEvent.RetryVehicleLimit -> retryVehicleLimit()
            WeatherEvent.RequestCurrentLocation -> requestCurrentLocation()
            WeatherEvent.OpenCitySheet -> openCitySheet()
            WeatherEvent.DismissCitySheet -> dismissCitySheet()
            is WeatherEvent.UpdateCityQuery -> updateCityQuery(event.query)
            is WeatherEvent.SelectCity -> selectCity(event.city)
            is WeatherEvent.ToggleLifeIndexExpand -> toggleLifeIndex(event.field)
            is WeatherEvent.ToggleAlertExpand -> toggleAlert(event.index)
            is WeatherEvent.SyncCityToBus -> syncCityToBus(event.city)
            WeatherEvent.ToggleHourlyExpand -> _uiState.update { it.copy(isHourlyExpanded = !it.isHourlyExpanded) }
            WeatherEvent.ToggleDailyExpand -> _uiState.update { it.copy(isDailyExpanded = !it.isDailyExpanded) }
            WeatherEvent.CycleLocateMode -> cycleLocateMode()
        }
    }

    /** Hero 区定位标签点击：自动 → 手动 → 关闭 → 自动；未同意时只能停在关闭并提示去首次告知同意。 */
    private fun cycleLocateMode() {
        val repository = locationPrivacyRepository ?: return
        val current = repository.state.value
        val next = when (current.mode) {
            NearbyLocateMode.AUTO -> NearbyLocateMode.MANUAL
            NearbyLocateMode.MANUAL -> NearbyLocateMode.OFF
            NearbyLocateMode.OFF -> NearbyLocateMode.AUTO
        }
        if (next != NearbyLocateMode.OFF && current.consent != true) {
            emit(WeatherSideEffect.ShowSnackbar(MSG_LOCATE_NEEDS_CONSENT))
            return
        }
        viewModelScope.launch {
            repository.setMode(next)
            emit(WeatherSideEffect.ShowSnackbar(locateModeNotice(next)))
        }
    }

    private fun locateModeNotice(mode: NearbyLocateMode): String = when (mode) {
        NearbyLocateMode.AUTO -> "已开启自动定位：每 90 秒且移动超过 100 米时刷新附近站点"
        NearbyLocateMode.MANUAL -> "已切换为手动定位：仅手动刷新时获取位置"
        NearbyLocateMode.OFF -> "定位已关闭：天气与附近站点仅使用城市中心"
    }

    /** 平台层拿到新的 GPS 坐标后调用：解析为本地城市或逆地理名称并重新加载。定位已关闭时忽略。 */
    fun onGpsLocationResolved(longitude: Double, latitude: Double) {
        if (!isLocationAllowed()) return
        val resolved = WeatherLogic.resolveInitialLocation(catalog, WeatherArgs(lng = longitude, lat = latitude))
        switchLocation(resolved)
    }

    /** 当前是否允许采集设备定位：未接入隐私仓库（测试 / 预览）按允许处理 */
    private fun isLocationAllowed(): Boolean {
        val repo = locationPrivacyRepository ?: return true
        return repo.state.value.isLocationEnabled
    }

    /**
     * 天气出网坐标：离线城市目录里的城市中心点是公开数据，原样使用；
     * 设备定位得到的坐标（`needsLabel` / current）先经 [LocationSanitizer] 脱敏，默认收敛到 3 位小数格网；
     * 关闭定位 / 未同意时只会得到城市中心点，绝不外发真实 GPS。
     */
    private fun outboundCoords(location: WeatherLocation): Pair<Double, Double> {
        if (!location.needsLabel && location.id != CURRENT_LOCATION_ID) {
            return location.longitude to location.latitude
        }
        val sanitizer = locationSanitizer ?: return location.longitude to location.latitude
        val sanitized = sanitizer.sanitize(location.latitude, location.longitude, LocationPurpose.LOCATION_LABEL)
        return sanitized.lng to sanitized.lat
    }

    private suspend fun loadCatalog(): CityCatalog? {
        if (catalog.cities.isNotEmpty()) return catalog
        return try {
            cityCatalogRepository.get().also { catalog = it }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            null
        }
    }

    // ---------- 事件实现 ----------

    private fun refresh() {
        loadAllForLocation(_uiState.value.location, forceRefresh = true)
    }

    private fun retryVehicleLimit() {
        val location = _uiState.value.location
        val todayKey = latestRawReport?.let { WeatherLogic.todayKeyOf(it.weather) }
        loadVehicleLimitOnly(location, todayKey, forceRefresh = true, seq = requestSeq)
    }

    private fun openCitySheet() {
        if (catalog.cities.isEmpty()) {
            emit(WeatherSideEffect.ShowSnackbar(MSG_CATALOG_FAILED))
            return
        }
        _uiState.update {
            it.copy(
                isCitySheetOpen = true,
                citySearchQuery = "",
                filteredCities = catalog.cities.toImmutableList(),
            )
        }
    }

    private fun dismissCitySheet() {
        _uiState.update { it.copy(isCitySheetOpen = false) }
    }

    private fun updateCityQuery(query: String) {
        if (!_uiState.value.isCitySheetOpen) return
        _uiState.update {
            it.copy(
                citySearchQuery = query,
                filteredCities = catalog.search(query).toImmutableList(),
            )
        }
    }

    private fun selectCity(city: WeatherCity) {
        val known = catalog.byId(city.id) ?: city
        switchLocation(known.toLocation())
    }

    private fun switchLocation(location: WeatherLocation) {
        val catalogCity = WeatherLogic.catalogCityOf(catalog, location)
        latestRawReport = null
        _uiState.update {
            it.copy(
                location = location,
                selectedCityId = catalogCity?.id,
                syncableCity = catalogCity,
                isCitySheetOpen = false,
                citySearchQuery = "",
                isLoading = true,
                isRefreshing = false,
                isLocating = false,
                errorMessage = null,
                report = null,
                isOfflineCache = false,
                cacheUpdatedAtLabel = null,
                vehicleLimitState = VehicleLimitUiState.Loading,
                expandedAlertIndices = emptySet(),
                expandedLifeFields = emptySet(),
                isHourlyExpanded = false,
                isDailyExpanded = false,
            )
        }
        publishPlace(location, catalog)
        loadAllForLocation(location, forceRefresh = false)
    }

    private fun requestCurrentLocation() {
        if (_uiState.value.isLocating) return
        if (!isLocationAllowed()) {
            // 关闭定位 / 未同意：不读取设备定位，引导手动选城或去设置开启
            emit(WeatherSideEffect.ShowSnackbar(MSG_LOCATION_DISABLED))
            return
        }
        _uiState.update { it.copy(isLocating = true, isCitySheetOpen = false) }
        viewModelScope.launch {
            val fix = try {
                locationRepository?.bestFix(forceFresh = true)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                null
            }
            if (fix == null) {
                _uiState.update { it.copy(isLocating = false) }
                emit(WeatherSideEffect.ShowSnackbar(MSG_LOCATION_UNAVAILABLE))
                return@launch
            }
            val location = WeatherLocation(
                id = CURRENT_LOCATION_ID,
                name = WeatherLogic.MY_LOCATION_NAME,
                longitude = fix.lng,
                latitude = fix.lat,
                needsLabel = true,
            )
            switchLocation(location)
        }
    }

    private fun toggleLifeIndex(field: String) {
        _uiState.update { state ->
            val next = if (field in state.expandedLifeFields) {
                state.expandedLifeFields - field
            } else {
                state.expandedLifeFields + field
            }
            state.copy(expandedLifeFields = next)
        }
    }

    private fun toggleAlert(index: Int) {
        _uiState.update { state ->
            val next = if (index in state.expandedAlertIndices) {
                state.expandedAlertIndices - index
            } else {
                state.expandedAlertIndices + index
            }
            state.copy(expandedAlertIndices = next)
        }
    }

    private fun syncCityToBus(city: WeatherCity) {
        val localCity = catalog.byId(city.id) ?: return
        viewModelScope.launch {
            val synced = try {
                settingsRepository?.selectCity(
                    TransitCity(
                        cityId = localCity.id,
                        cityName = localCity.name,
                        pinyin = localCity.pinyin,
                        province = localCity.province,
                        isHot = localCity.hot,
                    )
                )
                true
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                false
            }
            if (synced) {
                emit(WeatherSideEffect.SyncCityToBusModule(localCity))
                emit(WeatherSideEffect.ShowSnackbar("已同步「${localCity.name}」到公交查询"))
            } else {
                emit(WeatherSideEffect.ShowSnackbar("同步城市失败，请稍后重试"))
            }
        }
    }

    // ---------- 加载 ----------

    private fun loadAllForLocation(location: WeatherLocation, forceRefresh: Boolean) {
        weatherJob?.cancel()
        limitJob?.cancel()
        regeoJob?.cancel()
        val seq = ++requestSeq
        val (outboundLng, outboundLat) = outboundCoords(location)

        if (location.needsLabel) {
            regeoJob = viewModelScope.launch {
                repository.getLocationName(
                    longitude = outboundLng,
                    latitude = outboundLat,
                    forceRefresh = forceRefresh,
                ).onSuccess { resolved ->
                    val address = resolved.address.trim()
                    if (address.isNotEmpty() && WeatherLogic.isSameLocation(_uiState.value.location, location)) {
                        val renamed = _uiState.value.location.copy(name = address, needsLabel = false)
                        _uiState.update { state -> state.copy(location = renamed) }
                        publishPlace(renamed, catalog)
                    }
                }
            }
        }

        weatherJob = viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    isLoading = state.report == null,
                    isRefreshing = state.report != null && forceRefresh,
                    errorMessage = if (state.report == null) null else state.errorMessage,
                )
            }
            val result = repository.getReport(
                longitude = outboundLng,
                latitude = outboundLat,
                forceRefresh = forceRefresh,
                onRefresh = { refreshed ->
                    // 后台静默刷新完成（成功替换 / 离线失败）：仅接受仍指向当前请求位置的结果
                    viewModelScope.launch {
                        if (seq == requestSeq && WeatherLogic.isSameLocation(_uiState.value.location, location)) {
                            applyReportSnapshot(refreshed)
                            if (!refreshed.isOffline) {
                                loadVehicleLimitOnly(
                                    location = location,
                                    todayKeyOverride = WeatherLogic.todayKeyOf(refreshed.value.weather),
                                    forceRefresh = false,
                                    seq = seq,
                                )
                            }
                        }
                    }
                },
            )
            if (seq != requestSeq || !WeatherLogic.isSameLocation(_uiState.value.location, location)) return@launch

            result.fold(
                onSuccess = { snapshot ->
                    applyReportSnapshot(snapshot)
                    loadVehicleLimitOnly(
                        location = location,
                        todayKeyOverride = WeatherLogic.todayKeyOf(snapshot.value.weather),
                        forceRefresh = forceRefresh,
                        seq = seq,
                    )
                },
                onFailure = { error ->
                    val message = WeatherLogic.weatherErrorMessage(error)
                    val hasReport = _uiState.value.report != null
                    _uiState.update { state ->
                        if (state.report != null) {
                            state.copy(isLoading = false, isRefreshing = false)
                        } else {
                            state.copy(isLoading = false, isRefreshing = false, errorMessage = message)
                        }
                    }
                    if (hasReport) {
                        emit(WeatherSideEffect.ShowSnackbar("更新失败：$message"))
                    }
                },
            )
        }
    }

    /** 把一次天气快照（含 SWR 元信息）应用到状态：旧缓存/离线时带「更新于…」角标，新鲜数据清掉角标。 */
    private fun applyReportSnapshot(snapshot: WeatherSnapshot<WeatherReport>) {
        val rawReport = snapshot.value
        latestRawReport = rawReport
        val mapped = WeatherLogic.mapReport(rawReport)
        val cacheLabel = if (snapshot.isStale || snapshot.isOffline) {
            WeatherLogic.formatCacheTime(snapshot.fetchedAtMillis, rawReport.weather.timezone)
                .takeIf { it.isNotBlank() }
        } else {
            null
        }
        _uiState.update { state ->
            state.copy(
                isLoading = false,
                isRefreshing = false,
                errorMessage = null,
                report = mapped,
                isOfflineCache = snapshot.isOffline,
                cacheUpdatedAtLabel = cacheLabel,
                expandedAlertIndices = state.expandedAlertIndices.filter { it in mapped.alerts.indices }.toSet(),
            )
        }
    }

    private fun loadVehicleLimitOnly(
        location: WeatherLocation,
        todayKeyOverride: String?,
        forceRefresh: Boolean,
        seq: Int,
    ) {
        limitJob?.cancel()
        limitJob = viewModelScope.launch {
            _uiState.update { it.copy(vehicleLimitState = VehicleLimitUiState.Loading) }
            val (outboundLng, outboundLat) = outboundCoords(location)
            val result = repository.getVehicleLimit(
                longitude = outboundLng,
                latitude = outboundLat,
                forceRefresh = forceRefresh,
                onRefresh = { refreshed ->
                    viewModelScope.launch {
                        if (seq == requestSeq && WeatherLogic.isSameLocation(_uiState.value.location, location)) {
                            applyVehicleLimitSnapshot(refreshed.value, todayKeyOverride)
                        }
                    }
                },
            )
            if (seq != requestSeq || !WeatherLogic.isSameLocation(_uiState.value.location, location)) return@launch
            result.fold(
                onSuccess = { snapshot -> applyVehicleLimitSnapshot(snapshot.value, todayKeyOverride) },
                onFailure = { error ->
                    _uiState.update {
                        it.copy(vehicleLimitState = VehicleLimitUiState.Error(WeatherLogic.weatherErrorMessage(error)))
                    }
                },
            )
        }
    }

    private fun applyVehicleLimitSnapshot(payload: CaiyunVehicleLimitResponse, todayKeyOverride: String?) {
        val effectiveTodayKey = todayKeyOverride?.takeIf { it.isNotBlank() }
            ?: payload.result.firstOrNull()?.date
            ?: ""
        val limitUi = WeatherLogic.buildVehicleLimitUi(
            payload = payload,
            fallbackCityName = _uiState.value.location.name,
            todayKey = effectiveTodayKey,
        )
        _uiState.update { it.copy(vehicleLimitState = VehicleLimitUiState.Loaded(limitUi)) }
    }

    /** 把当前天气位置发布给「发现」页：只有能命中离线城市目录的才是普通城市，其余按 GPS/自定义坐标处理。 */
    private fun publishPlace(location: WeatherLocation, loaded: CityCatalog?) {
        val repo = placeRepository ?: return
        val city = loaded?.byId(location.id)
        if (city != null) {
            repo.remember(
                WeatherPlace(
                    kind = WeatherPlaceKind.CATALOG_CITY,
                    cityId = city.id,
                    name = city.name,
                    longitude = city.lng,
                    latitude = city.lat,
                )
            )
        } else {
            repo.remember(
                WeatherPlace(
                    kind = WeatherPlaceKind.DEVICE_LOCATION,
                    name = location.name,
                    longitude = location.longitude,
                    latitude = location.latitude,
                )
            )
        }
    }

    private fun emit(effect: WeatherSideEffect) {
        _sideEffects.trySend(effect)
    }

    override fun onCleared() {
        _sideEffects.close()
        super.onCleared()
    }

    companion object {
        private const val CURRENT_LOCATION_ID = "current"
        private const val MSG_LOCATION_UNAVAILABLE = "定位不可用，请选择城市或检查定位权限"
        private const val MSG_LOCATE_NEEDS_CONSENT = "需要先同意位置授权才能开启自动 / 手动定位"
        private const val MSG_LOCATION_DISABLED = "定位已关闭，请直接选择城市，或在「我的 → 出行」开启定位"
        private const val MSG_CATALOG_FALLBACK = "本地城市数据加载失败，用默认位置展示"
        private const val MSG_CATALOG_FAILED = "本地城市数据加载失败，请稍后重试"
    }
}
