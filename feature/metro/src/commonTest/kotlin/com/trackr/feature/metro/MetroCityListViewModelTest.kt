package com.trackr.feature.metro

import com.trackr.core.testing.MainDispatcherHolder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class MetroCityListViewModelTest {
    private val main = MainDispatcherHolder()

    @BeforeTest
    fun setup() = main.install()

    @AfterTest
    fun tearDown() = main.reset()

    @Test
    fun load_success_publishesAllCitiesIncludingAdcodeAndSpell() = runTest(main.dispatcher) {
        val repo = FakeMetroRepository()
        val vm = MetroCityListViewModel(repo)
        assertTrue(vm.uiState.value.isLoading)
        testScheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(false, state.isLoading)
        assertNull(state.error)
        assertEquals(repo.cities, state.cities)
        assertEquals(3, state.cities.size)
        // 高德静态线网目录不提供城市图标，iconUrl 保持空串
        assertTrue(state.cities.all { it.iconUrl.isEmpty() })
        assertTrue(state.cities.all { it.spell.isNotBlank() })
        assertEquals("6101", state.cities.first { it.cityCode == "029" }.adcode)
        assertEquals(1, repo.citiesCalls)
    }

    @Test
    fun load_failure_showsError_thenRetryForcesRefreshAndRecovers() = runTest(main.dispatcher) {
        val repo = FakeMetroRepository()
        repo.citiesResult = Result.failure(IllegalStateException("网络开小差了"))
        val vm = MetroCityListViewModel(repo)
        testScheduler.advanceUntilIdle()
        assertEquals("网络开小差了", vm.uiState.value.error)
        assertTrue(vm.uiState.value.cities.isEmpty())
        assertEquals(false, vm.uiState.value.isLoading)

        repo.citiesResult = Result.success(repo.cities)
        vm.retry()
        assertTrue(vm.uiState.value.isLoading)
        testScheduler.advanceUntilIdle()
        val state = vm.uiState.value
        assertNull(state.error)
        assertEquals(3, state.cities.size)
        assertEquals(2, repo.citiesCalls)
    }

    @Test
    fun load_emptyDirectory_showsFriendlyMessage() = runTest(main.dispatcher) {
        val repo = FakeMetroRepository(cities = emptyList()).apply {
            citiesResult = Result.success(emptyList())
        }
        val vm = MetroCityListViewModel(repo)
        testScheduler.advanceUntilIdle()
        assertEquals("暂时没有可用的地铁城市", vm.uiState.value.error)
        assertEquals(false, vm.uiState.value.isLoading)
    }
}
