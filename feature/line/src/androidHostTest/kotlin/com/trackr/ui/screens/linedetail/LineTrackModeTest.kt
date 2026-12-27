package com.trackr.ui.screens.linedetail

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.BusStop
import com.trackr.core.model.GeoPoint
import com.trackr.core.model.LiveBus
import com.trackr.core.model.TrackingSessionState
import com.trackr.core.model.TrafficSegment
import com.trackr.ui.screens.linedetail.components.BusTrackCalloutBubble
import com.trackr.ui.screens.linedetail.components.LineTrackCanvas
import com.trackr.ui.screens.linedetail.components.LocalLineTrackAnimationEnabled
import com.trackr.ui.screens.linedetail.components.TrackProjection
import com.trackr.ui.screens.linedetail.components.busMarkerScreenPositions
import com.trackr.ui.screens.linedetail.components.resolveBusTrackAnchor
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 线路详情「站表 / 轨迹」切换与轨迹画布渲染（测试关闭脉冲动画，避免无限帧动画） */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LineTrackModeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val line = BusLineDirection(
        lineId = "line_001",
        name = "302路",
        direction = 0,
        startStop = "科技园",
        endStop = "火车站",
        firstTime = "05:30",
        lastTime = "23:30"
    )

    private val stops = listOf(
        BusStop(stopId = "s1", name = "科技园", order = 1, wgsLat = 22.60, wgsLng = 108.30, polylineIndex = 0),
        BusStop(stopId = "s2", name = "人民广场", order = 2, wgsLat = 22.605, wgsLng = 108.305, polylineIndex = 1),
        BusStop(stopId = "s3", name = "火车站", order = 3, wgsLat = 22.61, wgsLng = 108.31, polylineIndex = 2)
    )

    private val polyline = listOf(
        GeoPoint(lat = 22.60, lng = 108.30),
        GeoPoint(lat = 22.605, lng = 108.305),
        GeoPoint(lat = 22.61, lng = 108.31)
    )

    private val traffic = listOf(
        TrafficSegment(congestionLevel = "green", speedMetersPerMin = 300.0),
        TrafficSegment(congestionLevel = "red", speedMetersPerMin = 90.0)
    )

    private val buses = listOf(
        LiveBus(
            busId = "b1",
            plateOrFleetNo = "测A00001",
            order = 2,
            wgsLat = 22.603,
            wgsLng = 108.303,
            angle = 45f,
            polylineIndex = 1
        ),
        LiveBus(
            busId = "b2",
            plateOrFleetNo = "测A00002",
            order = 3,
            wgsLat = 22.608,
            wgsLng = 108.308,
            angle = 45f
        )
    )

    private fun stateOf(
        withPolyline: Boolean = true,
        mode: LineViewMode = LineViewMode.STOPS,
        trackingSession: TrackingSessionState = TrackingSessionState()
    ) = LineDetailUiState(
        lineNameHint = line.name,
        isLoading = false,
        static = LineStatic(
            line = line,
            reverseDirection = null,
            stops = stops,
            polyline = if (withPolyline) polyline else emptyList(),
            trafficSegments = if (withPolyline) traffic else emptyList()
        ),
        selectedStop = stops[1],
        live = LineLive(buses = buses),
        lineViewMode = mode,
        trackingSession = trackingSession
    )

    private fun showScreen(state: LineDetailUiState, onEvent: (LineDetailEvent) -> Unit = {}) {
        composeTestRule.setContent {
            CompositionLocalProvider(LocalLineTrackAnimationEnabled provides false) {
                TrackrTheme {
                    LineDetailScreen(state = state, onEvent = onEvent)
                }
            }
        }
    }

    @Test
    fun withPolyline_showsViewToggleAndEmitsModeEvent() {
        var lastEvent: LineDetailEvent? = null
        showScreen(stateOf(withPolyline = true)) { lastEvent = it }

        composeTestRule.onNodeWithText("站表").assertExists()
        composeTestRule.onNodeWithText("轨迹").assertExists()
        composeTestRule.onNodeWithText("轨迹").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(LineDetailEvent.SetLineViewMode(LineViewMode.TRACK), lastEvent)
    }

    @Test
    fun withoutPolyline_hidesViewToggle() {
        showScreen(stateOf(withPolyline = false))
        composeTestRule.onNodeWithText("站表").assertDoesNotExist()
        composeTestRule.onNodeWithText("轨迹").assertDoesNotExist()
        composeTestRule.onNodeWithTag("line_track_canvas").assertDoesNotExist()
    }

    @Test
    fun trackMode_rendersCanvasAndCenterButtonEmitsEvent() {
        var lastEvent: LineDetailEvent? = null
        showScreen(stateOf(withPolyline = true, mode = LineViewMode.TRACK)) { lastEvent = it }

        composeTestRule.onNodeWithTag("line_track_canvas").assertExists()
        composeTestRule.onNodeWithText("居中当前候车站").assertExists()
        composeTestRule.onNodeWithText("居中当前候车站").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(LineDetailEvent.CenterTrackOnStop, lastEvent)
    }

    @Test
    fun canvas_rendersVehiclesAndStopAndNotifiesCenterClick() {
        var centered = 0
        composeTestRule.setContent {
            CompositionLocalProvider(LocalLineTrackAnimationEnabled provides false) {
                TrackrTheme {
                    LineTrackCanvas(
                        polyline = polyline,
                        stops = stops,
                        buses = buses,
                        trafficSegments = traffic,
                        selectedStop = stops[1],
                        centerRequestToken = 0,
                        onCenterCurrentStop = { centered += 1 }
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("line_track_canvas").assertExists()
        composeTestRule.onNodeWithTag("line_track_center_button").performClick()
        assertEquals(1, centered)
    }

    @Test
    fun canvas_snapsMissingAndOutOfRangeBusPolylineIndexWithoutHanging() {
        val snappedBuses = listOf(
            // index 缺失、仅经纬度有效
            LiveBus(busId = "b1", plateOrFleetNo = "测A00011", order = 2, wgsLat = 22.603, wgsLng = 108.303),
            // index 越界、经纬度有效
            LiveBus(
                busId = "b2",
                plateOrFleetNo = "测A00012",
                order = 3,
                wgsLat = 22.608,
                wgsLng = 108.308,
                polylineIndex = 99
            )
        )
        composeTestRule.setContent {
            CompositionLocalProvider(LocalLineTrackAnimationEnabled provides false) {
                TrackrTheme {
                    LineTrackCanvas(
                        polyline = polyline,
                        stops = stops,
                        buses = snappedBuses,
                        trafficSegments = traffic,
                        selectedStop = stops[1],
                        centerRequestToken = 0,
                        onCenterCurrentStop = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("line_track_canvas").assertExists()
        // 动画关闭时直接落位，waitForIdle 不应被帧动画阻塞
        composeTestRule.waitForIdle()
    }

    @Test
    fun canvas_tapBusMarker_showsCalloutBubbleAndCloseButtonDismisses() {
        composeTestRule.setContent {
            CompositionLocalProvider(LocalLineTrackAnimationEnabled provides false) {
                TrackrTheme {
                    LineTrackCanvas(
                        polyline = polyline,
                        stops = stops,
                        buses = buses,
                        trafficSegments = traffic,
                        selectedStop = stops[1],
                        centerRequestToken = 0,
                        onCenterCurrentStop = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("bus_track_callout_bubble").assertDoesNotExist()
        // b1 位于 polyline[1]，投影落在画布正中心
        composeTestRule.onNodeWithTag("line_track_canvas").performTouchInput { click(center) }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("bus_track_callout_bubble").assertExists()
        composeTestRule.onNodeWithText("测A00001").assertExists()
        composeTestRule.onNodeWithText("即将到站").assertExists()

        composeTestRule.onNodeWithTag("btn_close_bus_callout").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("bus_track_callout_bubble").assertDoesNotExist()
    }

    @Test
    fun canvas_tapBlankArea_dismissesCalloutBubble() {
        composeTestRule.setContent {
            CompositionLocalProvider(LocalLineTrackAnimationEnabled provides false) {
                TrackrTheme {
                    LineTrackCanvas(
                        polyline = polyline,
                        stops = stops,
                        buses = buses,
                        trafficSegments = traffic,
                        selectedStop = stops[1],
                        centerRequestToken = 0,
                        onCenterCurrentStop = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("line_track_canvas").performTouchInput { click(center) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("bus_track_callout_bubble").assertExists()

        // 点击画布左上角空白处：未命中车辆，气泡收起
        composeTestRule.onNodeWithTag("line_track_canvas").performTouchInput { click(Offset(16f, 16f)) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("bus_track_callout_bubble").assertDoesNotExist()
    }

    @Test
    fun canvas_calloutBubble_followsRealtimeRefreshAndClosesWhenBusLeaves() {
        val liveBuses = mutableStateOf(buses)
        composeTestRule.setContent {
            CompositionLocalProvider(LocalLineTrackAnimationEnabled provides false) {
                TrackrTheme {
                    LineTrackCanvas(
                        polyline = polyline,
                        stops = stops,
                        buses = liveBuses.value,
                        trafficSegments = traffic,
                        selectedStop = stops[1],
                        centerRequestToken = 0,
                        onCenterCurrentStop = {}
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("line_track_canvas").performTouchInput { click(center) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("即将到站").assertExists()

        // 轮询刷新：同一辆车的最新 ETA / 距离 / 下一站同步进已打开的气泡
        liveBuses.value = listOf(
            buses[0].copy(
                etaSeconds = 120,
                distanceToTargetMeters = 320,
                nextStopName = "人民广场"
            ),
            buses[1]
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("bus_track_callout_bubble").assertExists()
        composeTestRule.onNodeWithText("开往：人民广场").assertExists()
        composeTestRule.onNodeWithText("即将到站 · 约 2 分钟 · 320米").assertExists()

        // 车辆下线（驶过终点）：气泡自动关闭
        liveBuses.value = listOf(buses[1])
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("bus_track_callout_bubble").assertDoesNotExist()
    }

    @Test
    fun canvas_calloutBubble_trackButtonEmitsToggleTrackBusEvent() {
        var lastEvent: LineDetailEvent? = null
        showScreen(stateOf(withPolyline = true, mode = LineViewMode.TRACK)) { lastEvent = it }

        composeTestRule.onNodeWithTag("line_track_canvas").performTouchInput { click(center) }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("bus_track_callout_bubble").assertExists()
        composeTestRule.onNodeWithText("追踪此车 · 到站提醒").assertExists()
        composeTestRule.onNodeWithTag("btn_callout_track_bus").performClick()
        assertEquals(LineDetailEvent.ToggleTrackBus(buses[0]), lastEvent)
    }

    @Test
    fun canvas_calloutBubble_trackedBusShowsActiveTrackingState() {
        val state = stateOf(withPolyline = true, mode = LineViewMode.TRACK).copy(
            trackingSession = TrackingSessionState(
                isActive = true,
                lineId = line.lineId,
                targetOrder = stops[1].order,
                pinnedBusId = "b1",
                pinnedPlate = "测A00001"
            )
        )
        var lastEvent: LineDetailEvent? = null
        showScreen(state) { lastEvent = it }

        composeTestRule.onNodeWithTag("line_track_canvas").performTouchInput { click(center) }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("正在追踪此车").assertExists()
        composeTestRule.onNodeWithTag("btn_callout_track_bus").performClick()
        assertEquals(LineDetailEvent.ToggleTrackBus(buses[0]), lastEvent)
    }

    @Test
    fun calloutBubble_passedBusShowsAlightReminderAndDispatchesClick() {
        var clicked: LiveBus? = null
        composeTestRule.setContent {
            TrackrTheme {
                BusTrackCalloutBubble(
                    bus = LiveBus(
                        busId = "b3",
                        plateOrFleetNo = "测A00003",
                        order = 4,
                        nextStopName = "火车站"
                    ),
                    targetStopName = "人民广场",
                    targetOrder = 2,
                    isHeadingToTarget = false,
                    isTrackingThisBus = false,
                    onTrackBusClick = { clicked = it },
                    onDismiss = {}
                )
            }
        }

        composeTestRule.onNodeWithText("下车提醒").assertExists()
        composeTestRule.onNodeWithTag("btn_callout_track_bus").performClick()
        assertEquals("b3", clicked?.busId)
    }

    @Test
    fun canvas_focusButton_centersSelectedBusAndRevertsAfterDismiss() {
        val focusBus = LiveBus(
            busId = "b2",
            plateOrFleetNo = "测A00002",
            order = 3,
            wgsLat = 22.61,
            wgsLng = 108.31,
            polylineIndex = 2
        )
        var centerClicks = 0
        composeTestRule.setContent {
            CompositionLocalProvider(LocalLineTrackAnimationEnabled provides false) {
                TrackrTheme {
                    LineTrackCanvas(
                        polyline = polyline,
                        stops = stops,
                        buses = listOf(focusBus),
                        trafficSegments = traffic,
                        selectedStop = stops[1],
                        centerRequestToken = 0,
                        onCenterCurrentStop = { centerClicks += 1 }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val canvasSize = composeTestRule.onNodeWithTag("line_track_canvas").fetchSemanticsNode().size
        val projection = TrackProjection.of(polyline, canvasSize)
        val anchors = mapOf("b2" to resolveBusTrackAnchor(focusBus, polyline))
        val busScreenPos = busMarkerScreenPositions(
            buses = listOf(focusBus),
            anchors = anchors,
            smoothCoordinates = emptyMap(),
            projection = projection,
            canvasSize = canvasSize,
            zoom = 1f,
            pan = Offset.Zero
        ).getValue("b2")

        // 未选中车辆：保持「居中当前候车站」
        composeTestRule.onNodeWithText("居中当前候车站").assertExists()

        // 点击车辆标记 → 气泡弹出，按钮切换为「聚焦车辆」
        composeTestRule.onNodeWithTag("line_track_canvas").performTouchInput { click(busScreenPos) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("bus_track_callout_bubble").assertExists()
        composeTestRule.onNodeWithText("聚焦车辆").assertExists()

        // 点击「聚焦车辆」：动画关闭时直接落位到 1.8x 并把车辆移到画布中心
        composeTestRule.onNodeWithTag("line_track_center_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, centerClicks)

        // 车辆现在位于画布中心：点击中心命中同一辆车并切换收起气泡
        composeTestRule.onNodeWithTag("line_track_canvas").performTouchInput { click(center) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("bus_track_callout_bubble").assertDoesNotExist()
        // 气泡关闭后按钮恢复为「居中当前候车站」
        composeTestRule.onNodeWithText("居中当前候车站").assertExists()
        composeTestRule.onNodeWithText("聚焦车辆").assertDoesNotExist()

        // 再点按钮走原有「居中当前候车站」事件
        composeTestRule.onNodeWithTag("line_track_center_button").performClick()
        assertEquals(1, centerClicks)
    }
}
