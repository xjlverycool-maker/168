package com.trackr.feature.discover

import app.cash.turbine.test
import com.trackr.core.data.repository.CityCatalogRepository
import com.trackr.core.data.repository.DiscoverRepository
import com.trackr.core.data.repository.InMemoryWeatherPlaceRepository
import com.trackr.core.data.repository.LocationPrivacyRepository
import com.trackr.core.data.repository.WeatherPlace
import com.trackr.core.data.repository.WeatherPlaceKind
import com.trackr.core.data.repository.grantedLocationPrivacyRepository
import com.trackr.core.domain.privacy.NearbyLocateMode
import com.trackr.core.model.DiscoverContentItem
import com.trackr.core.model.DiscoverFeed
import com.trackr.core.model.DiscoverHotItem
import com.trackr.core.model.DiscoverMemeItem
import com.trackr.core.model.TransitCity
import com.trackr.core.model.UserFix
import com.trackr.core.network.weather.CityCatalog
import com.trackr.core.network.weather.ResolvedLocation
import com.trackr.core.network.weather.WeatherApi
import com.trackr.core.network.weather.WeatherCity
import com.trackr.core.testing.FakeLocationRepository
import com.trackr.core.testing.FakeSettingsRepository
import com.trackr.core.testing.MainDispatcherHolder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DiscoverViewModelTest {
    private val main = MainDispatcherHolder()
    private val catalog = CityCatalog(
        listOf(
            WeatherCity(id = "076", name = "西安", pinyin = "XiAn", province = "陕西", lat = 34.2658, lng = 108.9541),
            WeatherCity(id = "027", name = "北京", pinyin = "BeiJing", province = "北京", lat = 39.9042, lng = 116.4074),
            WeatherCity(id = "034", name = "上海", pinyin = "ShangHai", province = "上海", lat = 31.2304, lng = 121.4737),
        )
    )
    private val repo = FakeDiscoverRepository()
    private val places = InMemoryWeatherPlaceRepository()

    @BeforeTest fun setUp() = main.install()
    @AfterTest fun tearDown() = main.reset()

    private fun vm(
        settings: FakeSettingsRepository,
        location: FakeLocationRepository? = null,
        weather: FakeWeatherApi = FakeWeatherApi(),
        privacy: LocationPrivacyRepository? = null,
    ) =
        DiscoverViewModel(
            discoverRepository = repo,
            weatherApi = weather,
            cityCatalogRepository = FakeCityRepo(catalog),
            settings = settings,
            placeRepository = places,
            locationRepository = location,
            locationPrivacyRepository = privacy,
        )

    @Test
    fun ordinarySelectedCity_usesCatalogWeatherCityIdDirectly() = runTest(main.dispatcher) {
        val settings = FakeSettingsRepository(TransitCity(cityId = "bus-local", cityName = "西安市"))
        val vm = vm(settings)
        testScheduler.advanceUntilIdle()
        val state = vm.uiState.value
        assertEquals("076", state.city?.id)
        assertIs<DiscoverFeedUiState.Content>(state.feed)
        assertEquals(Triple("076", "西安", false), repo.calls.single())
        assertTrue(repo.calls.single().first != "current")
    }

    @Test
    fun cityPickerSearchAndSelect_switchesFeedToRealCityId_andKeepsPickerWiring() = runTest(main.dispatcher) {
        val settings = FakeSettingsRepository(TransitCity(cityId = "x", cityName = "不存在的城市"))
        val vm = vm(settings)
        testScheduler.advanceUntilIdle()
        val unsupported = assertIs<DiscoverFeedUiState.UnsupportedCity>(vm.uiState.value.feed)
        assertEquals(DiscoverViewModel.UNSUPPORTED_CITY_MESSAGE, unsupported.message)
        assertTrue(repo.calls.isEmpty(), "无有效城市 ID 时绝不能请求发现接口")

        vm.onEvent(DiscoverEvent.OpenCityPicker)
        vm.onEvent(DiscoverEvent.CityQueryChanged("北京"))
        val picker = vm.uiState.value
        assertTrue(picker.isCityPickerOpen)
        assertEquals(listOf("027"), picker.cityResults.map { it.id })

        vm.onEvent(DiscoverEvent.SelectCity("027"))
        testScheduler.advanceUntilIdle()
        val state = vm.uiState.value
        assertEquals("027", state.city?.id)
        assertTrue(!state.isCityPickerOpen)
        assertIs<DiscoverFeedUiState.Content>(state.feed)
        assertEquals(Triple("027", "北京", false), repo.calls.last())
        assertEquals(WeatherPlaceKind.CATALOG_CITY, places.selected.value?.kind)
    }

    @Test
    fun gpsMode_reverseGeocodesCityNameThenUsesCatalogId_neverSendsCurrent() = runTest(main.dispatcher) {
        val settings = FakeSettingsRepository(TransitCity(cityId = "bus-local", cityName = "不存在的城市"))
        val location = FakeLocationRepository(
            bestFixResult = UserFix(lat = 34.26, lng = 108.94, accuracyMeters = 12f, elapsedMillis = 1L)
        )
        val weather = FakeWeatherApi().apply {
            resolved = ResolvedLocation(address = "长安区", source = "amap", cityName = "西安市")
        }
        val vm = vm(settings, location, weather)
        testScheduler.advanceUntilIdle()
        assertTrue(repo.calls.isEmpty())

        vm.onEvent(DiscoverEvent.UseDeviceLocation)
        testScheduler.advanceUntilIdle()
        val state = vm.uiState.value
        assertEquals("076", state.city?.id)
        assertIs<DiscoverFeedUiState.Content>(state.feed)
        assertEquals(listOf(true), location.bestFixCalls)
        assertEquals(listOf(108.94 to 34.26), weather.locationNameCalls)
        assertEquals(Triple("076", "西安", false), repo.calls.single())
        assertTrue(repo.calls.none { it.first == "current" || it.second == "我的位置" })
    }

    @Test
    fun gpsCityCannotBeMatched_showsUnsupportedInsidePage_andCityPickerRecovers() = runTest(main.dispatcher) {
        val settings = FakeSettingsRepository(TransitCity(cityId = "x", cityName = "不存在的城市"))
        val location = FakeLocationRepository(bestFixResult = UserFix(1.0, 1.0, null, 0L))
        val weather = FakeWeatherApi().apply { resolved = ResolvedLocation(address = "远方", source = "amap", cityName = "不存在的城市") }
        val vm = vm(settings, location, weather)
        testScheduler.advanceUntilIdle()
        vm.onEvent(DiscoverEvent.UseDeviceLocation)
        testScheduler.advanceUntilIdle()
        assertIs<DiscoverFeedUiState.UnsupportedCity>(vm.uiState.value.feed)
        assertTrue(repo.calls.isEmpty())
        assertEquals("当前定位城市暂不支持发现服务，请先选择具体城市", DiscoverViewModel.UNSUPPORTED_CITY_MESSAGE)

        vm.onEvent(DiscoverEvent.OpenCityPicker)
        vm.onEvent(DiscoverEvent.SelectCity("034"))
        testScheduler.advanceUntilIdle()
        assertEquals("034", vm.uiState.value.city?.id)
        assertIs<DiscoverFeedUiState.Content>(vm.uiState.value.feed)
    }

    @Test
    fun apiFailure_staysInDiscoverState_retryUsesFreshRequestAndRecovers() = runTest(main.dispatcher) {
        val settings = FakeSettingsRepository(TransitCity(cityId = "x", cityName = "西安"))
        repo.handler = { _, _, _ -> Result.failure(com.trackr.core.network.discover.DiscoverException.Api("99", "参数错误")) }
        val vm = vm(settings)
        testScheduler.advanceUntilIdle()
        val error = assertIs<DiscoverFeedUiState.Error>(vm.uiState.value.feed)
        assertTrue(error.message.contains("参数错误"))
        assertEquals("076", vm.uiState.value.city?.id)

        repo.handler = { id, name, _ -> Result.success(feed("恢复-$name")) }
        vm.onEvent(DiscoverEvent.Retry)
        testScheduler.advanceUntilIdle()
        val content = assertIs<DiscoverFeedUiState.Content>(vm.uiState.value.feed)
        assertEquals("恢复-西安", content.feed.title)
        assertEquals(listOf(false, true), repo.calls.map { it.third })

        vm.onEvent(DiscoverEvent.Refresh)
        testScheduler.advanceUntilIdle()
        assertEquals(true, repo.calls.last().third, "用户手动刷新必须绕过 2 分钟缓存")
    }

    @Test
    fun emptyFeed_isDistinctFromFailure() = runTest(main.dispatcher) {
        val settings = FakeSettingsRepository(TransitCity(cityId = "x", cityName = "西安"))
        repo.handler = { _, _, _ -> Result.success(DiscoverFeed()) }
        val vm = vm(settings)
        testScheduler.advanceUntilIdle()
        assertIs<DiscoverFeedUiState.Empty>(vm.uiState.value.feed)
    }

    @Test
    fun memeStyleFeedWithoutWeather_isContentNotUnsupported() = runTest(main.dispatcher) {
        val settings = FakeSettingsRepository(TransitCity(cityId = "x", cityName = "上海"))
        repo.handler = { _, _, _ ->
            Result.success(
                DiscoverFeed(
                    title = "「快乐速递：一秒笑喷合集」",
                    cityName = "",
                    dt = "2025-09-11",
                    memes = listOf(com.trackr.core.model.DiscoverMemeItem(title = "段子一", memeContent = "内容")),
                )
            )
        }
        val vm = vm(settings)
        testScheduler.advanceUntilIdle()
        val content = assertIs<DiscoverFeedUiState.Content>(vm.uiState.value.feed)
        assertEquals("", content.feed.cityName)
        assertEquals(1, content.feed.memes.size)
    }

    @Test
    fun moduleFilters_availableForHeterogeneousFeed_selectOnlyAvailable_andResetOnCitySwitch() = runTest(main.dispatcher) {
        val settings = FakeSettingsRepository(TransitCity(cityId = "bus-local", cityName = "西安"))
        repo.handler = { _, name, _ ->
            Result.success(
                DiscoverFeed(
                    title = "$name-发现",
                    cityName = name,
                    hots = listOf(DiscoverHotItem(title = "热点", link = "https://example.test/hot")),
                    contents = listOf(DiscoverContentItem(title = "展览", tag = "演出", link = "https://example.test/show")),
                    memes = listOf(DiscoverMemeItem(title = "段子一", memeContent = "内容")),
                )
            )
        }
        val vm = vm(settings)
        testScheduler.advanceUntilIdle()
        val feed = assertIs<DiscoverFeedUiState.Content>(vm.uiState.value.feed).feed
        assertEquals(
            listOf(
                DiscoverModuleFilter.ALL,
                DiscoverModuleFilter.HOTSPOT,
                DiscoverModuleFilter.SHOW,
                DiscoverModuleFilter.STROLL,
            ),
            availableModuleFilters(feed),
        )

        vm.onEvent(DiscoverEvent.SelectFilter(DiscoverModuleFilter.SHOW))
        assertEquals(DiscoverModuleFilter.SHOW, vm.uiState.value.selectedFilter)

        // 当前数据里没有机票模块，选择 FLIGHT 不应生效
        vm.onEvent(DiscoverEvent.SelectFilter(DiscoverModuleFilter.FLIGHT))
        assertEquals(DiscoverModuleFilter.SHOW, vm.uiState.value.selectedFilter)

        // 切城市后筛选回到「全部」
        vm.onEvent(DiscoverEvent.OpenCityPicker)
        vm.onEvent(DiscoverEvent.SelectCity("027"))
        testScheduler.advanceUntilIdle()
        assertEquals("027", vm.uiState.value.city?.id)
        assertEquals(DiscoverModuleFilter.ALL, vm.uiState.value.selectedFilter)
    }

    @Test
    fun memeLike_togglesPerKey_andCopyTextEmitsSideEffectOnce() = runTest(main.dispatcher) {
        val settings = FakeSettingsRepository(TransitCity(cityId = "bus-local", cityName = "西安"))
        val meme = DiscoverMemeItem(title = "段子一", memeContent = "今天也要开心")
        repo.handler = { _, _, _ -> Result.success(DiscoverFeed(title = "发现", memes = listOf(meme))) }
        val vm = vm(settings)
        testScheduler.advanceUntilIdle()
        val key = memeLikeKey(0, meme)

        vm.onEvent(DiscoverEvent.ToggleMemeLike(key))
        assertEquals(setOf(key), vm.uiState.value.likedMemeIds)
        vm.onEvent(DiscoverEvent.ToggleMemeLike(key))
        assertTrue(vm.uiState.value.likedMemeIds.isEmpty())

        vm.sideEffects.test {
            vm.onEvent(DiscoverEvent.CopyText("  地铁 2 号线  ", "路线指引"))
            assertEquals(DiscoverSideEffect.CopyText("地铁 2 号线", "已复制路线指引"), awaitItem())

            vm.onEvent(DiscoverEvent.CopyText("   ", "路线指引"))
            expectNoEvents()
            cancelAndIgnoreRemainingEvents()
        }
    }

    // ---------- 定位隐私门控：拒绝同意 / MANUAL / OFF 不触发 bestFix 且清除残留 DEVICE_LOCATION ----------

    @Test
    fun deniedConsent_neverTriggersBestFix_andClearsResidualDevicePlace() = runTest(main.dispatcher) {
        val settings = FakeSettingsRepository(TransitCity(cityId = "bus-local", cityName = "西安市"))
        val privacy = grantedLocationPrivacyRepository()
        // 残留的设备定位地点（例如天气页在 AUTO 同意下选择过「我的位置」）
        places.remember(WeatherPlace(WeatherPlaceKind.DEVICE_LOCATION, "我的位置", longitude = 108.94, latitude = 34.26))
        val location = FakeLocationRepository(bestFixResult = UserFix(34.26, 108.94, 12f, 1L))
        val weather = FakeWeatherApi().apply {
            resolved = ResolvedLocation(address = "长安区", source = "amap", cityName = "西安市")
        }
        val vm = vm(settings, location, weather, privacy)
        testScheduler.advanceUntilIdle()
        assertEquals("076", vm.uiState.value.city?.id)
        assertIs<DiscoverFeedUiState.Content>(vm.uiState.value.feed)
        assertTrue(location.bestFixCalls.isEmpty(), "逆地理复用残留地点，不应额外取定位")

        // 拒绝第三方定位同意：consent = false → mode = OFF
        privacy.setConsent(false)
        testScheduler.advanceUntilIdle()
        assertNull(places.selected.value, "拒绝同意后自动清除残留 DEVICE_LOCATION")
        assertNull(vm.uiState.value.city)
        val isolated = assertIs<DiscoverFeedUiState.UnsupportedCity>(vm.uiState.value.feed)
        assertEquals(DiscoverViewModel.LOCATION_DISABLED_MESSAGE, isolated.message)
        val callsAfterDeny = repo.calls.size
        val geocodesAfterDeny = weather.locationNameCalls.size

        vm.onEvent(DiscoverEvent.UseDeviceLocation)
        testScheduler.advanceUntilIdle()
        assertTrue(location.bestFixCalls.isEmpty(), "拒绝同意后绝不触发 bestFix")
        assertEquals(geocodesAfterDeny, weather.locationNameCalls.size, "不再把设备坐标发往第三方逆地理")
        assertEquals(callsAfterDeny, repo.calls.size)
    }

    @Test
    fun switchingToManual_blocksBestFix_andIsolatesResidualDevicePlace() = runTest(main.dispatcher) {
        val settings = FakeSettingsRepository(TransitCity(cityId = "bus-local", cityName = "西安市"))
        val privacy = grantedLocationPrivacyRepository(mode = NearbyLocateMode.AUTO)
        places.remember(WeatherPlace(WeatherPlaceKind.DEVICE_LOCATION, "我的位置", longitude = 108.94, latitude = 34.26))
        val location = FakeLocationRepository(bestFixResult = UserFix(34.26, 108.94, 12f, 1L))
        val weather = FakeWeatherApi().apply {
            resolved = ResolvedLocation(address = "长安区", source = "amap", cityName = "西安市")
        }
        val vm = vm(settings, location, weather, privacy)
        testScheduler.advanceUntilIdle()
        assertEquals("076", vm.uiState.value.city?.id)
        assertIs<DiscoverFeedUiState.Content>(vm.uiState.value.feed)

        privacy.setMode(NearbyLocateMode.MANUAL)
        testScheduler.advanceUntilIdle()
        assertNull(places.selected.value, "切到 MANUAL 后自动清除残留 DEVICE_LOCATION")
        assertNull(vm.uiState.value.city)
        val isolated = assertIs<DiscoverFeedUiState.UnsupportedCity>(vm.uiState.value.feed)
        assertEquals(DiscoverViewModel.LOCATION_DISABLED_MESSAGE, isolated.message)
        val callsAfterManual = repo.calls.size
        val geocodesAfterManual = weather.locationNameCalls.size

        vm.onEvent(DiscoverEvent.UseDeviceLocation)
        testScheduler.advanceUntilIdle()
        assertTrue(location.bestFixCalls.isEmpty(), "MANUAL 模式下发现页不触发 bestFix")
        assertEquals(geocodesAfterManual, weather.locationNameCalls.size)
        assertEquals(callsAfterManual, repo.calls.size)

        // 手动选城仍可恢复内容（隔离态可自行退出）
        vm.onEvent(DiscoverEvent.OpenCityPicker)
        vm.onEvent(DiscoverEvent.SelectCity("027"))
        testScheduler.advanceUntilIdle()
        assertEquals("027", vm.uiState.value.city?.id)
        assertIs<DiscoverFeedUiState.Content>(vm.uiState.value.feed)
        assertEquals(WeatherPlaceKind.CATALOG_CITY, places.selected.value?.kind)
    }

    @Test
    fun grantedAuto_canUseDeviceLocation_thenSwitchingOffClearsResidualAndStopsBestFix() = runTest(main.dispatcher) {
        val settings = FakeSettingsRepository(TransitCity(cityId = "bus-local", cityName = "不存在的城市"))
        val privacy = grantedLocationPrivacyRepository(mode = NearbyLocateMode.AUTO)
        val location = FakeLocationRepository(bestFixResult = UserFix(34.26, 108.94, 12f, 1L))
        val weather = FakeWeatherApi().apply {
            resolved = ResolvedLocation(address = "长安区", source = "amap", cityName = "西安市")
        }
        val vm = vm(settings, location, weather, privacy)
        testScheduler.advanceUntilIdle()

        vm.onEvent(DiscoverEvent.UseDeviceLocation)
        testScheduler.advanceUntilIdle()
        assertEquals("076", vm.uiState.value.city?.id)
        assertIs<DiscoverFeedUiState.Content>(vm.uiState.value.feed)
        assertEquals(listOf(true), location.bestFixCalls)
        assertEquals(WeatherPlaceKind.DEVICE_LOCATION, places.selected.value?.kind)
        assertEquals(1, repo.calls.size)

        // 切到 OFF：清除残留设备地点、取消/隔离其信息流，此后不再 bestFix / 逆地理
        privacy.setMode(NearbyLocateMode.OFF)
        testScheduler.advanceUntilIdle()
        assertNull(places.selected.value, "切到 OFF 后自动清除残留 DEVICE_LOCATION")
        assertNull(vm.uiState.value.city)
        val isolated = assertIs<DiscoverFeedUiState.UnsupportedCity>(vm.uiState.value.feed)
        assertEquals(DiscoverViewModel.LOCATION_DISABLED_MESSAGE, isolated.message)
        val callsAfterOff = repo.calls.size
        val geocodesAfterOff = weather.locationNameCalls.size

        vm.onEvent(DiscoverEvent.UseDeviceLocation)
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(true), location.bestFixCalls, "OFF 模式不再触发新的 bestFix")
        assertEquals(geocodesAfterOff, weather.locationNameCalls.size)
        assertEquals(callsAfterOff, repo.calls.size)
    }

    private fun feed(title: String) = DiscoverFeed(
        title = title,
        cityName = "西安",
        hots = listOf(DiscoverHotItem(title = "热点", link = "https://example.test/a")),
    )
}

private class FakeCityRepo(private val catalog: CityCatalog) : CityCatalogRepository {
    override suspend fun get(): CityCatalog = catalog
}

private class FakeDiscoverRepository : DiscoverRepository {
    val calls = mutableListOf<Triple<String, String, Boolean>>()
    var handler: suspend (String, String, Boolean) -> Result<DiscoverFeed> = { id, name, _ ->
        Result.success(DiscoverFeed(title = "$name-发现", cityName = name, hots = listOf(DiscoverHotItem(title = id, link = "https://example.test/$id"))))
    }

    override suspend fun getFeed(cityId: String, cityName: String, forceRefresh: Boolean): Result<DiscoverFeed> {
        calls += Triple(cityId, cityName, forceRefresh)
        return handler(cityId, cityName, forceRefresh)
    }
}

private class FakeWeatherApi : WeatherApi {
    var resolved: ResolvedLocation = ResolvedLocation(address = "西安", source = "amap", cityName = "西安市")
    val locationNameCalls = mutableListOf<Pair<Double, Double>>()
    override suspend fun locationName(longitude: Double, latitude: Double): ResolvedLocation {
        locationNameCalls += longitude to latitude
        return resolved
    }
    override suspend fun report(longitude: Double, latitude: Double): com.trackr.core.network.weather.WeatherReport = error("unused")
    override suspend fun vehicleLimit(longitude: Double, latitude: Double): com.trackr.core.network.weather.CaiyunVehicleLimitResponse = error("unused")
    override suspend fun coord2text(longitude: Double, latitude: Double): String = error("unused")
    override suspend fun amapRegeo(longitude: Double, latitude: Double, extensions: String, radius: Int?): com.trackr.core.network.weather.AmapRegeoResult = error("unused")
    override suspend fun amapConvert(longitude: Double, latitude: Double, coordsys: String): List<com.trackr.core.network.weather.AmapCoordinate> = error("unused")
    override suspend fun cities(): List<WeatherCity> = error("unused")
}
