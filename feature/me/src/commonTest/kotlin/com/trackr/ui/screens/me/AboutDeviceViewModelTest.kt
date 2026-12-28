package com.trackr.ui.screens.me

import com.trackr.core.domain.platform.DeviceInfo
import com.trackr.core.domain.platform.DeviceInfoProvider
import com.trackr.core.testing.MainDispatcherHolder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AboutDeviceViewModelTest {

    private val main = MainDispatcherHolder()

    @BeforeTest
    fun setUp() = main.install()

    @AfterTest
    fun tearDown() = main.reset()

    private fun provider(collect: suspend () -> DeviceInfo): DeviceInfoProvider =
        object : DeviceInfoProvider {
            override suspend fun collect(): DeviceInfo = collect()
        }

    @Test
    fun load_publishesCollectedInfo() = runTest(main.dispatcher) {
        val info = DeviceInfo(
            marketName = "Xiaomi 15",
            osName = "HyperOS",
            osVersionName = "2.0",
            cpuCores = 8,
        )
        val viewModel = AboutDeviceViewModel(provider { info })
        assertTrue(viewModel.uiState.value.supported)
        assertTrue(viewModel.uiState.value.loading)
        assertFalse(viewModel.uiState.value.loaded)

        viewModel.onScreenResumed()
        testScheduler.advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.loading)
        assertTrue(state.loaded)
        assertEquals("Xiaomi 15", state.headerTitle)
        assertEquals("HyperOS 2.0", state.osBadge)
        assertEquals(5, state.sections.size)
        assertTrue(state.copyText.contains("市场名称：Xiaomi 15"))
        assertTrue(state.copyText.contains("CPU 核心数：8 核"))
    }

    @Test
    fun providerFailure_degradesToUnknownWithoutCrash() = runTest(main.dispatcher) {
        val viewModel = AboutDeviceViewModel(provider { error("ROM 拒绝读取系统属性") })

        viewModel.onScreenResumed()
        testScheduler.advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.supported)
        assertTrue(state.loaded)
        assertFalse(state.loading)
        assertEquals(DEVICE_INFO_UNKNOWN, state.headerTitle)
        assertEquals(DEVICE_INFO_UNKNOWN, state.osBadge)
        assertTrue(state.sections.flatMap { it.rows }.all { it.value == DEVICE_INFO_UNKNOWN })
        assertFalse(state.copyText.contains("null"))
    }

    @Test
    fun refresh_whileLoading_isIgnored_andSecondRefreshAfterDoneReloads() = runTest(main.dispatcher) {
        var calls = 0
        val gate = CompletableDeferred<DeviceInfo>()
        val viewModel = AboutDeviceViewModel(provider {
            calls++
            if (calls == 1) gate.await() else DeviceInfo(model = "Second")
        })

        viewModel.onScreenResumed()
        testScheduler.runCurrent()
        viewModel.onScreenResumed()
        viewModel.refresh()
        testScheduler.runCurrent()
        assertEquals(1, calls)

        gate.complete(DeviceInfo(model = "First"))
        testScheduler.advanceUntilIdle()
        assertEquals("First", viewModel.uiState.value.headerTitle)

        viewModel.onScreenResumed()
        testScheduler.advanceUntilIdle()
        assertEquals(2, calls)
        assertEquals("Second", viewModel.uiState.value.headerTitle)
        assertTrue(viewModel.uiState.value.loaded)
    }

    @Test
    fun noProvider_isUnsupportedAndDoesNotLoad() = runTest(main.dispatcher) {
        val viewModel = AboutDeviceViewModel(null)
        viewModel.onScreenResumed()
        testScheduler.advanceUntilIdle()

        val state = viewModel.uiState.value
        assertFalse(state.supported)
        assertFalse(state.loading)
        assertFalse(state.loaded)
    }
}
