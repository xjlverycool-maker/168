package com.trackr.feature.metro

import com.trackr.core.data.provider.TransitProviderCoordinator
import com.trackr.core.model.MetroBounds
import com.trackr.core.model.MetroLine
import com.trackr.core.model.MetroNetwork
import com.trackr.core.model.MetroPoint
import com.trackr.core.model.MetroStop
import com.trackr.core.navigation.ScreenKey
import com.trackr.core.testing.FakeSettingsRepository
import com.trackr.core.testing.MainDispatcherHolder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class MetroSegmentViewModelTest {
    private val main = MainDispatcherHolder()
    private lateinit var repo: FakeMetroRepository
    private lateinit var settings: FakeSettingsRepository
    private lateinit var colorProvider: FakeLineColorProvider
    private lateinit var coordinator: TransitProviderCoordinator

    @BeforeTest
    fun setup() {
        main.install()
        repo = FakeMetroRepository()
        settings = FakeSettingsRepository(initialCity = testTransitCity("6101", "西安市"))
        repo.networkResults["6101"] = Result.success(xianLine2Network())
        colorProvider = FakeLineColorProvider(
            colors = mapOf("2号线" to "255,0,0", "4号线" to "12,195,163")
        )
        coordinator = TransitProviderCoordinator(colorProvider)
    }

    @AfterTest
    fun tearDown() {
        main.reset()
    }

    private fun key(
        lineName: String = "2号线",
        cityId: String = "",
        lineColor: String = ""
    ) = ScreenKey.MetroSegment(
        cityId = cityId,
        lineName = lineName,
        boardStopName = "韦曲南",
        alightStopName = "钟楼",
        viaStopNames = listOf("韦曲南", "航天城", "凤栖原", "钟楼"),
        lineColor = lineColor,
        startStation = "韦曲南",
        endStation = "钟楼",
        firstTime = "0600",
        lastTime = "2350",
        rideDurationSeconds = 1620,
        rideDistanceMeters = 13310
    )

    private fun TestScope.vm(k: ScreenKey.MetroSegment) =
        MetroSegmentViewModel(k, repo, coordinator, settings).also {
            testScheduler.advanceUntilIdle()
        }

    @Test
    fun loadsFullLineTerminalsFromNetworkAndLiveRgbFromRuleEndpoint() = runTest(main.dispatcher) {
        val state = vm(key()).uiState.value
        val info = state.lineInfo
        assertEquals(false, state.isLoading)
        assertEquals("常宁宫", info?.fullStart)
        assertEquals("草滩", info?.fullEnd)
        assertEquals(25, info?.stops?.size)
        assertEquals("255,0,0", state.lineColorRgb)
        assertEquals("255,0,0", state.lineColors["2号线"])
        assertEquals(listOf("029"), repo.networkCities)
    }

    @Test
    fun serverColorChangeTakesEffectOnNextVisitWithoutClientConstant() = runTest(main.dispatcher) {
        assertEquals("255,0,0", vm(key()).uiState.value.lineColorRgb)
        colorProvider.colors = mapOf("2号线" to "250,10,20")
        assertEquals("250,10,20", vm(key()).uiState.value.lineColorRgb)
    }

    @Test
    fun unlistedLineFallsBackToPlaintextRgb() = runTest(main.dispatcher) {
        val state = vm(key(lineName = "测试专线", lineColor = "99,101,103")).uiState.value
        assertEquals("99,101,103", state.lineColorRgb)
    }

    @Test
    fun lineNameAliasesAndDifferentLinesResolveToTheirOwnRgb() = runTest(main.dispatcher) {
        assertEquals("255,0,0", vm(key(lineName = "地铁2号线", lineColor = "118,122,194")).uiState.value.lineColorRgb)
        assertEquals("12,195,163", vm(key(lineName = "地铁4号线")).uiState.value.lineColorRgb)
    }

    @Test
    fun matchesFullNameAndExplicitCityId() = runTest(main.dispatcher) {
        val state = vm(key(lineName = "地铁2号线", cityId = "029")).uiState.value
        assertEquals("常宁宫", state.lineInfo?.fullStart)
        assertEquals("草滩", state.lineInfo?.fullEnd)
        assertEquals("255,0,0", state.lineColorRgb)
    }

    @Test
    fun requestFailureFallsBackToPlaintextRgb() = runTest(main.dispatcher) {
        colorProvider.fail = true
        val state = vm(key(lineColor = "99,101,103")).uiState.value
        assertEquals(false, state.isLoading)
        assertEquals(emptyMap(), state.lineColors)
        assertEquals("99,101,103", state.lineColorRgb)
    }

    @Test
    fun networkFailureLeavesLineInfoNullWithoutCrash() = runTest(main.dispatcher) {
        repo.networkResults["6101"] = Result.failure(IllegalStateException("offline"))
        val state = vm(key()).uiState.value
        assertEquals(false, state.isLoading)
        assertNull(state.lineInfo)
        assertEquals("255,0,0", state.lineColorRgb)
    }
}

/** 西安地铁 2 号线 25 站真实站表：常宁宫 → 草滩（与 HAR 明文全程首末站一致）。 */
private fun xianLine2Network(): MetroNetwork {
    val names = listOf(
        "常宁宫", "何家营", "韦曲南", "航天城", "凤栖原", "三爻", "电视塔", "八里村",
        "小寨", "体育场", "南稍门", "永宁门", "钟楼", "北大街", "安远门", "龙首原",
        "大明宫西", "青少年中心", "凤城五路", "行政中心", "凤城十路", "北苑",
        "西安北站", "红会医院北区", "草滩"
    )
    val line = MetroLine(
        name = "2号线",
        fullName = "地铁2号线",
        colorHex = "",
        order = 2,
        stops = names.mapIndexed { index, name ->
            MetroStop(name, MetroPoint(index.toFloat(), 0f), 108.9 + index, 34.1, false)
        }
    )
    return MetroNetwork("029", "西安市", listOf(line), emptyList(), MetroBounds(0f, 24f, 0f, 0f))
}
