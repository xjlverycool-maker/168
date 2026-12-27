package com.trackr.feature.metro

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.domain.metro.MetroRoutePlanner
import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.NearbyStop
import com.trackr.core.model.NearbyStopLineStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MetroScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private fun render(
        state: MetroUiState,
        events: MutableList<MetroEvent> = mutableListOf(),
        onOpenStop: (NearbyStop, com.trackr.core.model.TransitCity) -> Unit = { _, _ -> }
    ) {
        rule.setContent {
            TrackrTheme {
                MetroScreen(
                    state = state,
                    onEvent = { events += it },
                    onBack = {},
                    onOpenBusStop = onOpenStop
                )
            }
        }
    }

    @Test
    fun loadingAndErrorStates_showRetryAndEmitEvents() {
        val events = mutableListOf<MetroEvent>()
        val loading = mutableStateOf(MetroUiState(isLoading = true))
        rule.setContent {
            TrackrTheme {
                val state = loading.value
                MetroScreen(state = state, onEvent = { events += it }, onBack = {}, onOpenBusStop = { _, _ -> })
            }
        }
        rule.onNodeWithText("正在加载地铁线网…").assertIsDisplayed()
        loading.value = MetroUiState(error = "网络开小差了")
        rule.waitForIdle()
        rule.onNodeWithText("网络开小差了").assertIsDisplayed()
        rule.onNodeWithText("重新加载").performClick()
        assertEquals(listOf<MetroEvent>(MetroEvent.Retry), events)
    }

    @Test
    fun lineChipAndSearchResult_emitSelectLineAndSelectStation() {
        val events = mutableListOf<MetroEvent>()
        render(
            MetroUiState(
                cities = defaultMetroCities(),
                selectedCity = defaultMetroCities().first(),
                network = testNetwork(),
            ),
            events
        )
        rule.onNodeWithTag("metro_line_1号线").performClick()
        assertEquals(MetroEvent.SelectLine("1号线"), events.last())

        rule.onNodeWithTag("metro_station_search").performTextInput("D")
        rule.waitForIdle()
        rule.onNodeWithTag("metro_search_results").assertIsDisplayed()
        rule.onNode(hasText("D") and hasAnyAncestor(hasTestTag("metro_search_results"))).performClick()
        assertEquals(MetroEvent.SelectStation("D"), events.last())
    }

    @Test
    fun stationCard_showsLineBadgesAndActions_nearbyStopOpensBusStop() {
        val events = mutableListOf<MetroEvent>()
        var openedStop: NearbyStop? = null
        var openedCity: com.trackr.core.model.TransitCity? = null
        val stop = NearbyStop(
            stopId = "s1", name = "钟楼公交站", distanceMeters = 120, wgsLat = 34.1, wgsLng = 108.9,
            lines = listOf(
                NearbyStopLineStatus(
                    BusLineDirection("l1", "4路", startStop = "A", endStop = "B"),
                    1, "s1", "钟楼公交站"
                )
            )
        )
        val city = testTransitCity("6101", "西安市")
        render(
            MetroUiState(
                cities = defaultMetroCities(),
                selectedCity = defaultMetroCities().first(),
                network = testNetwork(),
                selectedStationName = "B",
                nearbyStops = listOf(stop),
                nearbyCity = city,
            ),
            events,
            onOpenStop = { s, c -> openedStop = s; openedCity = c }
        )
        rule.onNodeWithTag("metro_station_card").assertIsDisplayed()
        rule.onNodeWithText("换乘站 · 2 条线路").assertIsDisplayed()
        rule.onNodeWithTag("metro_set_origin").performClick()
        assertEquals(MetroEvent.SetOrigin("B"), events.last())
        rule.onNodeWithTag("metro_set_destination").performClick()
        assertEquals(MetroEvent.SetDestination("B"), events.last())
        rule.onNodeWithTag("metro_load_nearby").performClick()
        assertEquals(MetroEvent.LoadNearbyStops, events.last())

        rule.onNodeWithTag("metro_nearby_stop_0").performClick()
        assertEquals(stop, openedStop)
        assertEquals(city, openedCity)
    }

    @Test
    fun routeCard_showsLegsAndSummary_andSwapCloseEvents() {
        val events = mutableListOf<MetroEvent>()
        val plan = MetroRoutePlanner.plan(testNetwork(), "A", "D")!!
        render(
            MetroUiState(
                selectedCity = defaultMetroCities().first(),
                network = testNetwork(),
                selectedStationName = "D",
                routePlan = plan,
            ),
            events
        )
        rule.onNodeWithTag("metro_route_card").assertIsDisplayed()
        rule.onNodeWithText("共 2 站 · 换乘 1 次").assertIsDisplayed()
        rule.onNodeWithText("在 B 站内换乘").assertIsDisplayed()
        rule.onNodeWithTag("metro_route_swap").performClick()
        assertEquals(MetroEvent.SwapEndpoints, events.last())
        rule.onNodeWithTag("metro_route_close").performClick()
        assertEquals(MetroEvent.ClearRoute, events.last())
    }

    @Test
    fun cityPicker_showsSupportedCities_andSelectsAnotherCity() {
        val events = mutableListOf<MetroEvent>()
        render(
            MetroUiState(
                cities = defaultMetroCities(),
                selectedCity = defaultMetroCities().first(),
                network = testNetwork(),
                isCityPickerOpen = true,
            ),
            events
        )
        rule.onNodeWithText("选择地铁城市").assertIsDisplayed()
        rule.onNodeWithTag("metro_city_0755").performClick()
        val event = events.last()
        assertTrue(event is MetroEvent.SelectCity)
        assertEquals("深圳市", (event as MetroEvent.SelectCity).city.codeName())
    }

    @Test
    fun mapFloatingToolbar_startsExpanded_andShowsCorePlusZoomControls() {
        render(
            MetroUiState(
                cities = defaultMetroCities(),
                selectedCity = defaultMetroCities().first(),
                network = testNetwork(),
            )
        )
        // 方案 A：初始展开 —— 64dp 核心操作 + 两侧关联操作（放大 / 缩小）
        rule.onNodeWithTag("metro_toolbar_expanded").assertIsDisplayed()
        rule.onNodeWithTag("metro_map_control_放大").assertIsDisplayed()
        rule.onNodeWithTag("metro_map_control_缩小").assertIsDisplayed()
        rule.onNodeWithTag("metro_map_control_核心操作").assertIsDisplayed()
        rule.onNodeWithContentDescription("放大地图").assertIsDisplayed()
        rule.onNodeWithContentDescription("缩小地图").assertIsDisplayed()
        // 主操作在未选站时是复位全图
        rule.onNodeWithContentDescription("复位地图").assertIsDisplayed()
    }

    @Test
    fun mapFloatingToolbar_collapsesWhileBrowsingMap_keepsCoreButton_andExpandsOnTap() {
        render(
            MetroUiState(
                cities = defaultMetroCities(),
                selectedCity = defaultMetroCities().first(),
                network = testNetwork(),
            )
        )
        rule.onNodeWithTag("metro_toolbar_expanded").assertExists()

        // 拖动线路图：关联按钮收起，只保留核心操作，避免遮挡线路
        rule.onNodeWithTag("metro_map").performTouchInput {
            swipe(start = center, end = center + Offset(140f, 0f), durationMillis = 200)
        }
        rule.waitForIdle()
        rule.onNodeWithTag("metro_toolbar_collapsed").assertExists()
        rule.onNodeWithTag("metro_map_control_核心操作").assertIsDisplayed()
        rule.onNodeWithTag("metro_map_control_放大").assertDoesNotExist()
        rule.onNodeWithTag("metro_map_control_缩小").assertDoesNotExist()

        // 轻点线路图后重新展开（画布带 onDoubleTap，单击要等双击超时 300ms 后才回调）
        rule.onNodeWithTag("metro_map").performTouchInput { click(center) }
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        rule.onNodeWithTag("metro_toolbar_expanded").assertExists()
        rule.onNodeWithTag("metro_map_control_放大").assertIsDisplayed()
    }

    @Test
    fun mapFloatingToolbar_zoomAndFocusButtons_respondWithoutEmittingNavigationEvents() {
        val events = mutableListOf<MetroEvent>()
        render(
            MetroUiState(
                cities = defaultMetroCities(),
                selectedCity = defaultMetroCities().first(),
                network = testNetwork(),
            ),
            events
        )
        rule.onNodeWithTag("metro_map_control_放大").performClick()
        rule.onNodeWithTag("metro_map_control_缩小").performClick()
        rule.onNodeWithTag("metro_map_control_核心操作").performClick()
        rule.waitForIdle()
        // 工具栏只操作画布缩放/复位，不冒泡成选站等业务事件
        assertTrue(events.isEmpty())
        rule.onNodeWithTag("metro_toolbar_expanded").assertExists()
    }

    private fun com.trackr.core.model.MetroCity.codeName(): String = cityName
}
