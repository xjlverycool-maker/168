package com.trackr.feature.weather

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.trackr.core.data.repository.CityCatalogRepository
import com.trackr.core.data.repository.LocationConsentRequester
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
import com.trackr.core.network.weather.CaiyunLifeIndexResponse
import com.trackr.core.network.weather.CaiyunVehicleLimitResponse
import com.trackr.core.network.weather.CaiyunWeatherResponse
import com.trackr.core.network.weather.CityCatalog
import com.trackr.core.network.weather.GeoPlace
import com.trackr.core.network.weather.WeatherCity
import com.trackr.core.network.weather.WeatherReport
import com.trackr.core.network.weather.WeatherSnapshot
import com.trackr.feature.weather.WeatherLogic.toLocation
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds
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
    /** 未同意时重新弹出第三方定位明示告知的跨层信号 */
    private val locationConsentRequester: LocationConsentRequester? = null,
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
    private var latestRawWeather: CaiyunWeatherResponse? = null
    private var latestRawLife: CaiyunLifeIndexResponse? = null
    private var weatherJob: Job? = null
    private var limitJob: Job? = null
    private var lifeJob: Job? = null
    private var regeoJob: Job? = null
    private var geoSearchJob: Job? = null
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
            is WeatherEvent.SelectGeoPlace -> selectGeoPlace(event.place)
            is WeatherEvent.SelectLifeDate -> selectLifeDate(event.dateKey)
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
            // 告知弹窗本身就是明确反馈，避免背后再叠一条 Snackbar
            val requester = locationConsentRequester
            if (requester != null) {
                requester.requestConsent()
            } else {
                emit(WeatherSideEffect.ShowSnackbar(MSG_LOCATE_NEEDS_CONSENT))
            }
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
        val todayKey = latestRawWeather?.let { WeatherLogic.todayKeyOf(it) }
        loadVehicleLimitOnly(location, todayKey, forceRefresh = true, seq = requestSeq)
    }

    private fun openCitySheet() {
        if (catalog.cities.isEmpty()) {
            emit(WeatherSideEffect.ShowSnackbar(MSG_CATALOG_FAILED))
            return
        }
        geoSearchJob?.cancel()
        _uiState.update {
            it.copy(
                isCitySheetOpen = true,
                citySearchQuery = "",
                filteredCities = catalog.cities.toImmutableList(),
                geoSearchResults = persistentListOf(),
                isGeoSearching = false,
            )
        }
    }

    private fun dismissCitySheet() {
        geoSearchJob?.cancel()
        _uiState.update {
            it.copy(
                isCitySheetOpen = false,
                geoSearchResults = persistentListOf(),
                isGeoSearching = false,
            )
        }
    }

    /**
     * 城市搜索三级瀑布流的第一级：先查本地 494 城离线目录。
     * 本地未命中且关键词 ≥ [MIN_GEO_QUERY_LENGTH] 字时，防抖 [GEO_SEARCH_DEBOUNCE_MS] 后请求
     * Starplucker 正向地理编码候选区县；远程失败静默降级为空候选（不弹错误，不阻断本地搜索）。
     */
    private fun updateCityQuery(query: String) {
        if (!_uiState.value.isCitySheetOpen) return
        val local = catalog.search(query).toImmutableList()
        val trimmed = query.trim()
        val shouldSearchRemote = local.isEmpty() && trimmed.length >= MIN_GEO_QUERY_LENGTH
        _uiState.update { state ->
            state.copy(
                citySearchQuery = query,
                filteredCities = local,
                geoSearchResults = if (shouldSearchRemote) state.geoSearchResults else persistentListOf(),
                isGeoSearching = false,
            )
        }
        geoSearchJob?.cancel()
        if (!shouldSearchRemote) return
        geoSearchJob = viewModelScope.launch {
            delay(GEO_SEARCH_DEBOUNCE_MS.milliseconds)
            if (!_uiState.value.isCitySheetOpen ||
                _uiState.value.citySearchQuery.trim() != trimmed ||
                _uiState.value.filteredCities.isNotEmpty()
            ) {
                return@launch
            }
            _uiState.update { it.copy(isGeoSearching = true) }
            val result = repository.searchPlaces(trimmed, GEO_SEARCH_LIMIT)
            val stillSameQuery = _uiState.value.isCitySheetOpen &&
                _uiState.value.citySearchQuery.trim() == trimmed &&
                _uiState.value.filteredCities.isEmpty()
            if (!stillSameQuery) return@launch
            val places = result.getOrNull().orEmpty()
            _uiState.update {
                it.copy(
                    isGeoSearching = false,
                    geoSearchResults = places.toImmutableList(),
                )
            }
        }
    }

    private fun selectCity(city: WeatherCity) {
        val known = catalog.byId(city.id) ?: city
        switchLocation(known.toLocation())
    }

    /** 选中远程候选区县：切到该坐标加载天气（非离线目录城市，按自定义坐标处理）。 */
    private fun selectGeoPlace(place: GeoPlace) {
        if (!place.hasCoordinates) return
        val lng = place.longitude ?: return
        val lat = place.latitude ?: return
        val name = place.name.trim().ifBlank { place.address.trim() }.ifBlank { WeatherLogic.CUSTOM_LOCATION_NAME }
        switchLocation(
            WeatherLocation(
                id = "custom",
                name = name,
                longitude = lng,
                latitude = lat,
            )
        )
    }

    /** 点击逐日预报行（`yyyy-MM-dd`）联动切换该日期的生活指数；该日无数据时显示「当日暂无生活指数」。 */
    private fun selectLifeDate(dateKey: String) {
        val key = dateKey.trim()
        if (key.isEmpty()) return
        _uiState.update { state ->
            val report = state.report ?: return@update state
            val selected = report.lifeDays.firstOrNull { it.dateKey == key }
                ?: LifeIndicesUi(dateLabel = key, dateKey = key)
            state.copy(
                selectedLifeDate = key,
                report = report.copy(life = selected),
            )
        }
    }

    private fun switchLocation(location: WeatherLocation) {
        val catalogCity = WeatherLogic.catalogCityOf(catalog, location)
        geoSearchJob?.cancel()
        latestRawWeather = null
        latestRawLife = null
        _uiState.update {
            it.copy(
                location = location,
                selectedCityId = catalogCity?.id,
                syncableCity = catalogCity,
                isCitySheetOpen = false,
                citySearchQuery = "",
                geoSearchResults = persistentListOf(),
                isGeoSearching = false,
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
                selectedLifeDate = null,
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
        lifeJob?.cancel()
        regeoJob?.cancel()
        val seq = ++requestSeq
        val (outboundLng, outboundLat) = outboundCoords(location)

        // 逆向地理编码三级瀑布流：仅当全局位置隐私允许定位时才请求。
        // 并发请求 Starplucker 只读逆向接口与既有高德/彩云解析，Starplucker 区县名优先，失败静默回退。
        if (location.needsLabel && isLocationAllowed()) {
            regeoJob = viewModelScope.launch {
                val geoDeferred = async { repository.reversePlace(outboundLng, outboundLat, forceRefresh) }
                val legacyDeferred = async {
                    repository.getLocationName(
                        longitude = outboundLng,
                        latitude = outboundLat,
                        forceRefresh = forceRefresh,
                    )
                }
                val geoPlace = geoDeferred.await().getOrNull()
                val legacy = legacyDeferred.await().getOrNull()
                if (seq != requestSeq || !WeatherLogic.isSameLocation(_uiState.value.location, location)) {
                    return@launch
                }
                val address = geoPlace?.name?.trim()?.takeIf { it.isNotEmpty() }
                    ?: legacy?.address?.trim()?.takeIf { it.isNotEmpty() }
                    ?: return@launch
                val renamed = _uiState.value.location.copy(name = address, needsLabel = false)
                _uiState.update { state -> state.copy(location = renamed) }
                publishPlace(renamed, catalog)
            }
        }

        // 15 天生活指数独立缓存（2 小时新鲜期）：与主天气并发拉取，失败静默降级不阻断主天气。
        lifeJob = viewModelScope.launch {
            val result = repository.getLifeIndices(
                longitude = outboundLng,
                latitude = outboundLat,
                forceRefresh = forceRefresh,
                onRefresh = { refreshed ->
                    viewModelScope.launch {
                        if (seq == requestSeq && WeatherLogic.isSameLocation(_uiState.value.location, location)) {
                            applyLifeSnapshot(refreshed)
                        }
                    }
                },
            )
            if (seq != requestSeq || !WeatherLogic.isSameLocation(_uiState.value.location, location)) return@launch
            result.onSuccess { snapshot -> applyLifeSnapshot(snapshot) }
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
        val rawWeather = snapshot.value.weather
        latestRawWeather = rawWeather
        val life = latestRawLife ?: snapshot.value.lifeIndices
        val mapped = WeatherLogic.mapReport(WeatherReport(rawWeather, life))
        val todayKey = WeatherLogic.todayKeyOf(rawWeather)
        val selectedDate = resolveSelectedLifeDate(
            daily = mapped.daily,
            lifeDays = mapped.lifeDays,
            current = _uiState.value.selectedLifeDate,
            todayKey = todayKey,
        )
        val cacheLabel = if (snapshot.isStale || snapshot.isOffline) {
            WeatherLogic.formatCacheTime(snapshot.fetchedAtMillis, rawWeather.timezone)
                .takeIf { it.isNotBlank() }
        } else {
            null
        }
        _uiState.update { state ->
            state.copy(
                isLoading = false,
                isRefreshing = false,
                errorMessage = null,
                report = mapped.copy(life = WeatherLogic.selectLifeDay(mapped.lifeDays, selectedDate)),
                selectedLifeDate = selectedDate,
                isOfflineCache = snapshot.isOffline,
                cacheUpdatedAtLabel = cacheLabel,
                expandedAlertIndices = state.expandedAlertIndices.filter { it in mapped.alerts.indices }.toSet(),
            )
        }
    }

    /** 生活指数快照到达（首次 / 后台刷新 / 独立缓存命中）：只刷新生活指数区，不动主天气。 */
    private fun applyLifeSnapshot(snapshot: WeatherSnapshot<CaiyunLifeIndexResponse>) {
        latestRawLife = snapshot.value
        val lifeDays = WeatherLogic.mapLifeDays(snapshot.value)
        val report = _uiState.value.report ?: return
        val todayKey = latestRawWeather?.let { WeatherLogic.todayKeyOf(it) }
        val selectedDate = resolveSelectedLifeDate(
            daily = report.daily,
            lifeDays = lifeDays,
            current = _uiState.value.selectedLifeDate,
            todayKey = todayKey,
        )
        _uiState.update { state ->
            state.copy(
                report = state.report?.copy(
                    lifeDays = lifeDays,
                    life = WeatherLogic.selectLifeDay(lifeDays, selectedDate),
                ),
                selectedLifeDate = selectedDate,
            )
        }
    }

    /** 选定联动日期：优先保留用户选中的日期（仍落在当前逐日预报或生活指数内），否则回落到今天 / 首个指数日期。 */
    private fun resolveSelectedLifeDate(
        daily: ImmutableList<DailyPointUi>,
        lifeDays: ImmutableList<LifeIndicesUi>,
        current: String?,
        todayKey: String?,
    ): String? {
        if (current != null) {
            val inDaily = daily.any { it.dateKey == current }
            val inLife = lifeDays.any { it.dateKey == current }
            if (inDaily || inLife || (daily.isEmpty() && lifeDays.isEmpty())) return current
        }
        if (todayKey != null && (daily.isEmpty() || daily.any { it.dateKey == todayKey })) return todayKey
        return lifeDays.firstOrNull()?.dateKey ?: daily.firstOrNull()?.dateKey?.takeIf { it.isNotBlank() }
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
        private const val GEO_SEARCH_DEBOUNCE_MS = 250L
        private const val GEO_SEARCH_LIMIT = 5
        private const val MIN_GEO_QUERY_LENGTH = 2
        private const val MSG_LOCATION_UNAVAILABLE = "定位不可用，请选择城市或检查定位权限"
        private const val MSG_LOCATE_NEEDS_CONSENT = "需要先同意位置授权才能开启自动 / 手动定位"
        private const val MSG_LOCATION_DISABLED = "定位已关闭，请直接选择城市，或在「我的 → 出行」开启定位"
        private const val MSG_CATALOG_FALLBACK = "本地城市数据加载失败，用默认位置展示"
        private const val MSG_CATALOG_FAILED = "本地城市数据加载失败，请稍后重试"
    }
}
