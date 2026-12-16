package com.trackr.feature.weather

import com.trackr.core.model.UserFix
import com.trackr.core.network.weather.AqiDescription
import com.trackr.core.network.weather.AqiPair
import com.trackr.core.network.weather.AirQuality
import com.trackr.core.network.weather.AmapCoordinate
import com.trackr.core.network.weather.AmapRegeoResult
import com.trackr.core.network.weather.CaiyunLifeIndexResponse
import com.trackr.core.network.weather.CaiyunVehicleLimitResponse
import com.trackr.core.network.weather.CaiyunWeatherResponse
import com.trackr.core.network.weather.CityCatalog
import com.trackr.core.network.weather.DailySkycon
import com.trackr.core.network.weather.DailyWeather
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
import com.trackr.core.testing.FakeLocationRepository
import com.trackr.core.testing.MainDispatcherHolder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
            WeatherCity(id = "076", name = "西安", pinyin = "XiAn", province = "陕西", lat = 34.27, lng = 108.94),
            WeatherCity(id = "027", name = "北京", pinyin = "BeiJing", province = "北京", lat = 39.92, lng = 116.38),
            WeatherCity(id = "034", name = "上海", pinyin = "ShangHai", province = "上海", lat = 31.24, lng = 121.47),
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

    @Test
    fun coldStartUsesDefaultCityThenLoadsWeatherAndVehicleLimit() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        val vm = WeatherViewModel(api, FakeCityRepo(catalog))
        testScheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("076", state.location?.id)
        assertEquals("西安", state.location?.name)
        val content = assertIs<WeatherContentState.Content>(state.content)
        assertEquals("西安晴", content.report.current.keypoint)
        assertEquals(listOf(108.94 to 34.27), api.reportCalls)
        assertEquals(listOf(108.94 to 34.27), api.vehicleCalls)
        assertFalse(state.refreshing)

        val limit = assertNotNull(content.vehicleLimit)
        assertEquals("西安市", limit.cityName)
        assertEquals("2024-12-16", limit.date)
        assertEquals("3、8", limit.rules.first().limitNumber)
        assertNull(limit.emptyReason)
    }

    @Test
    fun cityIdArgSelectsCityCoordinates() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        val vm = WeatherViewModel(api, FakeCityRepo(catalog), args = WeatherArgs(cityId = "027"))
        testScheduler.advanceUntilIdle()

        assertEquals("027", vm.uiState.value.location?.id)
        assertEquals("北京", vm.uiState.value.location?.name)
        assertEquals(listOf(116.38 to 39.92), api.reportCalls)
        assertTrue(api.nameCalls.isEmpty(), "已知城市不需要再解析名称")
    }

    @Test
    fun coordinateArgsResolveNameAsynchronously() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        api.nameHandler = { _, _ -> ResolvedLocation(address = "雁塔区", source = "coord2text") }
        val vm = WeatherViewModel(api, FakeCityRepo(catalog), args = WeatherArgs(lng = 100.0, lat = 25.0))
        testScheduler.advanceUntilIdle()

        val location = assertNotNull(vm.uiState.value.location)
        assertEquals("custom", location.id)
        assertEquals("雁塔区", location.name)
        assertFalse(location.needsLabel)
        assertEquals(100.0, location.longitude)
        assertEquals(25.0, location.latitude)
        assertEquals(listOf(100.0 to 25.0), api.nameCalls)
        assertEquals(listOf(100.0 to 25.0), api.reportCalls)
    }

    @Test
    fun coordinateArgWithNameKeepsGivenName() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        val vm = WeatherViewModel(
            api,
            FakeCityRepo(catalog),
            args = WeatherArgs(lng = 121.47, lat = 31.23, name = "上海外滩"),
        )
        testScheduler.advanceUntilIdle()

        assertEquals("custom", vm.uiState.value.location?.id)
        assertEquals("上海外滩", vm.uiState.value.location?.name)
        assertTrue(api.nameCalls.isEmpty())
    }

    @Test
    fun cityPickerSearchesAndSwitchingDropsStaleResponse() = runTest(main.dispatcher) {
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
        val vm = WeatherViewModel(api, FakeCityRepo(catalog))
        testScheduler.runCurrent() // 首次 report 卡在 gate

        vm.onEvent(WeatherEvent.OpenCityPicker)
        testScheduler.advanceUntilIdle()
        val picker = assertNotNull(vm.uiState.value.cityPicker)
        assertEquals(3, picker.totalCities)
        assertEquals(3, picker.results.size)
        assertEquals("076", picker.selectedCityId)

        vm.onEvent(WeatherEvent.CityQueryChanged("北京"))
        assertEquals(listOf("北京"), vm.uiState.value.cityPicker?.results?.map { it.name })
        vm.onEvent(WeatherEvent.CityQueryChanged("xa"))
        assertEquals(listOf("西安"), vm.uiState.value.cityPicker?.results?.map { it.name })

        vm.onEvent(WeatherEvent.SelectCity("027"))
        testScheduler.advanceUntilIdle()
        assertNull(vm.uiState.value.cityPicker)
        assertEquals("027", vm.uiState.value.location?.id)
        val content = assertIs<WeatherContentState.Content>(vm.uiState.value.content)
        assertEquals("新城市", content.report.current.keypoint)

        // 旧城市的响应这时才回来，必须被丢弃
        gate.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertEquals("027", vm.uiState.value.location?.id)
        assertEquals("新城市", assertIs<WeatherContentState.Content>(vm.uiState.value.content).report.current.keypoint)
        assertEquals(listOf(108.94 to 34.27, 116.38 to 39.92), api.reportCalls)
    }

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
        val vm = WeatherViewModel(api, FakeCityRepo(catalog))
        testScheduler.advanceUntilIdle()

        val limit = assertNotNull(assertIs<WeatherContentState.Content>(vm.uiState.value.content).vehicleLimit)
        assertEquals(VehicleEmptyReason.NO_TODAY_INFO, limit.emptyReason)
        assertEquals("西安", limit.cityName)
        assertEquals("2024-12-16", limit.date)
    }

    @Test
    fun firstLoadFailureShowsErrorAndRetryRecovers() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        api.reportHandler = { _, _ -> throw WeatherException.Http(502) }
        val vm = WeatherViewModel(api, FakeCityRepo(catalog))
        testScheduler.advanceUntilIdle()

        val error = assertIs<WeatherContentState.Error>(vm.uiState.value.content)
        assertEquals("请求失败（HTTP 502）", error.message)
        assertNull(vm.uiState.value.message, "首次加载失败用整页错误态，不再弹消息")
        assertFalse(vm.uiState.value.refreshing)

        api.reportHandler = { _, _ -> sampleReport(keypoint = "恢复了") }
        vm.onEvent(WeatherEvent.Retry)
        testScheduler.advanceUntilIdle()
        val content = assertIs<WeatherContentState.Content>(vm.uiState.value.content)
        assertEquals("恢复了", content.report.current.keypoint)
    }

    @Test
    fun refreshFailureKeepsContentAndShowsMessage() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        val vm = WeatherViewModel(api, FakeCityRepo(catalog))
        testScheduler.advanceUntilIdle()
        val before = assertIs<WeatherContentState.Content>(vm.uiState.value.content)

        api.reportHandler = { _, _ -> throw WeatherException.Network(RuntimeException("offline")) }
        vm.onEvent(WeatherEvent.Refresh)
        testScheduler.advanceUntilIdle()

        val state = vm.uiState.value
        val after = assertIs<WeatherContentState.Content>(state.content)
        assertEquals(before.report.current.keypoint, after.report.current.keypoint)
        assertFalse(state.refreshing)
        val message = assertNotNull(state.message)
        assertEquals("更新失败：网络异常，请检查网络后重试", message.text)

        vm.onEvent(WeatherEvent.DismissMessage(message.id))
        assertNull(vm.uiState.value.message)
    }

    @Test
    fun refreshClearsPreviousVehicleLimitUntilNewOneArrives() = runTest(main.dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val api = FakeWeatherApi()
        val vm = WeatherViewModel(api, FakeCityRepo(catalog))
        testScheduler.advanceUntilIdle()
        assertNotNull(assertIs<WeatherContentState.Content>(vm.uiState.value.content).vehicleLimit)

        val vehicleGate = CompletableDeferred<Unit>()
        api.vehicleHandler = { _, _ ->
            vehicleGate.await()
            sampleVehiclePayload()
        }
        api.reportHandler = { _, _ ->
            gate.await()
            sampleReport(keypoint = "刷新后")
        }
        vm.onEvent(WeatherEvent.Refresh)
        testScheduler.runCurrent()
        // 刷新进行中保留旧内容，但旧限行不再沿用
        val refreshing = vm.uiState.value
        assertTrue(refreshing.refreshing)
        assertNull(assertIs<WeatherContentState.Content>(refreshing.content).vehicleLimit)

        gate.complete(Unit)
        testScheduler.advanceUntilIdle()
        val refreshed = assertIs<WeatherContentState.Content>(vm.uiState.value.content)
        assertEquals("刷新后", refreshed.report.current.keypoint)
        assertNull(refreshed.vehicleLimit, "限行请求还没回来")

        vehicleGate.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertNotNull(assertIs<WeatherContentState.Content>(vm.uiState.value.content).vehicleLimit)
    }

    @Test
    fun useMyLocationFailurePostsMessageAndKeepsCity() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        val location = FakeLocationRepository(bestFixResult = null)
        val vm = WeatherViewModel(api, FakeCityRepo(catalog), locationRepository = location)
        testScheduler.advanceUntilIdle()

        vm.onEvent(WeatherEvent.OpenCityPicker)
        testScheduler.advanceUntilIdle()
        vm.onEvent(WeatherEvent.UseMyLocation)
        testScheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertNull(state.cityPicker)
        assertFalse(state.locating)
        assertEquals("076", state.location?.id)
        assertEquals("定位不可用，请选择城市或检查定位权限", state.message?.text)
        assertEquals(listOf(true), location.bestFixCalls)
    }

    @Test
    fun useMyLocationReplacesLocationThenResolvesName() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        api.nameHandler = { _, _ -> ResolvedLocation(address = "黄浦区", source = "amap") }
        val location = FakeLocationRepository(
            bestFixResult = UserFix(lat = 31.24, lng = 121.47, accuracyMeters = 12f, elapsedMillis = 1_000L),
        )
        val vm = WeatherViewModel(api, FakeCityRepo(catalog), locationRepository = location)
        testScheduler.advanceUntilIdle()

        vm.onEvent(WeatherEvent.UseMyLocation)
        testScheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.locating)
        val current = assertNotNull(state.location)
        assertEquals("current", current.id)
        assertEquals("黄浦区", current.name)
        assertFalse(current.needsLabel)
        assertEquals(121.47, current.longitude)
        assertEquals(31.24, current.latitude)
        assertEquals(listOf(true), location.bestFixCalls)
        assertEquals(listOf(108.94 to 34.27, 121.47 to 31.24), api.reportCalls)
        assertEquals(121.47 to 31.24, api.nameCalls.last())
        assertIs<WeatherContentState.Content>(state.content)
    }

    @Test
    fun catalogLoadFailureFallsBackToXianAndExplains() = runTest(main.dispatcher) {
        val api = FakeWeatherApi()
        val vm = WeatherViewModel(api, FailingCityRepo())
        testScheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(WeatherLogic.FALLBACK_XIAN_LOCATION, state.location)
        assertEquals("本地城市数据加载失败，用默认位置展示", state.message?.text)
        assertIs<WeatherContentState.Content>(state.content)
        assertEquals(listOf(108.96799 to 34.073274), api.reportCalls)

        vm.onEvent(WeatherEvent.OpenCityPicker)
        testScheduler.advanceUntilIdle()
        assertNull(vm.uiState.value.cityPicker)
        assertEquals("本地城市数据加载失败，请稍后重试", vm.uiState.value.message?.text)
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
        val vehicleCalls = mutableListOf<Pair<Double, Double>>()
        val nameCalls = mutableListOf<Pair<Double, Double>>()

        var reportHandler: suspend (Double, Double) -> WeatherReport = { _, _ -> sampleReport() }
        var vehicleHandler: suspend (Double, Double) -> CaiyunVehicleLimitResponse = { _, _ -> sampleVehiclePayload() }
        var nameHandler: suspend (Double, Double) -> ResolvedLocation =
            { _, _ -> ResolvedLocation(address = "测试区", source = "coord2text") }

        override suspend fun report(longitude: Double, latitude: Double): WeatherReport {
            reportCalls += longitude to latitude
            return reportHandler(longitude, latitude)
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
