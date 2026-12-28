package com.trackr.feature.bus.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.trackr.core.data.repository.CacheFreshness
import com.trackr.core.data.repository.CacheFreshnessKeys
import com.trackr.core.data.repository.CityRepository
import com.trackr.core.data.repository.FavoritesRepository
import com.trackr.core.data.repository.HomeCoordinates
import com.trackr.core.data.repository.LocationRepository
import com.trackr.core.data.repository.LocationPrivacyRepository
import com.trackr.core.data.repository.RealtimeRepository
import com.trackr.core.data.repository.SettingsRepository
import com.trackr.core.data.repository.TrackingRepository
import com.trackr.core.data.repository.UserLocationStore
import com.trackr.core.data.repository.grantedLocationPrivacyRepository
import com.trackr.core.domain.platform.Announcer
import com.trackr.core.domain.platform.NoAnnouncer
import com.trackr.core.domain.platform.NoSystemSettingsLauncher
import com.trackr.core.domain.platform.ProcessMonotonicClock
import com.trackr.core.domain.platform.SystemSettingsLauncher
import com.trackr.core.domain.platform.TrackingController
import com.trackr.core.domain.platform.TransitCodeLauncher
import com.trackr.core.domain.privacy.LocationDistance
import com.trackr.core.domain.privacy.LocationPrivacyDefaults
import com.trackr.core.domain.privacy.LocationPrivacyState
import com.trackr.core.domain.privacy.NearbyLocateMode
import com.trackr.core.model.DataSourceType
import com.trackr.core.model.EngineMode
import com.trackr.core.model.FavoriteItem
import com.trackr.core.model.ProvinceCityCatalog
import com.trackr.core.model.StandardCityCatalog
import com.trackr.core.model.TransitCity
import com.trackr.core.model.TransitCodeProvider
import com.trackr.core.model.UserFix
import com.trackr.ui.components.elder.TTS_UNAVAILABLE_MESSAGE
import com.trackr.ui.util.FixedDelayPollingStrategy
import com.trackr.ui.util.PollingCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

/**
 * v3 公交首页（重构计划第 19 步，原 `HomeViewModel`）。
 *
 * - 附近站固定 6 个；**3 秒实时轮询只刷新收藏线路**，绝不携带任何定位坐标。
 * - 附近站刷新与轮询解耦（见 [locationPrivacy]）：`AUTO` 下按 90 秒周期 + ≥100 米位移阈值低频刷新；
 *   `MANUAL` 仅手动刷新时定位；`OFF` / 未同意时只用当前城市中心点，绝不调用 [LocationRepository.bestFix]。
 * - 定位走 [LocationRepository.bestFix]（4.5 秒窗口内取最准），出网坐标再由网络层按隐私档位脱敏。
 * - 追踪卡读所有会话（同时可以追多项，一项一张卡）；「结束」只停那一项。
 * - 乘车码按钮：「我的」里选了平台就直接打开，选了「每次询问」才弹选择。
 */
class BusHomeViewModel(
    private val settings: SettingsRepository,
    private val favorites: FavoritesRepository,
    private val realtime: RealtimeRepository,
    /** 首页定位写入的最近坐标（站点详情、搜索、规划页「我的位置」读它） */
    private val userLocationStore: UserLocationStore,
    /** 设备定位（首页刷新时取一次当前位置） */
    private val locationRepository: LocationRepository,
    /** 追踪服务控制（「结束追踪」、把定位喂给换乘引擎） */
    private val trackingController: TrackingController,
    /** 追踪会话（首页追踪卡） */
    private val trackingRepository: TrackingRepository,
    /** 打开支付宝 / 云闪付乘车码 */
    private val transitCodeLauncher: TransitCodeLauncher,
    /** 定位提示里的「去授权 / 去开启」跳系统设置页；不传（测试、还没做的平台）就什么都不打开 */
    private val systemSettings: SystemSettingsLauncher = NoSystemSettingsLauncher,
    private val enableAutoPolling: Boolean = true,
    /** 单调时钟（毫秒），用于判断恢复轮询时距上次刷新是否已超过一个周期；测试可替换 */
    private val elapsedRealtimeMillis: () -> Long = { ProcessMonotonicClock.elapsedMillis() },
    /** 把首页当前坐标发给搜索用（拆分前搜索直接读首页的 currentLat / currentLng）；为 null 时不发 */
    private val homeCoordinates: HomeCoordinates? = null,
    /** 长辈版卡片上的「读给我听」（§8.6） */
    private val announcer: Announcer = NoAnnouncer,
    /** 城市数据仓库：城市选择器只读它提供的当前生效城市列表（基线或快照）；为 null 时退回旧测试路径 */
    private val cityRepository: CityRepository? = null,
    /** 位置隐私状态（同意 / 附近站模式 / 精度档位）；默认「已同意、仅手动」，生产由 Koin 注入 */
    private val locationPrivacy: LocationPrivacyRepository = grantedLocationPrivacyRepository(mode = NearbyLocateMode.MANUAL)
) : ViewModel() {

    private val _uiState = MutableStateFlow(BusHomeUiState(isSourceConfigured = settings.customSource.value.isConfigured))
    val uiState: StateFlow<BusHomeUiState> = _uiState.asStateFlow()

    /** 一次性 UI 副作用（城市切换提示等）：页面消费，不进 UiState，也不在重组时重放 */
    private val _sideEffects = Channel<BusSideEffect>(Channel.BUFFERED)
    val sideEffects: Flow<BusSideEffect> = _sideEffects.receiveAsFlow()

    /**
     * 城市确实变了才通知页面并重排轮询：同城点击、首次读取已选城市都不该弹提示；
     * 旧城市的轮询循环在这里被取消，新城市的附近站 / 本城线路由调用方立即刷新。
     */
    private fun notifyCitySwitched(previousCity: TransitCity, newCity: TransitCity) {
        if (newCity.cityName.isBlank() || previousCity.matchesCity(newCity)) return
        _sideEffects.trySend(BusSideEffect.CitySwitched(newCity.cityName))
        pollingCoordinator.restart()
    }

    /** 附近站请求的序号（主线程读写）：每发一次加一，回来时不是最新的那次就丢掉，免得旧结果盖掉新结果 */
    private var nearbySeq = 0

    /** 改状态都走这里：数据改完立刻重算 UI 模型（没变的行沿用旧实例） */
    private inline fun edit(crossinline transform: (BusHomeUiState) -> BusHomeUiState) {
        _uiState.update { old -> BusHomeMapper.derive(old, transform(old)) }
    }

    /** 上一次实时数据（附近站 + 收藏）刷新完成的时间，基于 [elapsedRealtimeMillis]；0 表示还没刷新过 */
    @Volatile
    private var lastRealtimeRefreshAtMs: Long = 0L

    /** 公告 / 天气缓存：key 是「数据源 + 城市」，换城市或换数据源就整个丢掉；-1 = 还没拉过 */
    private var extrasCacheKey: String? = null
    private var weatherFetchedAtMs: Long = -1L
    private var noticesFetchedAtMs: Long = -1L

    /** 恢复轮询时补发的一次立即刷新 */
    private var catchUpPollJob: Job? = null

    private var nextMessageId = 1L

    /** 「本城全部线路」加载的代际号：切城市 / 切数据源会并发触发多次加载，只让最新一次的结果落地 */
    private var cityLinesGeneration = 0
    /** 防止轮询与恢复前台补拉并发重入 */
    private var isRealtimePollInFlight = false

    internal val pollingCoordinator = PollingCoordinator(
        scope = viewModelScope,
        strategy = FixedDelayPollingStrategy(POLLING_INTERVAL_MS),
        initialEnabled = enableAutoPolling
    ) {
        pollRealtimeOnce()
    }

    /** 最近一次附近站请求实际使用的定位锚点（用于 AUTO 模式的 100 米位移阈值） */
    private data class NearbyFixAnchor(val cityId: String, val cityName: String, val lat: Double, val lng: Double)

    private var nearbyFixAnchor: NearbyFixAnchor? = null

    /**
     * 附近站点自动刷新（AUTO：90 秒周期 + 位移 ≥100 米才请求），与 3 秒实时到站轮询彻底解耦。
     */
    internal val nearbyPollingCoordinator = PollingCoordinator(
        scope = viewModelScope,
        strategy = FixedDelayPollingStrategy(LocationPrivacyDefaults.NEARBY_AUTO_REFRESH_INTERVAL_MS),
        initialEnabled = false
    ) {
        pollNearbyIfMoved()
    }

    /**
     * 3 秒实时到站轮询：**只刷新收藏线路的实时到站，不携带任何定位坐标**，也不再顺带查附近站点。
     * 附近站由 [nearbyPollingCoordinator]（AUTO 90 秒 + 100 米位移阈值）或手动刷新单独驱动。
     */
    private suspend fun pollRealtimeOnce() {
        val state = _uiState.value
        if (isRealtimePollInFlight || state.isRefreshing) return
        isRealtimePollInFlight = true
        try {
            val favResult = realtime.refreshFavoritesRealtime()
            edit { it.copy(favoritesRealtime = favResult.getOrNull() ?: it.favoritesRealtime) }
            lastRealtimeRefreshAtMs = elapsedRealtimeMillis()
        } finally {
            isRealtimePollInFlight = false
        }
    }

    /**
     * AUTO 模式的附近站自动刷新：
     * - 仅已同意且模式为 [NearbyLocateMode.AUTO] 时执行；
     * - 未授予系统定位权限 / 定位总开关关闭时静默跳过（不打扰用户）；
     * - 取一次定位，若与上次附近站请求的锚点同城且位移 < 100 米，则不重新请求附近站；
     * - 真正发请求时把本地坐标同步给 [userLocationStore] / 追踪引擎（出网坐标仍由网络层脱敏）。
     */
    private suspend fun pollNearbyIfMoved() {
        val privacy = locationPrivacy.state.value
        if (!privacy.isAutoLocateEnabled) return
        val state = _uiState.value
        if (isRealtimePollInFlight || state.isRefreshing || state.isLoadingNearby || state.isLocating) return
        if (!locationRepository.hasPermission() || !locationRepository.isSystemLocationEnabled()) return
        val fix = locationRepository.bestFix(forceFresh = true) ?: return
        val city = state.currentCity
        userLocationStore.updateUserLocation(fix.lat, fix.lng)
        trackingController.updateUserFix(fix)

        val anchor = nearbyFixAnchor
        if (anchor != null &&
            anchor.cityId == city.cityId &&
            anchor.cityName == city.cityName &&
            LocationDistance.meters(anchor.lat, anchor.lng, fix.lat, fix.lng) <
            LocationPrivacyDefaults.NEARBY_MOVE_THRESHOLD_METERS
        ) {
            // 没移动超过 100 米：只更新本地坐标，不再请求附近站点
            return
        }

        edit { it.copy(currentLat = fix.lat, currentLng = fix.lng, locationIssue = null) }
        val seq = ++nearbySeq
        val result = realtime.getNearbyStops(city, fix.lat, fix.lng, limit = NEARBY_STOPS_LIMIT)
        if (seq != nearbySeq) return
        val stops = result.getOrNull()
        if (result.isSuccess) {
            nearbyFixAnchor = NearbyFixAnchor(city.cityId, city.cityName, fix.lat, fix.lng)
        }
        edit {
            it.copy(
                nearbyStops = stops ?: it.nearbyStops,
                nearbyError = if (result.isFailure && it.nearbyStops.isEmpty()) {
                    formatNearbyError(result.exceptionOrNull())
                } else {
                    null
                },
                isLoadingNearby = false
            )
        }
    }

    /** 按当前是否 AUTO + 页面轮询是否激活来启停附近站自动刷新（3 秒轮询与它互不影响） */
    private fun syncNearbyAutoPolling() {
        val shouldRun = locationPrivacy.state.value.isAutoLocateEnabled && pollingCoordinator.autoPollingEnabled
        // 必须走 setActive：resume() 在 internalEnabled=false 时是空操作，会导致 AUTO 轮询永远不启动
        nearbyPollingCoordinator.setActive(shouldRun)
    }

    /** 首次整体刷新是否已完成：用于区分「冷启动加载」和「用户刚切到 AUTO」（冷启动不再重复查附近站） */
    @Volatile
    private var initialRefreshCompleted = false

    /**
     * 定位被关闭 / 同意被撤回后：
     * - 清掉本地保存的精确定位与「定位城市」，避免搜索 / 站点详情 / 规划页再读到真实 GPS；
     * - 首页坐标退回当前城市中心点；
     * - 已有附近站展示不清空，后台按城市中心再查一次（失败保留旧展示）。
     */
    private fun onLocationDisabled() {
        nearbyPollingCoordinator.pause()
        nearbyFixAnchor = null
        userLocationStore.clearUserLocation()
        val city = _uiState.value.currentCity
        val center = ProvinceCityCatalog.getCityCenterCoordinates(city.cityName)
        edit {
            it.copy(
                locatedCity = null,
                currentLat = center.first,
                currentLng = center.second,
                locationIssue = null,
                isLocating = false
            )
        }
        loadNearbyStops(center.first, center.second, showLoading = false, keepOnFailure = true)
    }

    val isPollingActive: Boolean
        get() = pollingCoordinator.isPollingActive

    init {
        viewModelScope.launch {
            settings.customSource.collect { source ->
                edit { it.copy(isSourceConfigured = source.isConfigured) }
            }
        }
        // 首页当前坐标同步给搜索（见 HomeCoordinates）；先同步写一次默认值，搜索任何时候都读得到
        homeCoordinates?.let { target ->
            _uiState.value.let { target.update(it.currentLat, it.currentLng) }
            viewModelScope.launch {
                _uiState
                    .map { it.currentLat to it.currentLng }
                    .distinctUntilChanged()
                    .collect { (lat, lng) -> target.update(lat, lng) }
            }
        }

        // 观察数据仓库中选中的城市
        viewModelScope.launch {
            var initialSelectedCity = true
            settings.selectedCity.collect { city ->
                // 首次发射只是把已保存的城市读进首页，不算用户切换，不弹提示
                val fromInitialLoad = initialSelectedCity
                initialSelectedCity = false
                val state = _uiState.value
                if (state.currentCity.cityId == city.cityId && state.currentCity.cityName == city.cityName) {
                    return@collect
                }
                val previousCity = state.currentCity
                val isSameAsLocated = city.matchesCity(state.locatedCity)
                if (isSameAsLocated) {
                    edit {
                        it.copy(
                            currentCity = city,
                            selectedProvince = city.province.ifBlank { ProvinceCityCatalog.inferProvince(city.cityName) }
                        )
                    }
                } else {
                    val coords = ProvinceCityCatalog.getCityCenterCoordinates(city.cityName)
                    edit {
                        it.copy(
                            currentCity = city,
                            selectedProvince = city.province.ifBlank { ProvinceCityCatalog.inferProvince(city.cityName) },
                            currentLat = coords.first,
                            currentLng = coords.second
                        )
                    }
                    loadNearbyStops(coords.first, coords.second, cityOverride = city)
                }
                if (!fromInitialLoad) notifyCitySwitched(previousCity, city)
                loadCityLines(city)
                loadCityExtras(city)
            }
        }

        // 首次启动拉一次「本城全部线路」：数据源声明支持列全部时才有，
        // 不支持时返回空表，首页自然不显示这块
        viewModelScope.launch {
            settings.engineMode.collect {
                loadCityLines(settings.selectedCity.value)
                loadCityExtras(settings.selectedCity.value)
            }
        }

        // 收藏的车（小组件 / 快捷方式的同步在应用级收集器里做，这里只显示）
        viewModelScope.launch {
            favorites.favorites.collect { favs ->
                edit { it.copy(favorites = favs) }
            }
        }

        // 收藏合一列表（车和路线排在一起）
        viewModelScope.launch {
            favorites.favoriteItems.collect { items ->
                edit { it.copy(favoriteItems = items) }
            }
        }

        // 新收藏了站（issue #47）：马上查一次，不用等下一轮刷新才从「正在查车」变成到站
        viewModelScope.launch {
            favorites.favoriteStations
                .map { list -> list.map { it.id }.toSet() }
                .distinctUntilChanged()
                .drop(1)
                .collect { ids ->
                    if (ids.any { FavoriteItem.stationKey(it) !in _uiState.value.favoritesRealtime }) refreshFavoritesRealtime()
                }
        }

        // 收藏分组；选中的分组被删了就回到「全部」
        viewModelScope.launch {
            favorites.favoriteGroups.collect { groups ->
                edit { state ->
                    val selected = state.selectedGroupId?.takeIf { id -> groups.any { it.id == id } }
                    state.copy(favoriteGroups = groups, selectedGroupId = selected)
                }
            }
        }

        // 追踪：所有会话（可以同时追多项，首页一项一张卡）+ 主会话这一程的状态
        viewModelScope.launch {
            trackingRepository.sessions.collect { sessions ->
                edit { it.copy(trackingSessions = sessions) }
            }
        }
        viewModelScope.launch {
            trackingRepository.legState.collect { session ->
                edit { it.copy(activeTracking = session) }
            }
        }

        // 观察当前数据源模式（只剩用户自行接入一种，保留给页面显示）
        viewModelScope.launch {
            settings.engineMode.collect { mode -> edit { it.copy(engineMode = mode) } }
        }

        // 用户在「我的 → 数据源」里改了接入配置：重拉附近站和收藏实时。跳过初值（启动时上面已经拉过）
        viewModelScope.launch {
            var lastSource = settings.customSource.value
            settings.customSource.collect { source ->
                if (source == lastSource) return@collect
                lastSource = source
                if (cityRepository != null) {
                    // 城市列表由 CityRepository 统一提供（切换数据源后的刷新由数据源切换流程 / 同步完成）
                    cityRepository.refreshFromStorage()
                } else {
                    loadSupportedCities(forceRefresh = true)
                }
                loadCityLines(settings.selectedCity.value)
                val state = _uiState.value
                loadNearbyStops(state.currentLat, state.currentLng)
                refreshFavoritesRealtime()
            }
        }

        // 首页右下角的「乘车码」按钮显不显示（「我的」里的开关）
        viewModelScope.launch {
            settings.showTransitCodeButton.collect { visible ->
                edit { it.copy(showTransitCodeButton = visible) }
            }
        }

        // 附近站线路排序（issue #56）：和站点页同一个开关
        viewModelScope.launch {
            settings.sortLinesByArrival.collect { enabled ->
                edit { it.copy(sortNearbyByArrival = enabled) }
            }
        }

        // 收藏栏仅显示当前城市（issue #61）
        viewModelScope.launch {
            settings.favoritesCurrentCityOnly.collect { enabled ->
                edit { it.copy(favoritesCurrentCityOnly = enabled) }
            }
        }

        // 静态缓存新鲜度（城市列表 / 本城线路）：数据来自离线缓存时界面标「离线缓存 · 更新于…」，
        // 后台刷新完成后仓库推 fromCache=false，标注自动消失
        viewModelScope.launch {
            realtime.cacheFreshness.collect { applyCacheFreshness(it) }
        }

        // 初始化加载支持的城市：生产环境统一从 CityRepository 读取当前生效数据（基线 / 快照），
        // 切换版本或同步完成后 activeCities 发射新列表，城市选择器随之刷新
        val cityRepo = cityRepository
        if (cityRepo != null) {
            viewModelScope.launch {
                cityRepo.ensureLoaded()
                cityRepo.activeCities.collect { list ->
                    edit { it.copy(cities = list.ifEmpty { fallbackCities() }) }
                }
            }
            // 城市列表由 CityRepository 提供时，新鲜度也由它发布（快照/离线目录 → 「离线缓存 · 更新于…」，
            // 远端同步成功后自动撤掉；与 RealtimeRepository 的静态缓存同一套 SWR 语义）
            viewModelScope.launch {
                cityRepo.cacheFreshness.collect { freshness ->
                    edit { it.copy(citiesFreshness = freshness) }
                }
            }
        } else {
            loadSupportedCities()
        }

        // 位置隐私状态：同意 / 模式变化时同步附近站自动刷新，关闭或撤回时清除本地精确定位并退回城市中心
        viewModelScope.launch {
            var wasAuto = locationPrivacy.state.value.isAutoLocateEnabled
            var wasEnabled = locationPrivacy.state.value.isLocationEnabled
            locationPrivacy.state.collect { privacy ->
                syncNearbyAutoPolling()
                if (wasEnabled && !privacy.isLocationEnabled) {
                    onLocationDisabled()
                }
                if (!wasAuto && privacy.isAutoLocateEnabled && privacy.isLoaded && initialRefreshCompleted) {
                    // 用户刚在设置里切回 AUTO：立即补查一次（内部仍受 100 米位移阈值约束）
                    viewModelScope.launch { pollNearbyIfMoved() }
                }
                wasAuto = privacy.isAutoLocateEnabled
                wasEnabled = privacy.isLocationEnabled
            }
        }

        // 刷新 GPS 定位并加载附近站点和收藏实时状态
        refreshLocationAndNearby()

        // 公告 / 天气（数据源有这两个端点时才显示）
        loadCityExtras()
    }

    /** 页面事件（导航类在 [BusHomeRoute] 里处理，到不了这里） */
    fun onEvent(event: BusHomeEvent) {
        when (event) {
            BusHomeEvent.Refresh -> refresh()
            BusHomeEvent.RetryLocation -> refreshLocationAndNearby()
            is BusHomeEvent.SetNearbySortByArrival -> settings.setSortLinesByArrival(event.enabled)
            is BusHomeEvent.SetFavoritesCurrentCityOnly -> settings.setFavoritesCurrentCityOnly(event.enabled)
            BusHomeEvent.ToggleFavoritesExpanded -> edit { it.copy(isFavoritesExpanded = !it.isFavoritesExpanded) }
            is BusHomeEvent.StopTracking -> stopTracking(event.sessionId, event.watchLineId)
            is BusHomeEvent.SelectGroup -> selectGroup(event.groupId)
            BusHomeEvent.TransitCodeClicked -> onTransitCodeClicked()
            is BusHomeEvent.TransitCodeChosen -> onTransitCodeChosen(event.provider, event.saveAsDefault)
            BusHomeEvent.TransitCodeSheetDismissed -> edit { it.copy(isTransitCodeSheetOpen = false) }
            BusHomeEvent.OpenNotices -> edit { it.copy(isNoticeSheetOpen = true) }
            BusHomeEvent.CloseNotices -> edit { it.copy(isNoticeSheetOpen = false) }
            // 顶栏「公告」入口是导航事件，已在 BusHomeRoute 里拦掉；这里保持无状态变更
            BusHomeEvent.OpenNoticeList -> Unit
            is BusHomeEvent.MessageShown -> onMessageShown(event.id)
            is BusHomeEvent.ReadAloud -> readAloud(event.text)
            BusHomeEvent.OpenCityPicker -> setCityPickerOpen(true)
            BusHomeEvent.CloseCityPicker -> setCityPickerOpen(false)
            is BusHomeEvent.CitySearchChanged -> updateCitySearchQuery(event.query)
            is BusHomeEvent.ProvinceSelected -> selectProvince(event.province)
            is BusHomeEvent.CitySelected -> selectCity(event.city)
            BusHomeEvent.RelocateCity -> refreshLocationAndNearby(switchCity = true)
            BusHomeEvent.OpenLocationSettings -> systemSettings.openLocationSettings()
            BusHomeEvent.OpenAppSettings -> systemSettings.openAppSettings()
            BusHomeEvent.OpenSearch,
            BusHomeEvent.OpenMetro,
            is BusHomeEvent.OpenLine,
            is BusHomeEvent.OpenStop,
            is BusHomeEvent.OpenRoute,
            BusHomeEvent.EditFavorites,
            BusHomeEvent.CreateRoute,
            BusHomeEvent.OpenSettings, BusHomeEvent.OpenDataSource -> Unit
        }
    }

    private fun fallbackCities(): List<TransitCity> = StandardCityCatalog.fallbackCities()

    /** 城市图标（数据源声明了图片域名才有）；失败返回 null，不打扰用户 */
    suspend fun loadCityLogoBytes(url: String): ByteArray? = realtime.fetchAsset(url)

    private fun loadSupportedCities(forceRefresh: Boolean = false) {
        viewModelScope.launch {
            val result = realtime.getSupportedCities(forceRefresh)
            val list = result.getOrNull()
            if (!list.isNullOrEmpty()) {
                val freshness = realtime.cacheFreshness.value[CacheFreshnessKeys.CITIES]
                edit { it.copy(cities = list, citiesFreshness = freshness) }
            } else {
                edit { it.copy(cities = fallbackCities()) }
            }
        }
    }

    /** 把仓库的缓存新鲜度映射到首页：城市列表 + 当前城市线路（换城市后旧城市的 key 自然不再命中） */
    private fun applyCacheFreshness(freshness: Map<String, CacheFreshness>) {
        edit { state ->
            state.copy(
                // 城市列表的新鲜度由 CityRepository 单独发布；它接管城市列表时不让旧静态表的映射覆盖
                citiesFreshness = if (cityRepository != null) state.citiesFreshness else freshness[CacheFreshnessKeys.CITIES],
                cityLinesFreshness = freshness[CacheFreshnessKeys.cityLines(state.currentCity)]
            )
        }
    }

    /**
     * 刷新定位并加载附近站点
     */
    fun refreshLocationAndNearby(switchCity: Boolean = false) {
        refresh(switchCity)
    }

    /**
     * 回到前台时调用：上次定位失败、且失败的原因已经变了，就静默再定位一次（issue #34）。
     *
     * 「原因变了」= 用户去系统设置里把那一层补上了（没授权→授权了、总开关关着→开了）。
     * 原因没变就不重试：每次从搜索页返回都空转 4.5 秒定位窗口、再打一次附近站，纯属白烧电。
     */
    fun retryLocationIfFailed() {
        val state = _uiState.value
        val issue = state.locationIssue ?: return
        if (state.isLocating || state.isRefreshing) return
        if (diagnoseLocationIssue() == issue) return
        refresh()
    }

    /**
     * [locationRepository.bestFix] 没给定位时，分清是哪一层的锅（提示文案和按钮都为它服务）。
     *
     * 顺序不能反：没授权时说「手机定位服务未开启」是误导（用户第一件事该是授权）；
     * 两层都正常时才是「这一轮没取到」。
     */
    private fun diagnoseLocationIssue(): LocationIssue = when {
        !locationRepository.hasPermission() -> LocationIssue.PermissionMissing
        !locationRepository.isSystemLocationEnabled() -> LocationIssue.ServiceDisabled
        else -> LocationIssue.Unavailable
    }

    private fun loadNearbyStops(
        lat: Double,
        lng: Double,
        cityOverride: TransitCity? = null,
        showLoading: Boolean = true,
        keepOnFailure: Boolean = false
    ) {
        viewModelScope.launch {
            val seq = ++nearbySeq
            if (showLoading) {
                edit { it.copy(isLoadingNearby = true, nearbyError = null) }
            }
            val targetCity = cityOverride ?: _uiState.value.currentCity
            val result = realtime.getNearbyStops(targetCity, lat, lng, limit = NEARBY_STOPS_LIMIT)
            val stops = result.getOrNull()
            // 期间又发了更新的附近站请求（换城市、刷新）：这份过时了
            if (seq != nearbySeq) return@launch
            edit { state ->
                val nextStops = when {
                    stops != null -> stops
                    keepOnFailure && state.nearbyStops.isNotEmpty() -> state.nearbyStops
                    else -> emptyList()
                }
                state.copy(
                    nearbyStops = nextStops,
                    nearbyError = if (result.isFailure && nextStops.isEmpty()) {
                        formatNearbyError(result.exceptionOrNull())
                    } else {
                        null
                    },
                    isLoadingNearby = false
                )
            }
        }
    }

    private fun refreshFavoritesRealtime() {
        viewModelScope.launch {
            val result = realtime.refreshFavoritesRealtime()
            val map = result.getOrNull().orEmpty()
            if (map.isNotEmpty()) {
                edit { it.copy(favoritesRealtime = map) }
            }
        }
    }

    /**
     * 整体刷新（重新定位、刷新附近公交与收藏线路实时到站）
     *
     * @param switchCity 为 true 时把城市切到定位城市（仅城市弹窗里的「重新定位」使用）。
     * 启动、授权、下拉刷新等自动场景传 false：只更新坐标，不覆盖用户已选的城市（Issue #6）。
     * 从未存过城市（首次安装）时，即使传 false 也会切到定位城市。
     */
    fun refresh(switchCity: Boolean = false) {
        viewModelScope.launch {
            edit { it.copy(isRefreshing = true, isLocating = true, locationIssue = null) }
            val canLocate = locationPrivacy.state.value.isLocationEnabled

            val favJob = launch {
                val favResult = realtime.refreshFavoritesRealtime()
                edit { it.copy(favoritesRealtime = favResult.getOrNull().orEmpty()) }
            }

            // 公告 / 天气跟着下拉刷新走，但按 TTL 复用（不会每次刷新都打这两个接口）
            loadCityExtras()

            // 不切城市时附近站只看已选城市，和逆地理无关；要切城市就得先等定位和逆地理定下城市
            val keepCity = !switchCity && settings.hasSavedCity.value

            // 关闭定位 / 未同意：绝不调用 bestFix、绝不外发 GPS，直接用当前城市中心点
            val gpsLocation = if (canLocate) locationRepository.bestFix(forceFresh = true) else null

            val nearbyJob = launch {
                var resolveJob: Deferred<TransitCity?>? = null
                val (lat, lng, targetCity) = if (gpsLocation != null) {
                    val lat = gpsLocation.lat
                    val lng = gpsLocation.lng
                    userLocationStore.updateUserLocation(lat, lng)
                    // 带精度与定位时刻喂给换乘引擎，过期 / 不准的定位不参与下车站判定
                    trackingController.updateUserFix(gpsLocation)

                    if (keepCity) {
                        // 保留用户已选城市；逆地理只为记下定位城市供城市弹窗展示「定位: X」，和附近站同时发
                        edit {
                            it.copy(
                                currentLat = lat,
                                currentLng = lng,
                                isLocating = false,
                                locationIssue = null
                            )
                        }
                        resolveJob = async {
                            resolveCityOrNull(lat, lng)?.also { resolved ->
                                edit { it.copy(locatedCity = resolved) }
                            }
                        }
                        // 等 GPS 的这几秒里用户可能换了城市：以现在的为准
                        Triple(lat, lng, settings.selectedCity.value)
                    } else {
                        val resolvedCity = resolveCityOrNull(lat, lng)
                        if (resolvedCity != null) {
                            val previousCity = _uiState.value.currentCity
                            edit {
                                it.copy(
                                    currentCity = resolvedCity,
                                    locatedCity = resolvedCity,
                                    selectedProvince = resolvedCity.province.ifBlank {
                                        ProvinceCityCatalog.inferProvince(
                                            resolvedCity.cityName,
                                            resolvedCity.cityCode
                                        )
                                    },
                                    isCityPickerOpen = if (switchCity) false else it.isCityPickerOpen,
                                    currentLat = lat,
                                    currentLng = lng,
                                    isLocating = false,
                                    locationIssue = null
                                )
                            }
                            notifyCitySwitched(previousCity, resolvedCity)
                            settings.selectCity(resolvedCity)
                            loadCityLines(resolvedCity)
                            Triple(lat, lng, resolvedCity)
                        } else {
                            edit {
                                it.copy(
                                    currentLat = lat,
                                    currentLng = lng,
                                    isLocating = false,
                                    locationIssue = null
                                )
                            }
                            Triple(lat, lng, settings.selectedCity.value)
                        }
                    }
                } else {
                    val currentCity = _uiState.value.currentCity
                    val state = _uiState.value
                    val center = ProvinceCityCatalog.getCityCenterCoordinates(currentCity.cityName)
                    if (!canLocate) {
                        // 关闭定位 / 未同意：坐标固定为当前城市中心；不提示权限/服务异常（不是故障，是用户选择）
                        edit {
                            it.copy(
                                currentLat = center.first,
                                currentLng = center.second,
                                locatedCity = null,
                                isLocating = false,
                                locationIssue = null
                            )
                        }
                        Triple(center.first, center.second, currentCity)
                    } else {
                        val lat = if (state.currentLat > 0.0) state.currentLat else center.first
                        val lng = if (state.currentLng > 0.0) state.currentLng else center.second
                        edit {
                            it.copy(
                                currentLat = lat,
                                currentLng = lng,
                                isLocating = false,
                                locationIssue = diagnoseLocationIssue()
                            )
                        }
                        Triple(lat, lng, currentCity)
                    }
                }

                val seq = ++nearbySeq
                val firstResult = realtime.getNearbyStops(targetCity, lat, lng, limit = NEARBY_STOPS_LIMIT)
                if (gpsLocation != null && firstResult.isSuccess) {
                    nearbyFixAnchor = NearbyFixAnchor(targetCity.cityId, targetCity.cityName, lat, lng)
                }
                var lastResult = firstResult
                var stops = firstResult.getOrNull().orEmpty()

                // 人不在已选城市（如出差在外）时，GPS 坐标查不到该城市的站点：改用已选城市中心点再查一次
                if (stops.isEmpty() && gpsLocation != null) {
                    resolveJob?.await()
                    if (!targetCity.matchesCity(_uiState.value.locatedCity)) {
                        val center = ProvinceCityCatalog.findCityCenterCoordinates(targetCity.cityName)
                        if (center != null) {
                            val fallbackResult = realtime.getNearbyStops(targetCity, center.first, center.second, limit = NEARBY_STOPS_LIMIT)
                            lastResult = fallbackResult
                            stops = fallbackResult.getOrNull().orEmpty()
                            edit { it.copy(currentLat = center.first, currentLng = center.second) }
                        }
                    }
                }

                // 期间用户换了城市（换城市会另查一次附近站）：这份不要了
                if (seq != nearbySeq) return@launch
                val errorText = if (lastResult.isFailure && stops.isEmpty()) {
                    formatNearbyError(lastResult.exceptionOrNull())
                } else {
                    null
                }
                edit { state ->
                    val nextStops = when {
                        lastResult.isSuccess -> stops
                        // 关闭定位 / 未同意时保留已有展示，不因一次城市中心查询失败就清空
                        !canLocate && state.nearbyStops.isNotEmpty() -> state.nearbyStops
                        else -> stops
                    }
                    state.copy(
                        nearbyStops = nextStops,
                        nearbyError = errorText.takeIf { nextStops.isEmpty() },
                        isLoadingNearby = false
                    )
                }
                // 没连上网时附近站会空着：说一句，不然看着像「附近没站」
                if (errorText != null) {
                    addMessage(NEARBY_FAILED, elderText = NEARBY_FAILED_ELDER)
                }
            }

            favJob.join()
            nearbyJob.join()
            edit { it.copy(isRefreshing = false, isLocating = false, isLoadingNearby = false) }
            lastRealtimeRefreshAtMs = elapsedRealtimeMillis()
            initialRefreshCompleted = true
        }
    }

    private fun formatNearbyError(error: Throwable?): String {
        val detail = error?.message?.trim().orEmpty()
        return if (detail.isNotEmpty()) "附近站加载失败：$detail" else NEARBY_FAILED
    }

    private suspend fun resolveCityOrNull(lat: Double, lng: Double): TransitCity? = try {
        realtime.resolveCityByLocation(lat, lng).getOrNull()
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Exception) {
        null
    }

    /**
     * 设置轮询是否激活（由 [BusHomeRoute] 的 `LifecycleStartEffect` 调：首页 entry 在组合里且 ≥ STARTED 时为 true）。
     * 从暂停恢复时，若距上次刷新已超过一个轮询周期，立即补刷一次，而不是再等一个完整周期。
     */
    fun setPollingActive(active: Boolean) {
        val resuming = active && !pollingCoordinator.isPollingActive
        pollingCoordinator.setActive(active)
        syncNearbyAutoPolling()
        if (!active) {
            catchUpPollJob?.cancel()
            catchUpPollJob = null
            return
        }
        if (resuming && locationPrivacy.state.value.isAutoLocateEnabled) {
            // 回到前台且处于 AUTO：立即按位移阈值补查一次附近站（3 秒轮询仍只刷收藏实时）
            viewModelScope.launch { pollNearbyIfMoved() }
        }
        val lastRefresh = lastRealtimeRefreshAtMs
        if (resuming && lastRefresh > 0L &&
            elapsedRealtimeMillis() - lastRefresh >= POLLING_INTERVAL_MS &&
            catchUpPollJob?.isActive != true
        ) {
            catchUpPollJob = viewModelScope.launch { pollRealtimeOnce() }
        }
    }

    /**
     * 暂停后台轮询，安全取消当前轮询 Job
     */
    fun pausePolling() {
        pollingCoordinator.pause()
        nearbyPollingCoordinator.pause()
    }

    /**
     * 恢复/启动后台轮询（幂等，避免重复启动）
     */
    fun resumePolling() {
        pollingCoordinator.resume()
        syncNearbyAutoPolling()
    }

    fun setCityPickerOpen(isOpen: Boolean) {
        var provinceToProbe: String? = null
        edit {
            val defaultProvince = if (isOpen) {
                it.currentCity.province.ifBlank { ProvinceCityCatalog.inferProvince(it.currentCity.cityName) }
            } else {
                it.selectedProvince
            }
            if (isOpen) provinceToProbe = defaultProvince
            it.copy(isCityPickerOpen = isOpen, citySearchQuery = "", selectedProvince = defaultProvince)
        }
        provinceToProbe?.let(::probeUnreachableCities)
    }

    /**
     * 载入当前城市的全部线路。
     *
     * 当数据源支持 `listAllLines`（例如线路较少的县级市）时，首页直接铺开比让用户先搜更合理；
     * 不支持时会返回空表，首页不显示该区域。
     */
    private fun loadCityLines(city: TransitCity = _uiState.value.currentCity) {
        val generation = ++cityLinesGeneration
        viewModelScope.launch {
            // 换了城市 / 重新加载：先撤掉上一个城市的缓存标注，结果回来再按本次新鲜度写回
            edit { it.copy(isLoadingCityLines = true, cityLinesFreshness = null) }
            // 一条线路一行；正反方向都有的提示「⇄」，进详情可以换向。
            // 有线路号（1路、2路…）的按号码升序排在前面，没编号的按名字排在后面。
            val lines = realtime.listAllLines(city).getOrNull().orEmpty()
                .sortedWith(compareBy({ routeNumberOrderOf(it.name) }, { it.name }))
            val ui = lines.mapNotNull { summary ->
                val direction = summary.primaryDirection ?: return@mapNotNull null
                CityLineUi(
                    key = summary.name,
                    lineName = summary.name,
                    startStop = direction.startStop,
                    endStop = direction.endStop,
                    isBidirectional = summary.directions.size > 1,
                    open = LineTarget(
                        cityId = city.cityId,
                        lineId = direction.lineId,
                        targetOrder = 1,
                        stopId = "",
                        source = direction.source,
                        lineName = summary.name
                    )
                )
            }
            // 已有更新的一次加载（又切了城市 / 数据源）：这份结果过期，丢弃，避免旧城市的线路盖掉新城市
            if (generation != cityLinesGeneration) return@launch
            val freshness = realtime.cacheFreshness.value[CacheFreshnessKeys.cityLines(city)]
            edit { it.copy(cityLines = ui, isLoadingCityLines = false, cityLinesFreshness = freshness) }
        }
    }

    /**
     * 拉当前城市的公告和天气（数据源支持时）。各自按 TTL 缓存：公告 10 分钟、天气 30 分钟，
     * 换城市 / 换数据源立即作废；失败时保留上一次的结果，不闪没。
     */
    private fun loadCityExtras(city: TransitCity = _uiState.value.currentCity) {
        val key = extrasKeyOf(city)
        if (key != extrasCacheKey) {
            extrasCacheKey = key
            weatherFetchedAtMs = -1L
            noticesFetchedAtMs = -1L
            edit { it.copy(cityWeather = null, notices = emptyList(), isNoticeSheetOpen = false) }
        }
        val now = elapsedRealtimeMillis()
        if (weatherFetchedAtMs < 0 || now - weatherFetchedAtMs >= WEATHER_CACHE_TTL_MS) {
            weatherFetchedAtMs = now
            viewModelScope.launch {
                val result = realtime.getWeather(city)
                if (extrasCacheKey == key && result.isSuccess) {
                    edit { it.copy(cityWeather = result.getOrNull()) }
                }
            }
        }
        if (noticesFetchedAtMs < 0 || now - noticesFetchedAtMs >= NOTICES_CACHE_TTL_MS) {
            noticesFetchedAtMs = now
            viewModelScope.launch {
                val result = realtime.getNotices(city)
                if (extrasCacheKey == key && result.isSuccess) {
                    edit { it.copy(notices = result.getOrNull().orEmpty()) }
                }
            }
        }
    }

    private fun extrasKeyOf(city: TransitCity): String =
        "${settings.engineMode.value.name}|${city.cityId}|${city.cityName}|${city.cityCode.orEmpty()}"

    /** 线路名开头的「1路」「10路」取出数字用于排序；没编号的排到最后 */
    private fun routeNumberOrderOf(lineName: String): Int {
        val match = ROUTE_NUMBER_PREFIX_REGEX.find(lineName.trim()) ?: return Int.MAX_VALUE
        return match.groupValues[1].toIntOrNull() ?: Int.MAX_VALUE
    }

    /** 探测当前省里哪些城市数据源不可达（结果只用于在选择器里标「离线」） */
    private fun probeUnreachableCities(province: String) {
        viewModelScope.launch {
            val cities = _uiState.value.cities.filter {
                it.province.ifBlank { ProvinceCityCatalog.inferProvince(it.cityName) } == province
            }
            val offline = realtime.unreachableCities(cities)
            edit { it.copy(unreachableCityNames = offline) }
        }
    }

    fun updateCitySearchQuery(query: String) {
        edit { it.copy(citySearchQuery = query) }
    }

    fun selectProvince(province: String) {
        edit { it.copy(selectedProvince = province) }
        probeUnreachableCities(province)
    }

    fun selectCity(city: TransitCity) {
        // 点了当前已选中的城市：只关城市弹窗，不弹「已切换」提示，也不重拉数据
        if (city.matchesCity(_uiState.value.currentCity)) {
            edit { it.copy(isCityPickerOpen = false) }
            return
        }
        viewModelScope.launch {
            val state = _uiState.value
            val previousCity = state.currentCity
            if (city.matchesCity(previousCity)) {
                edit { it.copy(isCityPickerOpen = false) }
                return@launch
            }
            val canLocate = locationPrivacy.state.value.isLocationEnabled
            val isLocated = canLocate && city.matchesCity(state.locatedCity)
            val coords = if (isLocated) {
                // 优先用真实 GPS 坐标：当前坐标可能已回退为其他城市的中心点
                userLocationStore.userLocation.value ?: Pair(state.currentLat, state.currentLng)
            } else {
                ProvinceCityCatalog.getCityCenterCoordinates(city.cityName)
            }
            // 手动选了非定位城市：附近站走城市中心，下一次 AUTO 刷新按新城市重新请求
            if (!isLocated) nearbyFixAnchor = null

            edit {
                it.copy(
                    currentCity = city,
                    selectedProvince = city.province.ifBlank {
                        ProvinceCityCatalog.inferProvince(city.cityName, city.cityCode)
                    },
                    isCityPickerOpen = false,
                    citySearchQuery = "",
                    currentLat = coords.first,
                    currentLng = coords.second
                )
            }
            notifyCitySwitched(previousCity, city)
            settings.selectCity(city)
            // 显式按新城市重拉「本城全部线路」：selectedCity 收集器会因 currentCity 已先行更新而跳过，
            // 数据源没变时引擎收集器也不触发，不主动拉就会一直显示上一个城市的线路
            loadCityLines(city)
            loadCityExtras(city)
            loadNearbyStops(coords.first, coords.second, cityOverride = city)
            refreshFavoritesRealtime()
        }
    }

    /** 分组 chips：null =「全部」；不存在的分组当「全部」 */
    fun selectGroup(groupId: String?) {
        edit { state ->
            val valid = groupId?.takeIf { id -> state.favoriteGroups.any { it.id == id } }
            state.copy(selectedGroupId = valid)
        }
    }

    /**
     * 一张追踪卡上的「结束」：只停这一项，别的追踪继续。
     * @param watchLineId 一起等里的哪一条线（只去掉这条）；null = 结束整份会话
     */
    fun stopTracking(sessionId: String, watchLineId: String? = null) {
        try {
            if (watchLineId != null) {
                trackingController.removeWatchLine(sessionId, watchLineId)
            } else {
                trackingController.stopTracking(sessionId)
            }
        } catch (_: Exception) {
        }
    }

    /** 点「乘车码」：选了平台就直接打开；「每次询问」才弹选择（v3，不藏在长按里） */
    fun onTransitCodeClicked() {
        when (val provider = settings.preferredTransitCodeProvider.value) {
            TransitCodeProvider.ASK_ALWAYS -> edit { it.copy(isTransitCodeSheetOpen = true) }
            else -> transitCodeLauncher.open(provider)
        }
    }

    /** 在选择弹层里选了平台；勾了「以后都用这个」就记成默认 */
    fun onTransitCodeChosen(provider: TransitCodeProvider, saveAsDefault: Boolean) {
        edit { it.copy(isTransitCodeSheetOpen = false) }
        if (provider == TransitCodeProvider.ASK_ALWAYS) return
        if (saveAsDefault) {
            viewModelScope.launch { settings.setPreferredTransitCodeProvider(provider) }
        }
        // 打不开（没装）时 Android 实现自己会弹 Toast，这里不再重复提示
        transitCodeLauncher.open(provider)
    }

    fun onMessageShown(id: Long) {
        edit { state -> state.copy(userMessages = state.userMessages.filterNot { it.id == id }) }
    }

    private fun addMessage(text: String, elderText: String? = null) {
        val id = nextMessageId++
        edit { state -> state.copy(userMessages = state.userMessages + UserMessage(id, text, elderText)) }
    }

    /** 读一张卡片的到站；手机读不了时给一条提示 */
    private fun readAloud(text: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            if (!announcer.speak(text)) addMessage(TTS_UNAVAILABLE_MESSAGE)
        }
    }

    override fun onCleared() {
        super.onCleared()
        pausePolling()
    }

    companion object {
        private val ROUTE_NUMBER_PREFIX_REGEX = Regex("^(\\d+)路")

        /** 附近站固定 6 个（v3：删掉「附近站数」设置） */
        const val NEARBY_STOPS_LIMIT = 6
        const val POLLING_INTERVAL_MS = 3_000L

        /** 公告 10 分钟、天气 30 分钟内复用上次结果（和官方 H5 的请求频率相当） */
        const val NOTICES_CACHE_TTL_MS = 10 * 60_000L
        const val WEATHER_CACHE_TTL_MS = 30 * 60_000L

        const val NEARBY_FAILED = "附近站没刷出来，下拉再试一次"

        /** 长辈首页没有下拉刷新：附近站空着时下面有「重新定位」按钮（第 32 步遗留） */
        const val NEARBY_FAILED_ELDER = "附近站没刷出来，点下面的「重新定位」再试一次"
    }
}
