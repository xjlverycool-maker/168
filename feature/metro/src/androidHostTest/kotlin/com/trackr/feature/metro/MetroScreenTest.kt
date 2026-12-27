package com.trackr.feature.metro

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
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
import androidx.compose.ui.unit.dp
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
    fun mapControls_stayVisibleAtBottomEnd_whileBrowsingMap() {
        render(
            MetroUiState(
                cities = defaultMetroCities(),
                selectedCity = defaultMetroCities().first(),
                network = testNetwork(),
            )
        )
        // 紧凑控件组固定在右下角，且不遮挡右侧整片线路
        val map = rule.onNodeWithTag("metro_map").fetchSemanticsNode().boundsInRoot
        val controls = rule.onNodeWithTag("metro_toolbar_expanded").fetchSemanticsNode().boundsInRoot
        assertTrue(controls.right <= map.right)
        assertTrue(controls.bottom <= map.bottom)
        assertTrue(controls.right > map.left + map.width * 0.75f)
        assertTrue(controls.width <= with(rule.density) { 48.dp.toPx() })

        // 拖动线路图后按钮仍然可见（不再折叠收起）
        rule.onNodeWithTag("metro_map").performTouchInput {
            swipe(start = center, end = center + Offset(140f, 0f), durationMillis = 200)
        }
        rule.waitForIdle()
        rule.onNodeWithTag("metro_map_control_放大").assertIsDisplayed()
        rule.onNodeWithTag("metro_map_control_缩小").assertIsDisplayed()
        rule.onNodeWithTag("metro_map_control_核心操作").assertIsDisplayed()
    }

    @Test
    fun mapControls_disableZoomButtonsAtMinAndMaxExtremes() {
        render(
            MetroUiState(
                cities = defaultMetroCities(),
                selectedCity = defaultMetroCities().first(),
                network = testNetwork(),
            )
        )
        // 初始 1x：缩小已不可点
        rule.onNodeWithTag("metro_map_control_缩小").assertIsNotEnabled()
        rule.onNodeWithTag("metro_map_control_放大").assertIsEnabled()

        // 1.4^6 > 6x，连续放大到上限后放大按钮自动置灰
        repeat(6) { rule.onNodeWithTag("metro_map_control_放大").performClick() }
        rule.waitForIdle()
        rule.onNodeWithTag("metro_map_control_放大").assertIsNotEnabled()
        rule.onNodeWithTag("metro_map_control_缩小").assertIsEnabled()

        // 连续缩小回 1x 后缩小按钮置灰
        repeat(7) { rule.onNodeWithTag("metro_map_control_缩小").performClick() }
        rule.waitForIdle()
        rule.onNodeWithTag("metro_map_control_缩小").assertIsNotEnabled()
        rule.onNodeWithTag("metro_map_control_放大").assertIsEnabled()
    }

    @Test
    fun mapControls_moveAboveStationCard_andShowLocateAction() {
        render(
            MetroUiState(
                cities = defaultMetroCities(),
                selectedCity = defaultMetroCities().first(),
                network = testNetwork(),
                selectedStationName = "B",
            )
        )
        rule.mainClock.advanceTimeBy(1000)
        rule.waitForIdle()
        val card = rule.onNodeWithTag("metro_station_card").fetchSemanticsNode().boundsInRoot
        val controls = rule.onNodeWithTag("metro_toolbar_expanded").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "controls bottom ${controls.bottom} should be above card top ${card.top}",
            controls.bottom <= card.top
        )
        rule.onNodeWithContentDescription("定位所选站点").assertIsDisplayed()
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

    @Test
    fun mapTap_stationSelectsStation_blankClosesCard() {
        val events = mutableListOf<MetroEvent>()
        render(
            MetroUiState(
                cities = defaultMetroCities(),
                selectedCity = defaultMetroCities().first(),
                network = testNetwork(),
            ),
            events
        )
        val map = rule.onNodeWithTag("metro_map").fetchSemanticsNode().boundsInRoot
        val w = map.width
        val h = map.height
        val padding = with(rule.density) { MetroMapPadding.toPx() }
        val fit = fitMetroBounds(testNetwork().bounds, w, h, padding)
        // 点线路图上的 B 站
        val posB = fit.toScreen(com.trackr.core.model.MetroPoint(1f, 0f), w, h, 1f, Offset.Zero)
        rule.onNodeWithTag("metro_map").performTouchInput { click(posB) }
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        assertEquals(MetroEvent.SelectStation("B"), events.last())

        // 点空白处（右上角远离站点）关闭站点卡
        rule.onNodeWithTag("metro_map").performTouchInput { click(Offset(w - 2f, 2f)) }
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        assertEquals(MetroEvent.CloseStation, events.last())
    }

    @Test
    fun mapTap_lineNameBadge_selectsLine() {
        val events = mutableListOf<MetroEvent>()
        val anchor = com.trackr.core.model.MetroPoint(1.5f, 1.5f)
        val network = testNetwork().let { net ->
            net.copy(
                lines = net.lines.map { line ->
                    if (line.name == "2号线") line.copy(labelPositions = listOf(anchor)) else line
                }
            )
        }
        render(
            MetroUiState(
                cities = defaultMetroCities(),
                selectedCity = defaultMetroCities().first(),
                network = network,
            ),
            events
        )
        val map = rule.onNodeWithTag("metro_map").fetchSemanticsNode().boundsInRoot
        val w = map.width
        val h = map.height
        val padding = with(rule.density) { MetroMapPadding.toPx() }
        val gap = with(rule.density) { 3.dp.toPx() }
        val fit = fitMetroBounds(network.bounds, w, h, padding)
        val anchorPos = fit.toScreen(anchor, w, h, 1f, Offset.Zero)
        // lp 色块画在锚点上方；取色块底部内侧一点（远离任何站点）
        rule.onNodeWithTag("metro_map").performTouchInput {
            click(Offset(anchorPos.x + 1f, anchorPos.y - gap - 1f))
        }
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        assertEquals(MetroEvent.SelectLine("2号线"), events.last())
    }

    private fun com.trackr.core.model.MetroCity.codeName(): String = cityName
}
