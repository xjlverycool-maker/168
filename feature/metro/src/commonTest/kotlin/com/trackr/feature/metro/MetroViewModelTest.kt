package com.trackr.feature.metro

import com.trackr.core.model.NearbyStop
import com.trackr.core.model.NearbyStopLineStatus
import com.trackr.core.model.BusLineDirection
import com.trackr.core.testing.FakeRealtimeRepository
import com.trackr.core.testing.FakeSettingsRepository
import com.trackr.core.testing.MainDispatcherHolder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class MetroViewModelTest {
    private val main = MainDispatcherHolder()
    private lateinit var repo: FakeMetroRepository
    private lateinit var cityRepo: FakeMetroCityRepository
    private lateinit var settings: FakeSettingsRepository
    private lateinit var realtime: FakeRealtimeRepository

    @BeforeTest
    fun setup() {
        main.install()
        repo = FakeMetroRepository()
        cityRepo = FakeMetroCityRepository()
        settings = FakeSettingsRepository(initialCity = testTransitCity("6101", "西安市"))
        realtime = FakeRealtimeRepository()
        repo.networkResults["6101"] = Result.success(testNetwork())
    }

    @AfterTest
    fun tearDown() {
        main.reset()
    }

    private fun createViewModel(): MetroViewModel = MetroViewModel(repo, settings, cityRepo, realtime)

    @Test
    fun init_loadsCitiesAutoMatchesCurrentBusCity_thenLoadsNetwork() = runTest(main.dispatcher) {
        val vm = createViewModel()
        assertEquals(true, vm.uiState.value.isLoading)
        testScheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(3, state.cities.size)
        assertEquals("西安市", state.selectedCity?.cityName)
        assertEquals(2, state.network?.lines?.size)
        assertEquals(1, repo.citiesCalls)
        assertEquals(listOf("029"), repo.networkCities)
        assertEquals(false, state.isLoading)
        assertNull(state.error)
    }

    @Test
    fun selectCity_switchesNetworkAndResetsLineStationAndRoute() = runTest(main.dispatcher) {
        repo.networkResults["4403"] = Result.success(testNetwork("0755", "深圳市"))
        val vm = createViewModel()
        testScheduler.advanceUntilIdle()
        vm.onEvent(MetroEvent.SelectLine("1号线"))
        vm.onEvent(MetroEvent.SelectStation("A"))
        vm.onEvent(MetroEvent.SetOrigin("A"))
        vm.onEvent(MetroEvent.SetDestination("D"))
        assertNotNull(vm.uiState.value.routePlan)

        val shenzhen = repo.cities.first { it.cityCode == "0755" }
        vm.onEvent(MetroEvent.SelectCity(shenzhen))
        testScheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals("0755", state.selectedCity?.cityCode)
        assertEquals("深圳市", state.network?.cityName)
        assertNull(state.selectedLineName)
        assertNull(state.selectedStationName)
        assertNull(state.originStationName)
        assertNull(state.destinationStationName)
        assertNull(state.routePlan)
        assertEquals(listOf("029", "0755"), repo.networkCities)
    }

    @Test
    fun selectLine_keepsStationOnlyWhenItBelongsToSelectedLine() = runTest(main.dispatcher) {
        val vm = createViewModel()
        testScheduler.advanceUntilIdle()
        vm.onEvent(MetroEvent.SelectStation("D"))
        vm.onEvent(MetroEvent.SelectLine("2号线"))
        assertEquals("D", vm.uiState.value.selectedStationName)
        vm.onEvent(MetroEvent.SelectLine("1号线"))
        assertNull(vm.uiState.value.selectedStationName)
        assertEquals("1号线", vm.uiState.value.selectedLineName)
        vm.onEvent(MetroEvent.SelectLine("1号线"))
        assertNull(vm.uiState.value.selectedLineName)
    }

    @Test
    fun stationEndpoints_planTransferRoute_swapAndClear() = runTest(main.dispatcher) {
        val vm = createViewModel()
        testScheduler.advanceUntilIdle()
        vm.onEvent(MetroEvent.SetOrigin("A"))
        vm.onEvent(MetroEvent.SetDestination("D"))
        val plan = assertNotNull(vm.uiState.value.routePlan)
        assertEquals(listOf("1号线", "2号线"), plan.legs.map { it.lineName })
        assertEquals(1, plan.transferCount)
        assertEquals(2, plan.stopCount)

        vm.onEvent(MetroEvent.SwapEndpoints)
        val reversed = assertNotNull(vm.uiState.value.routePlan)
        assertEquals("D", reversed.origin)
        assertEquals("A", reversed.destination)
        assertEquals(listOf("2号线", "1号线"), reversed.legs.map { it.lineName })

        vm.onEvent(MetroEvent.ClearRoute)
        val cleared = vm.uiState.value
        assertNull(cleared.routePlan)
        assertNull(cleared.originStationName)
        assertNull(cleared.destinationStationName)
    }

    @Test
    fun sameOriginAndDestination_showsErrorInsteadOfPlan_andDisconnectedShowsNoRoute() = runTest(main.dispatcher) {
        val vm = createViewModel()
        testScheduler.advanceUntilIdle()
        vm.onEvent(MetroEvent.SetOrigin("A"))
        vm.onEvent(MetroEvent.SetDestination("A"))
        assertNull(vm.uiState.value.routePlan)
        assertEquals("起点和终点不能是同一站", vm.uiState.value.routeError)

        vm.onEvent(MetroEvent.SetDestination("D"))
        assertNotNull(vm.uiState.value.routePlan)
        assertNull(vm.uiState.value.routeError)
    }

    @Test
    fun cityPicker_opensAndDismisses_withoutNetworkCall() = runTest(main.dispatcher) {
        val vm = createViewModel()
        testScheduler.advanceUntilIdle()
        val calls = repo.networkCalls
        vm.onEvent(MetroEvent.OpenCityPicker)
        assertTrue(vm.uiState.value.isCityPickerOpen)
        vm.onEvent(MetroEvent.DismissCityPicker)
        assertEquals(false, vm.uiState.value.isCityPickerOpen)
        assertEquals(calls, repo.networkCalls)
    }

    @Test
    fun nearbyBusStops_loadsUsingMetroStationCoordinatesAndBusCity() = runTest(main.dispatcher) {
        val stop = NearbyStop(
            stopId = "s1",
            name = "钟楼公交站",
            distanceMeters = 120,
            wgsLat = 34.1,
            wgsLng = 108.8,
            lines = listOf(
                NearbyStopLineStatus(
                    line = BusLineDirection("l1", "4路", startStop = "A", endStop = "B"),
                    targetOrder = 1,
                    targetStopId = "s1",
                    targetStopName = "钟楼公交站"
                )
            )
        )
        realtime.nearbyStopsResult = Result.success(listOf(stop))
        val vm = createViewModel()
        testScheduler.advanceUntilIdle()
        vm.onEvent(MetroEvent.SelectStation("A"))
        vm.onEvent(MetroEvent.LoadNearbyStops)
        testScheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(listOf(stop), state.nearbyStops)
        assertEquals("西安市", state.nearbyCity?.cityName)
        assertEquals(1, realtime.nearbyStopsCalls.size)
        assertEquals(6, realtime.nearbyStopsLimits.single())
        assertEquals("西安市", realtime.nearbyStopsCalls.single().first.cityName)
        assertNull(state.nearbyError)
        assertTrue(state.isLoadingNearby.not())
    }

    @Test
    fun networkFailure_setsError_andRetryLoadsAfterRecovery() = runTest(main.dispatcher) {
        repo.networkResults.remove("6101")
        val vm = createViewModel()
        testScheduler.advanceUntilIdle()
        assertEquals("no fixture for 6101", vm.uiState.value.error)
        assertEquals(false, vm.uiState.value.isLoading)

        repo.networkResults["6101"] = Result.success(testNetwork())
        vm.onEvent(MetroEvent.Retry)
        testScheduler.advanceUntilIdle()
        assertEquals(2, vm.uiState.value.network?.lines?.size ?: 0)
        assertNull(vm.uiState.value.error)
    }

    @Test
    fun unsupportedCurrentCity_keepsCityListAndShowsNoCityState() = runTest(main.dispatcher) {
        settings = FakeSettingsRepository(initialCity = testTransitCity("9999", "没有地铁的城市"))
        val vm = createViewModel()
        testScheduler.advanceUntilIdle()
        val state = vm.uiState.value
        assertNull(state.selectedCity)
        assertNull(state.network)
        assertEquals(3, state.cities.size)
        assertEquals(0, repo.networkCalls)
        assertEquals(false, state.isLoading)
    }

    @Test
    fun initialCityCode_fromCityList_selectsThatCityInsteadOfBusCity() = runTest(main.dispatcher) {
        repo.networkResults["4403"] = Result.success(testNetwork("0755", "深圳市"))
        val vm = MetroViewModel(repo, settings, cityRepo, realtime, initialCityCode = "0755")
        testScheduler.advanceUntilIdle()
        val state = vm.uiState.value
        assertEquals("0755", state.selectedCity?.cityCode)
        assertEquals("深圳市", state.network?.cityName)
        assertEquals(listOf("0755"), repo.networkCities)
        assertNull(state.error)
    }

    @Test
    fun initialCityCode_legacyAreaCode_matchesCity() = runTest(main.dispatcher) {
        repo.networkResults["1100"] = Result.success(testNetwork("010", "北京市"))
        val vm = MetroViewModel(repo, settings, cityRepo, realtime, initialCityCode = "010")
        testScheduler.advanceUntilIdle()
        val state = vm.uiState.value
        assertEquals("010", state.selectedCity?.cityCode)
        assertEquals("北京市", state.network?.cityName)
        assertEquals(listOf("010"), repo.networkCities)
        assertNull(state.error)
    }

    @Test
    fun initialCityCode_notInMetroCities_showsErrorWithoutNetworkCall() = runTest(main.dispatcher) {
        val vm = MetroViewModel(repo, settings, cityRepo, realtime, initialCityCode = "034")
        testScheduler.advanceUntilIdle()
        val state = vm.uiState.value
        assertNull(state.selectedCity)
        assertNull(state.network)
        assertEquals(0, repo.networkCalls)
        assertTrue(state.error?.contains("034") == true)
    }
}
