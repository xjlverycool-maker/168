package com.trackr.feature.weather

import com.trackr.core.data.repository.CityCatalogRepository
import com.trackr.core.data.repository.InMemoryLocationPrivacyRepository
import com.trackr.core.data.repository.LocationConsentRequester
import com.trackr.core.data.repository.LocationPrivacyRepository
import com.trackr.core.data.repository.MutableLocationConsentRequester
import com.trackr.core.data.repository.LocationRepository
import com.trackr.core.data.repository.grantedLocationPrivacyRepository
import com.trackr.core.domain.privacy.LocationPrivacyDefaults
import com.trackr.core.domain.privacy.NearbyLocateMode
import com.trackr.core.data.repository.SettingsRepository
import com.trackr.core.model.UserFix
import com.trackr.core.network.weather.AmapCoordinate
import com.trackr.core.network.weather.AmapRegeoResult
import com.trackr.core.network.weather.AqiDescription
import com.trackr.core.network.weather.AqiPair
import com.trackr.core.network.weather.AirQuality
import com.trackr.core.network.weather.CachedWeatherRepository
import com.trackr.core.network.weather.CaiyunLifeIndexResponse
import com.trackr.core.network.weather.CaiyunVehicleLimitResponse
import com.trackr.core.network.weather.CaiyunWeatherResponse
import com.trackr.core.network.weather.CityCatalog
import com.trackr.core.network.weather.DailySkycon
import com.trackr.core.network.weather.DailyWeather
import com.trackr.core.network.weather.GeoPlace
import com.trackr.core.network.weather.LifeIndexEntry
import com.trackr.core.network.weather.LifeIndexResult
import com.trackr.core.network.weather.RealtimeWeather
import com.trackr.core.network.weather.ResolvedLocation
import com.trackr.core.network.weather.VehicleLimitDay
import com.trackr.core.network.weather.VehicleLimitRule
import com.trackr.core.network.weather.WeatherAlertBlock
import com.trackr.core.network.weather.WeatherApi
import com.trackr.core.network.weather.WeatherCity
import com.trackr.core.network.weather.WeatherException
import com.trackr.core.network.weather.WeatherReport
import com.trackr.core.network.weather.WeatherResult
import com.trackr.core.network.weather.Wind
import com.trackr.core.testing.FakeClock
import com.trackr.core.testing.FakeLocationRepository
import com.trackr.core.testing.FakeSettingsRepository
import com.trackr.core.testing.MainDispatcherHolder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class WeatherViewModelTest {

    private val main = MainDispatcherHolder()

    private val catalog = CityCatalog(
        listOf(
            WeatherCity(
                id = "076", name = "西安", pinyin = "XiAn", province = "陕西",
                lat = 34.27, lng = 108.94, hot = true,
            ),
            WeatherCity(
                id = "027", name = "北京", pinyin = "BeiJing", province = "北京",
                lat = 39.92, lng = 116.38, hot = true,
            ),
            WeatherCity(
                id = "034", name = "上海", pinyin = "ShangHai", province = "上海",
                lat = 31.24, lng = 121.47,
            ),
        ),
    )

    @BeforeTest
    fun setUp() {
        main.install()
    }

    @AfterTest
    fun tearDown() {
        main.reset()
    }

    // ---------- 冷启动与参数 ----------

    @Test
    fun coldStartUsesDefaultCityThenLoadsWeatherAndVehicleLimit() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        val vm = createVm(api)
        testScheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("076", state.location.id)
        assertEquals("西安", state.location.name)
        assertFalse(state.isLoading)
        assertFalse(state.isRefreshing)
        assertNull(state.errorMessage)
        assertEquals("西安晴", state.report?.current?.keypoint)
        assertEquals(listOf(108.94 to 34.27), api.reportCalls)
        assertEquals(listOf(108.94 to 34.27), api.vehicleCalls)
        assertEquals("076", state.selectedCityId)
        assertEquals("076", state.syncableCity?.id)
        assertEquals(listOf("西安", "北京"), state.hotCities.map { it.name })

        val loaded = assertIs<VehicleLimitUiState.Loaded>(state.vehicleLimitState)
        assertEquals("西安市", loaded.data.cityName)
        assertEquals("2024-12-16", loaded.data.date)
        assertEquals("3、8", loaded.data.rules.first().limitNumber)
        assertNull(loaded.data.emptyReason)
    }

    @Test
    fun cityIdArgSelectsCityCoordinates() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        val vm = createVm(api, args = WeatherArgs(cityId = "027"))
        testScheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("027", state.location.id)
        assertEquals("北京", state.location.name)
        assertEquals(listOf(116.38 to 39.92), api.reportCalls)
        assertTrue(api.nameCalls.isEmpty(), "已知城市不需要再解析名称")
        assertEquals("027", state.syncableCity?.id)
    }

    @Test
    fun coordinateArgsResolveNameAsynchronously() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        api.nameHandler = { _, _ -> ResolvedLocation(address = "雁塔区", source = "coord2text") }
        val vm = createVm(api, args = WeatherArgs(lng = 100.0, lat = 25.0))
        testScheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("custom", state.location.id)
        assertEquals("雁塔区", state.location.name)
        assertFalse(state.location.needsLabel)
        assertEquals(100.0, state.location.longitude)
        assertEquals(25.0, state.location.latitude)
        assertEquals(listOf(100.0 to 25.0), api.nameCalls)
        assertEquals(listOf(100.0 to 25.0), api.reportCalls)
        assertNull(state.selectedCityId)
        assertNull(state.syncableCity, "自定义坐标不视为离线目录城市")
        assertNotNull(state.report)
    }

    @Test
    fun coordinateArgWithNameKeepsGivenName() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        val vm = createVm(api, args = WeatherArgs(lng = 121.47, lat = 31.23, name = "上海外滩"))
        testScheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("custom", state.location.id)
        assertEquals("上海外滩", state.location.name)
        assertTrue(api.nameCalls.isEmpty())
        assertNull(state.syncableCity)
    }

    @Test
    fun gpsCallbackResolvesNearestCityAndReloads() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        val vm = createVm(api)
        testScheduler.advanceUntilIdle()

        vm.onGpsLocationResolved(longitude = 121.48, latitude = 31.24)
        testScheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("custom", state.location.id)
        assertEquals("上海", state.location.name)
        assertFalse(state.location.needsLabel)
        assertNull(state.syncableCity)
        assertEquals(listOf(108.94 to 34.27, 121.48 to 31.24), api.reportCalls)
        assertNotNull(state.report)
    }

    // ---------- 城市面板 ----------

    @Test
    fun citySheetSearchesAndSwitchingDropsStaleResponse() = runTest(main.dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val api = FakeWeatherApi()
        api.reportHandler = { lng, _ ->
            if (lng == 108.94) {
                gate.await()
                sampleReport(keypoint = "旧城市")
            } else {
                sampleReport(keypoint = "新城市")
            }
        }
        val vm = createVm(api)
        testScheduler.runCurrent() // 首次 report 卡在 gate

        vm.onEvent(WeatherEvent.OpenCitySheet)
        assertTrue(vm.uiState.value.isCitySheetOpen)
        assertEquals(3, vm.uiState.value.filteredCities.size)
        assertEquals("076", vm.uiState.value.selectedCityId)

        vm.onEvent(WeatherEvent.UpdateCityQuery("北京"))
        assertEquals(listOf("北京"), vm.uiState.value.filteredCities.map { it.name })
        vm.onEvent(WeatherEvent.UpdateCityQuery("xa"))
        assertEquals(listOf("西安"), vm.uiState.value.filteredCities.map { it.name })

        vm.onEvent(WeatherEvent.DismissCitySheet)
        assertFalse(vm.uiState.value.isCitySheetOpen)
        assertEquals("076", vm.uiState.value.location.id)

        vm.onEvent(WeatherEvent.OpenCitySheet)
        vm.onEvent(WeatherEvent.UpdateCityQuery(""))
        vm.onEvent(WeatherEvent.SelectCity(catalog.byId("027")!!))
        testScheduler.advanceUntilIdle()

        val switched = vm.uiState.value
        assertFalse(switched.isCitySheetOpen)
        assertEquals("", switched.citySearchQuery)
        assertEquals("027", switched.location.id)
        assertEquals("新城市", switched.report?.current?.keypoint)
        assertEquals("027", switched.syncableCity?.id)
        assertIs<VehicleLimitUiState.Loaded>(switched.vehicleLimitState)

        // 旧城市的响应这时才回来，必须被丢弃
        gate.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertEquals("027", vm.uiState.value.location.id)
        assertEquals("新城市", vm.uiState.value.report?.current?.keypoint)
        assertEquals(listOf(108.94 to 34.27, 116.38 to 39.92), api.reportCalls)
    }

    // ---------- 限行独立加载 ----------

    @Test
    fun vehicleLimitWithoutTodayEntryShowsNoInfo() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        api.vehicleHandler = { _, _ ->
            CaiyunVehicleLimitResponse(
                status = "ok",
                result = listOf(
                    VehicleLimitDay(
                        cityName = "西安市",
                        date = "2024-12-17",
                        limits = listOf(VehicleLimitRule(limitNumber = "4,9", limitTime = "7:00-20:00")),
                    ),
                ),
            )
        }
        val vm = createVm(api)
        testScheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertNotNull(state.report)
        assertNull(state.errorMessage)
        val loaded = assertIs<VehicleLimitUiState.Loaded>(state.vehicleLimitState)
        assertEquals(VehicleEmptyReason.NO_TODAY_INFO, loaded.data.emptyReason)
        assertEquals("西安", loaded.data.cityName)
        assertEquals("2024-12-16", loaded.data.date)
        assertTrue(loaded.data.rules.isEmpty())
    }

    @Test
    fun vehicleLimitFailureDegradesOnlyCardAndRetryRecovers() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        api.vehicleHandler = { _, _ -> throw WeatherException.Http(503) }
        val vm = createVm(api)
        val effects = collectEffects(vm)
        testScheduler.advanceUntilIdle()

        val degraded = vm.uiState.value
        assertNotNull(degraded.report, "限行失败不能阻断主天气")
        assertNull(degraded.errorMessage)
        assertFalse(degraded.isLoading)
        val error = assertIs<VehicleLimitUiState.Error>(degraded.vehicleLimitState)
        assertEquals("请求失败（HTTP 503）", error.message)
        assertTrue(effects.isEmpty(), "限行降级只在卡片内提示，不弹 Snackbar")

        api.vehicleHandler = { _, _ -> sampleVehiclePayload() }
        vm.onEvent(WeatherEvent.RetryVehicleLimit)
        testScheduler.advanceUntilIdle()

        val loaded = assertIs<VehicleLimitUiState.Loaded>(vm.uiState.value.vehicleLimitState)
        assertEquals("3、8", loaded.data.rules.first().limitNumber)
        assertEquals(2, api.vehicleCalls.size, "失败不缓存，重试会重新请求")
    }

    // ---------- 主报告错误与刷新 ----------

    @Test
    fun firstLoadFailureShowsErrorAndRefreshRecovers() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        api.reportHandler = { _, _ -> throw WeatherException.Http(502) }
        val vm = createVm(api)
        val effects = collectEffects(vm)
        testScheduler.advanceUntilIdle()

        val failed = vm.uiState.value
        assertNull(failed.report)
        assertFalse(failed.isLoading)
        assertFalse(failed.isRefreshing)
        assertEquals("请求失败（HTTP 502）", failed.errorMessage)
        assertIs<VehicleLimitUiState.Loading>(failed.vehicleLimitState)
        assertTrue(effects.isEmpty(), "首次加载失败用整页错误态，不发 Snackbar")

        api.reportHandler = { _, _ -> sampleReport(keypoint = "恢复了") }
        vm.onEvent(WeatherEvent.Refresh)
        testScheduler.advanceUntilIdle()

        val recovered = vm.uiState.value
        assertEquals("恢复了", recovered.report?.current?.keypoint)
        assertNull(recovered.errorMessage)
        assertFalse(recovered.isLoading)
        assertFalse(recovered.isRefreshing)
        assertIs<VehicleLimitUiState.Loaded>(recovered.vehicleLimitState)
    }

    @Test
    fun refreshFailureKeepsReportAndEmitsSnackbar() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        val vm = createVm(api)
        val effects = collectEffects(vm)
        testScheduler.advanceUntilIdle()
        val before = vm.uiState.value.report
        assertNotNull(before)

        api.reportHandler = { _, _ -> throw WeatherException.Network(RuntimeException("offline")) }
        vm.onEvent(WeatherEvent.Refresh)
        testScheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertNotNull(state.report)
        assertEquals(before.current.keypoint, state.report.current.keypoint)
        assertNull(state.errorMessage, "已有内容时刷新失败不退回整页错误")
        assertFalse(state.isLoading)
        assertFalse(state.isRefreshing)
        assertIs<VehicleLimitUiState.Loaded>(state.vehicleLimitState)
        assertEquals<List<WeatherSideEffect>>(
            listOf(WeatherSideEffect.ShowSnackbar("更新失败：网络异常，请检查网络后重试")),
            effects,
        )
    }

    @Test
    fun refreshForcesUpgradeAndUsesCacheAcrossCitySwitches() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        val vm = createVm(api)
        testScheduler.advanceUntilIdle()
        assertEquals(1, api.reportCalls.size)
        assertEquals(1, api.vehicleCalls.size)

        vm.onEvent(WeatherEvent.OpenCitySheet)
        vm.onEvent(WeatherEvent.SelectCity(catalog.byId("027")!!))
        testScheduler.advanceUntilIdle()
        assertEquals("027", vm.uiState.value.location.id)
        assertEquals(2, api.reportCalls.size)
        assertEquals(2, api.vehicleCalls.size)

        vm.onEvent(WeatherEvent.OpenCitySheet)
        vm.onEvent(WeatherEvent.SelectCity(catalog.byId("076")!!))
        testScheduler.advanceUntilIdle()
        assertEquals("076", vm.uiState.value.location.id)
        assertEquals(2, api.reportCalls.size, "30 分钟内切回同一坐标命中缓存")
        assertEquals(2, api.vehicleCalls.size, "限行同样命中缓存")
        assertIs<VehicleLimitUiState.Loaded>(vm.uiState.value.vehicleLimitState)

        vm.onEvent(WeatherEvent.Refresh)
        testScheduler.advanceUntilIdle()
        assertEquals(3, api.reportCalls.size, "下拉刷新 forceRefresh 绕过缓存")
        assertEquals(3, api.vehicleCalls.size)
    }

    // ---------- 定位 ----------

    @Test
    fun useMyLocationFailureEmitsSnackbarAndKeepsCity() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        val location = FakeLocationRepository(bestFixResult = null)
        val vm = createVm(api, locationRepository = location)
        val effects = collectEffects(vm)
        testScheduler.advanceUntilIdle()

        vm.onEvent(WeatherEvent.OpenCitySheet)
        vm.onEvent(WeatherEvent.RequestCurrentLocation)
        testScheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.isCitySheetOpen)
        assertFalse(state.isLocating)
        assertEquals("076", state.location.id)
        assertEquals(listOf(true), location.bestFixCalls)
        assertEquals<List<WeatherSideEffect>>(
            listOf(WeatherSideEffect.ShowSnackbar("定位不可用，请选择城市或检查定位权限")),
            effects,
        )
    }

    @Test
    fun useMyLocationReplacesLocationThenResolvesName() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        api.nameHandler = { _, _ -> ResolvedLocation(address = "黄浦区", source = "amap") }
        val location = FakeLocationRepository(
            bestFixResult = UserFix(lat = 31.24, lng = 121.47, accuracyMeters = 12f, elapsedMillis = 1_000L),
        )
        val vm = createVm(api, locationRepository = location)
        testScheduler.advanceUntilIdle()

        vm.onEvent(WeatherEvent.RequestCurrentLocation)
        testScheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.isLocating)
        assertEquals("current", state.location.id)
        assertEquals("黄浦区", state.location.name)
        assertFalse(state.location.needsLabel)
        assertEquals(121.47, state.location.longitude)
        assertEquals(31.24, state.location.latitude)
        assertNull(state.selectedCityId)
        assertNull(state.syncableCity)
        assertEquals(listOf(true), location.bestFixCalls)
        assertEquals(listOf(108.94 to 34.27, 121.47 to 31.24), api.reportCalls)
        assertEquals(121.47 to 31.24, api.nameCalls.last())
        assertNotNull(state.report)
        assertIs<VehicleLimitUiState.Loaded>(state.vehicleLimitState)
    }

    @Test
    fun catalogLoadFailureFallsBackToXianAndExplains() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        val vm = createVm(api, cityRepo = FailingCityRepo())
        val effects = collectEffects(vm)
        testScheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(WeatherLogic.FALLBACK_XIAN_LOCATION, state.location)
        assertEquals("西安", state.location.name)
        assertNull(state.selectedCityId)
        assertNull(state.syncableCity)
        assertTrue(state.hotCities.isEmpty())
        assertEquals(listOf(108.96799 to 34.073274), api.reportCalls)
        assertNotNull(state.report)
        assertEquals<List<WeatherSideEffect>>(
            listOf(WeatherSideEffect.ShowSnackbar("本地城市数据加载失败，用默认位置展示")),
            effects,
        )

        vm.onEvent(WeatherEvent.OpenCitySheet)
        assertFalse(vm.uiState.value.isCitySheetOpen)
        assertEquals(2, effects.size)
        assertEquals(
            WeatherSideEffect.ShowSnackbar("本地城市数据加载失败，请稍后重试"),
            effects[1],
        )
    }

    // ---------- 展开态与同步 ----------

    @Test
    fun toggleExpandAndSwitchCityResetsTransientUiState() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        val vm = createVm(api)
        testScheduler.advanceUntilIdle()

        vm.onEvent(WeatherEvent.ToggleLifeIndexExpand("RoadConditionIndex"))
        vm.onEvent(WeatherEvent.ToggleLifeIndexExpand("SportIndex"))
        assertEquals(setOf("RoadConditionIndex", "SportIndex"), vm.uiState.value.expandedLifeFields)
        vm.onEvent(WeatherEvent.ToggleLifeIndexExpand("RoadConditionIndex"))
        assertEquals(setOf("SportIndex"), vm.uiState.value.expandedLifeFields)

        vm.onEvent(WeatherEvent.ToggleAlertExpand(1))
        assertEquals(setOf(1), vm.uiState.value.expandedAlertIndices)
        vm.onEvent(WeatherEvent.ToggleAlertExpand(1))
        assertTrue(vm.uiState.value.expandedAlertIndices.isEmpty())

        vm.onEvent(WeatherEvent.ToggleLifeIndexExpand("RoadConditionIndex"))
        vm.onEvent(WeatherEvent.ToggleAlertExpand(0))
        vm.onEvent(WeatherEvent.SelectCity(catalog.byId("027")!!))
        testScheduler.advanceUntilIdle()

        val switched = vm.uiState.value
        assertEquals("027", switched.location.id)
        assertTrue(switched.expandedLifeFields.isEmpty())
        assertTrue(switched.expandedAlertIndices.isEmpty())
        assertFalse(switched.isCitySheetOpen)
    }

    @Test
    fun syncCityToBusPersistsSelectedCityAndEmitsEffects() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        val settings = FakeSettingsRepository()
        val vm = createVm(api, settingsRepository = settings)
        val effects = collectEffects(vm)
        testScheduler.advanceUntilIdle()

        val syncable = assertNotNull(vm.uiState.value.syncableCity)
        assertEquals("076", syncable.id)
        assertEquals("西安", syncable.name)

        vm.onEvent(WeatherEvent.SyncCityToBus(syncable))
        testScheduler.advanceUntilIdle()

        val selected = settings.selectedCity.value
        assertEquals("076", selected.cityId)
        assertEquals("西安", selected.cityName)
        assertEquals("XiAn", selected.pinyin)
        assertEquals("陕西", selected.province)
        assertTrue(selected.isHot)
        assertEquals(
            listOf(
                WeatherSideEffect.SyncCityToBusModule(syncable),
                WeatherSideEffect.ShowSnackbar("已同步「西安」到公交查询"),
            ),
            effects,
        )

        // 不在离线目录中的城市直接忽略，不弹提示也不改设置
        vm.onEvent(
            WeatherEvent.SyncCityToBus(
                WeatherCity("999", "不存在", "BuCunZai", "未知", lat = 0.0, lng = 0.0),
            )
        )
        testScheduler.advanceUntilIdle()
        assertEquals(2, effects.size)
        assertEquals("076", settings.selectedCity.value.cityId)
    }

    // ---------- 折叠展开与隐私定位模式 ----------

    @Test
    fun toggleHourlyAndDailyExpand_flipsStateAndResetsOnCitySwitch() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        val vm = createVm(api)
        testScheduler.advanceUntilIdle()

        assertFalse(vm.uiState.value.isHourlyExpanded)
        assertFalse(vm.uiState.value.isDailyExpanded)

        vm.onEvent(WeatherEvent.ToggleHourlyExpand)
        vm.onEvent(WeatherEvent.ToggleDailyExpand)
        assertTrue(vm.uiState.value.isHourlyExpanded)
        assertTrue(vm.uiState.value.isDailyExpanded)

        vm.onEvent(WeatherEvent.ToggleHourlyExpand)
        assertFalse(vm.uiState.value.isHourlyExpanded, "再次点击收起回默认 24 小时")

        vm.onEvent(WeatherEvent.SelectCity(catalog.byId("027")!!))
        testScheduler.advanceUntilIdle()
        assertFalse(vm.uiState.value.isDailyExpanded, "切换城市重置逐日展开态")
        assertFalse(vm.uiState.value.isHourlyExpanded)
    }

    @Test
    fun cycleLocateMode_rotatesAutoManualOff_andPersists() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        val privacy = grantedLocationPrivacyRepository(mode = NearbyLocateMode.AUTO)
        val vm = createVm(api, locationPrivacyRepository = privacy)
        val effects = collectEffects(vm)
        testScheduler.advanceUntilIdle()

        assertEquals(NearbyLocateMode.AUTO, vm.uiState.value.locateMode)
        assertTrue(vm.uiState.value.isLocationEnabled)

        vm.onEvent(WeatherEvent.CycleLocateMode)
        testScheduler.advanceUntilIdle()
        assertEquals(NearbyLocateMode.MANUAL, privacy.state.value.mode)
        assertEquals(NearbyLocateMode.MANUAL, vm.uiState.value.locateMode)
        assertTrue(vm.uiState.value.isLocationEnabled)

        vm.onEvent(WeatherEvent.CycleLocateMode)
        testScheduler.advanceUntilIdle()
        assertEquals(NearbyLocateMode.OFF, privacy.state.value.mode)
        assertEquals(NearbyLocateMode.OFF, vm.uiState.value.locateMode)
        assertFalse(vm.uiState.value.isLocationEnabled)
        assertTrue(effects.last() is WeatherSideEffect.ShowSnackbar)

        vm.onEvent(WeatherEvent.CycleLocateMode)
        testScheduler.advanceUntilIdle()
        assertEquals(NearbyLocateMode.AUTO, privacy.state.value.mode)
        assertTrue(vm.uiState.value.isLocationEnabled)
    }

    @Test
    fun cycleLocateMode_withoutConsentAndRequester_requestsConsentInsteadOfSnackbar() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        val privacy = InMemoryLocationPrivacyRepository(LocationPrivacyDefaults.INITIAL)
        val requester = MutableLocationConsentRequester()
        var consentRequests = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            requester.requests.collect { consentRequests++ }
        }
        val vm = createVm(api, locationPrivacyRepository = privacy, locationConsentRequester = requester)
        val effects = collectEffects(vm)
        testScheduler.advanceUntilIdle()

        assertEquals(NearbyLocateMode.OFF, vm.uiState.value.locateMode)
        assertFalse(vm.uiState.value.isLocationEnabled)

        vm.onEvent(WeatherEvent.CycleLocateMode)
        testScheduler.advanceUntilIdle()

        assertEquals(NearbyLocateMode.OFF, privacy.state.value.mode, "未同意时标签点击不能开启定位")
        assertFalse(vm.uiState.value.isLocationEnabled)
        assertEquals(1, consentRequests, "未同意时必须重新唤起位置明示告知，避免死锁")
        assertTrue(effects.isEmpty(), "告知弹窗已展示，不应再叠 Snackbar")
    }

    @Test
    fun cycleLocateMode_withoutConsentOrRequester_showsSnackbar() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        val privacy = InMemoryLocationPrivacyRepository(LocationPrivacyDefaults.INITIAL)
        val vm = createVm(api, locationPrivacyRepository = privacy)
        val effects = collectEffects(vm)
        testScheduler.advanceUntilIdle()

        vm.onEvent(WeatherEvent.CycleLocateMode)
        testScheduler.advanceUntilIdle()

        assertEquals(NearbyLocateMode.OFF, privacy.state.value.mode)
        assertEquals(
            listOf<WeatherSideEffect>(WeatherSideEffect.ShowSnackbar("需要先同意位置授权才能开启自动 / 手动定位")),
            effects,
        )
    }

    @Test
    fun locationDisabled_neverRequestsGps_andOnlyRequestsCityCenter() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        val location = FakeLocationRepository(
            bestFixResult = UserFix(lat = 31.24, lng = 121.47, accuracyMeters = 12f, elapsedMillis = 1_000L),
        )
        val privacy = InMemoryLocationPrivacyRepository(LocationPrivacyDefaults.INITIAL)
        val vm = createVm(api, locationRepository = location, locationPrivacyRepository = privacy)
        val effects = collectEffects(vm)
        testScheduler.advanceUntilIdle()

        vm.onEvent(WeatherEvent.RequestCurrentLocation)
        vm.onGpsLocationResolved(longitude = 121.47, latitude = 31.24)
        testScheduler.advanceUntilIdle()

        assertTrue(location.bestFixCalls.isEmpty(), "未同意 / 关闭定位时绝不读取设备 GPS")
        assertEquals("076", vm.uiState.value.location.id)
        assertEquals(listOf(108.94 to 34.27), api.reportCalls, "天气请求只带默认城市中心坐标")
        assertEquals(listOf(108.94 to 34.27), api.vehicleCalls)
        assertTrue(api.nameCalls.isEmpty())
        assertTrue(
            effects.contains(
                WeatherSideEffect.ShowSnackbar("定位已关闭，请直接选择城市，或在「我的 → 出行」开启定位")
            )
        )
    }

    // ---------- 地理编码瀑布流与生活指数联动 ----------

    @Test
    fun geoSearch_localHitNeverCallsRemote_andRemoteCandidatesShownAfterDebounce() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        api.searchGeoHandler = { _, _ ->
            listOf(GeoPlace("滴道区", "黑龙江省 鸡西市 滴道区", 45.349068, 130.844193))
        }
        val vm = createVm(api)
        testScheduler.advanceUntilIdle()

        vm.onEvent(WeatherEvent.OpenCitySheet)
        vm.onEvent(WeatherEvent.UpdateCityQuery("西安"))
        assertEquals(listOf("西安"), vm.uiState.value.filteredCities.map { it.name })
        testScheduler.advanceUntilIdle()
        assertTrue(api.geoSearchCalls.isEmpty(), "本地 494 城命中时不发远程请求")

        vm.onEvent(WeatherEvent.UpdateCityQuery("滴道"))
        testScheduler.advanceTimeBy(200)
        testScheduler.runCurrent()
        assertTrue(api.geoSearchCalls.isEmpty(), "250ms 防抖期内不请求远程")

        testScheduler.advanceUntilIdle()
        val state = vm.uiState.value
        assertTrue(state.filteredCities.isEmpty())
        assertEquals(listOf("滴道区"), state.geoSearchResults.map { it.name })
        assertEquals(130.844193, state.geoSearchResults.single().longitude)
        assertFalse(state.isGeoSearching)
        assertEquals(listOf("滴道" to 5), api.geoSearchCalls)
    }

    @Test
    fun geoSearch_failureSilentlyDegradesWithoutSnackbar() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        api.searchGeoHandler = { _, _ -> throw WeatherException.Http(503) }
        val vm = createVm(api)
        val effects = collectEffects(vm)
        testScheduler.advanceUntilIdle()

        vm.onEvent(WeatherEvent.OpenCitySheet)
        vm.onEvent(WeatherEvent.UpdateCityQuery("滴道"))
        testScheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state.geoSearchResults.isEmpty())
        assertFalse(state.isGeoSearching)
        assertTrue(state.isCitySheetOpen, "远程失败不关闭城市面板")
        assertTrue(effects.isEmpty(), "失败静默降级，不弹 Snackbar")
        assertEquals(1, api.geoSearchCalls.size)
    }

    @Test
    fun selectGeoPlace_switchesToCandidateCoordinatesAndClosesSheet() = runTest(main.dispatcher) {
        val place = GeoPlace("滴道区", "黑龙江省 鸡西市 滴道区", 45.349068, 130.844193)
        val api = FakeWeatherApi()
        api.searchGeoHandler = { _, _ -> listOf(place) }
        val vm = createVm(api)
        testScheduler.advanceUntilIdle()

        vm.onEvent(WeatherEvent.OpenCitySheet)
        vm.onEvent(WeatherEvent.UpdateCityQuery("滴道"))
        testScheduler.advanceUntilIdle()

        vm.onEvent(WeatherEvent.SelectGeoPlace(place))
        testScheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.isCitySheetOpen)
        assertEquals("", state.citySearchQuery)
        assertEquals("custom", state.location.id)
        assertEquals("滴道区", state.location.name)
        assertEquals(130.844193, state.location.longitude)
        assertEquals(45.349068, state.location.latitude)
        assertFalse(state.location.needsLabel)
        assertNull(state.syncableCity)
        assertEquals(130.844193 to 45.349068, api.reportCalls.last())
        assertNotNull(state.report)
    }

    @Test
    fun reverseGeo_prefersStarpluckerDistrictName_andFallsBackSilentlyToLegacy() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        api.reverseGeoHandler = { _, _ -> GeoPlace(name = "滴道区", address = "黑龙江省 鸡西市 滴道区") }
        api.nameHandler = { _, _ -> ResolvedLocation(address = "鸡西市", source = "coord2text") }
        val vm = createVm(api, args = WeatherArgs(lng = 130.844193, lat = 45.349068))
        testScheduler.advanceUntilIdle()

        assertEquals("滴道区", vm.uiState.value.location.name)
        assertEquals(listOf(130.844193 to 45.349068), api.reverseGeoCalls)
        assertEquals(listOf(130.844193 to 45.349068), api.nameCalls, "只读逆向与既有解析并发请求")

        val fallbackApi = FakeWeatherApi()
        fallbackApi.reverseGeoHandler = { _, _ -> throw WeatherException.Network(RuntimeException("geo down")) }
        fallbackApi.nameHandler = { _, _ -> ResolvedLocation(address = "鸡西市", source = "caiyun") }
        val fallbackVm = createVm(fallbackApi, args = WeatherArgs(lng = 130.844193, lat = 45.349068))
        testScheduler.advanceUntilIdle()

        assertEquals("鸡西市", fallbackVm.uiState.value.location.name)
        assertFalse(fallbackVm.uiState.value.location.needsLabel)
        assertNotNull(fallbackVm.uiState.value.report)
    }

    @Test
    fun reverseGeo_whenLocationPrivacyDisabled_skipsStarpluckerAndLegacyLookups() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        api.reverseGeoHandler = { _, _ -> GeoPlace(name = "滴道区") }
        api.nameHandler = { _, _ -> ResolvedLocation(address = "鸡西市", source = "caiyun") }
        val privacy = InMemoryLocationPrivacyRepository(LocationPrivacyDefaults.INITIAL)
        val vm = createVm(
            api,
            args = WeatherArgs(lng = 130.844193, lat = 45.349068),
            locationPrivacyRepository = privacy,
        )
        testScheduler.advanceUntilIdle()

        assertTrue(api.reverseGeoCalls.isEmpty(), "定位隐私未允许时不请求逆向地理编码")
        assertTrue(api.nameCalls.isEmpty())
        assertTrue(vm.uiState.value.location.needsLabel)
        assertNotNull(vm.uiState.value.report)
    }

    @Test
    fun lifeIndices_loadsIndependentlyAndDateSelectionSwitchesAdvice() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        val vm = createVm(api)
        testScheduler.advanceUntilIdle()

        val loaded = vm.uiState.value
        assertEquals(listOf(108.94 to 34.27), api.lifeCalls)
        assertEquals(listOf("2024-12-16", "2024-12-17"), loaded.report?.lifeDays?.map { it.dateKey })
        assertEquals("2024-12-16", loaded.selectedLifeDate)
        assertEquals("较冷", loaded.report?.life?.items?.first { it.field == "DressingIndex" }?.desc)

        vm.onEvent(WeatherEvent.SelectLifeDate("2024-12-17"))
        assertEquals("2024-12-17", vm.uiState.value.selectedLifeDate)
        val day2 = vm.uiState.value.report!!.life
        assertEquals("2024-12-17", day2.dateKey)
        assertEquals("建议穿羽绒服", day2.items.first { it.field == "DressingIndex" }.detail)
        assertEquals("雨雪路滑", day2.items.first { it.field == "RoadConditionIndex" }.detail)
        assertEquals("有降水", day2.items.first { it.field == "CarWashingIndex" }.detail)

        vm.onEvent(WeatherEvent.SelectLifeDate("2024-12-30"))
        val empty = vm.uiState.value.report!!.life
        assertTrue(empty.items.isEmpty(), "超出 15 天生活指数的日期显示空态")
        assertEquals("2024-12-30", empty.dateLabel)

        vm.onEvent(WeatherEvent.SelectLifeDate("2024-12-16"))
        assertEquals("较冷", vm.uiState.value.report!!.life.items.first { it.field == "DressingIndex" }.desc)
    }

    @Test
    fun lifeIndicesFailure_degradesSilentlyWithoutBlockingWeather() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        api.lifeHandler = { _, _ -> throw WeatherException.Http(503) }
        val vm = createVm(api)
        val effects = collectEffects(vm)
        testScheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertNotNull(state.report, "生活指数失败不能阻断主天气")
        assertNull(state.errorMessage)
        assertFalse(state.isLoading)
        assertTrue(state.report.lifeDays.isEmpty())
        assertTrue(state.report.life.items.isEmpty())
        assertTrue(effects.isEmpty(), "生活指数降级静默，不弹 Snackbar")
        assertEquals("西安晴", state.report.current.keypoint)
    }

    // ---------- 辅助 ----------

    private fun TestScope.createVm(
        api: FakeWeatherApi,
        args: WeatherArgs = WeatherArgs(),
        cityRepo: CityCatalogRepository = FakeCityRepo(catalog),
        locationRepository: LocationRepository? = null,
        settingsRepository: SettingsRepository? = null,
        clock: FakeClock = FakeClock(),
        locationPrivacyRepository: LocationPrivacyRepository? = null,
        locationConsentRequester: LocationConsentRequester? = null,
    ): WeatherViewModel = WeatherViewModel(
        repository = CachedWeatherRepository(
            weatherApi = api,
            clock = clock,
            scope = CoroutineScope(main.dispatcher + SupervisorJob()),
        ),
        cityCatalogRepository = cityRepo,
        locationRepository = locationRepository,
        args = args,
        placeRepository = null,
        settingsRepository = settingsRepository,
        locationPrivacyRepository = locationPrivacyRepository,
        locationConsentRequester = locationConsentRequester,
    )

    /** 用非受限测试调度器尽早开始收集一次性副作用，避免错过 Channel 缓冲里的事件。 */
    private fun TestScope.collectEffects(vm: WeatherViewModel): MutableList<WeatherSideEffect> {
        val effects = mutableListOf<WeatherSideEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.sideEffects.collect { effects += it }
        }
        return effects
    }

    // ---------- 测试替身 ----------

    private class FakeCityRepo(private val catalog: CityCatalog) : CityCatalogRepository {
        override suspend fun get(): CityCatalog = catalog
    }

    private class FailingCityRepo : CityCatalogRepository {
        override suspend fun get(): CityCatalog = throw IllegalStateException("cities.json missing")
    }

    private class FakeWeatherApi : WeatherApi {
        val reportCalls = mutableListOf<Pair<Double, Double>>()
        val lifeCalls = mutableListOf<Pair<Double, Double>>()
        val vehicleCalls = mutableListOf<Pair<Double, Double>>()
        val nameCalls = mutableListOf<Pair<Double, Double>>()
        val geoSearchCalls = mutableListOf<Pair<String, Int>>()
        val reverseGeoCalls = mutableListOf<Pair<Double, Double>>()

        var reportHandler: suspend (Double, Double) -> WeatherReport = { _, _ -> sampleReport() }
        var lifeHandler: suspend (Double, Double) -> CaiyunLifeIndexResponse = { _, _ -> sampleLifePayload() }
        var vehicleHandler: suspend (Double, Double) -> CaiyunVehicleLimitResponse = { _, _ -> sampleVehiclePayload() }
        var nameHandler: suspend (Double, Double) -> ResolvedLocation =
            { _, _ -> ResolvedLocation(address = "测试区", source = "coord2text") }
        var searchGeoHandler: suspend (String, Int) -> List<GeoPlace> = { _, _ -> emptyList() }
        var reverseGeoHandler: suspend (Double, Double) -> GeoPlace? = { _, _ -> null }

        override suspend fun report(longitude: Double, latitude: Double): WeatherReport {
            reportCalls += longitude to latitude
            return reportHandler(longitude, latitude)
        }

        override suspend fun weather(longitude: Double, latitude: Double): CaiyunWeatherResponse {
            reportCalls += longitude to latitude
            return reportHandler(longitude, latitude).weather
        }

        override suspend fun lifeIndices(longitude: Double, latitude: Double): CaiyunLifeIndexResponse {
            lifeCalls += longitude to latitude
            return lifeHandler(longitude, latitude)
        }

        override suspend fun searchGeo(keyword: String, limit: Int): List<GeoPlace> {
            geoSearchCalls += keyword to limit
            return searchGeoHandler(keyword, limit)
        }

        override suspend fun reverseGeo(longitude: Double, latitude: Double): GeoPlace? {
            reverseGeoCalls += longitude to latitude
            return reverseGeoHandler(longitude, latitude)
        }

        override suspend fun vehicleLimit(longitude: Double, latitude: Double): CaiyunVehicleLimitResponse {
            vehicleCalls += longitude to latitude
            return vehicleHandler(longitude, latitude)
        }

        override suspend fun locationName(longitude: Double, latitude: Double): ResolvedLocation {
            nameCalls += longitude to latitude
            return nameHandler(longitude, latitude)
        }

        override suspend fun coord2text(longitude: Double, latitude: Double): String =
            locationName(longitude, latitude).address

        override suspend fun amapRegeo(
            longitude: Double,
            latitude: Double,
            extensions: String,
            radius: Int?,
        ): AmapRegeoResult = throw WeatherException.Configuration("测试未配置高德 key")

        override suspend fun amapConvert(
            longitude: Double,
            latitude: Double,
            coordsys: String,
        ): List<AmapCoordinate> = emptyList()

        override suspend fun cities(): List<WeatherCity> = emptyList()
    }

    private companion object {
        // 2024-12-16T06:00:00Z = 2024-12-16 14:00 +08:00
        const val SERVER_TIME = 1_734_328_800L
        const val TZSHIFT = 28_800

        fun sampleReport(keypoint: String = "西安晴"): WeatherReport {
            val weather = CaiyunWeatherResponse(
                status = "ok",
                tzshift = TZSHIFT,
                timezone = "Asia/Shanghai",
                serverTime = SERVER_TIME,
                result = WeatherResult(
                    alert = WeatherAlertBlock(status = "ok", content = emptyList()),
                    realtime = RealtimeWeather(
                        temperature = 5.4,
                        apparentTemperature = 3.2,
                        humidity = 0.42,
                        skycon = "CLEAR_DAY",
                        visibility = 15.0,
                        wind = Wind(speed = 2.3, direction = 90.0),
                        airQuality = AirQuality(
                            aqi = AqiPair(chn = 42, usa = 33),
                            description = AqiDescription(chn = "优", usa = "Good"),
                        ),
                    ),
                    daily = DailyWeather(
                        temperature = emptyList(),
                        skycon = listOf(DailySkycon("2024-12-16", "CLEAR_DAY")),
                    ),
                    forecastKeypoint = keypoint,
                ),
            )
            return WeatherReport(weather, CaiyunLifeIndexResponse(status = "ok", result = LifeIndexResult()))
        }

        fun sampleLifePayload(): CaiyunLifeIndexResponse = CaiyunLifeIndexResponse(
            status = "ok",
            result = LifeIndexResult(
                DressingIndex = listOf(
                    LifeIndexEntry("2024-12-16T00:00:00+08:00", 3, "较冷", "建议穿薄外套"),
                    LifeIndexEntry("2024-12-17T00:00:00+08:00", 2, "寒冷", "建议穿羽绒服"),
                ),
                RoadConditionIndex = listOf(
                    LifeIndexEntry("2024-12-16T00:00:00+08:00", 4, "较适宜", "路面干燥"),
                    LifeIndexEntry("2024-12-17T00:00:00+08:00", 1, "不宜", "雨雪路滑"),
                ),
                CarWashingIndex = listOf(
                    LifeIndexEntry("2024-12-16T00:00:00+08:00", 3, "较适宜", "适合洗车"),
                    LifeIndexEntry("2024-12-17T00:00:00+08:00", 1, "不宜", "有降水"),
                ),
            ),
        )

        fun sampleVehiclePayload(): CaiyunVehicleLimitResponse = CaiyunVehicleLimitResponse(
            status = "ok",
            result = listOf(
                VehicleLimitDay(
                    cityName = "西安市",
                    date = "2024-12-16",
                    limits = listOf(
                        VehicleLimitRule(
                            limitNumber = "3,8",
                            limitTime = "7:00-20:00",
                            limitArea = "三环路以内",
                            limitRule = "尾号限行",
                        ),
                    ),
                ),
            ),
        )
    }
}
