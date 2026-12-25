package com.trackr.ui.screens.linedetail

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.BusStop
import com.trackr.core.model.GeoPoint
import com.trackr.core.model.LiveBus
import com.trackr.core.model.TrafficSegment
import com.trackr.ui.screens.linedetail.components.LineTrackCanvas
import com.trackr.ui.screens.linedetail.components.LocalLineTrackAnimationEnabled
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
        mode: LineViewMode = LineViewMode.STOPS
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
        lineViewMode = mode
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
}
