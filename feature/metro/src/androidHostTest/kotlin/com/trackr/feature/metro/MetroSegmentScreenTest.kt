package com.trackr.feature.metro

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.navigation.ScreenKey
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MetroSegmentScreenTest {
    @get:Rule
    val rule = createComposeRule()

    /** 真机 2 号线线网 25 站（与 HAR 明文全程首末站一致）。 */
    private val lineInfo = MetroSegmentLineInfo(
        fullStart = "常宁宫",
        fullEnd = "草滩",
        stops = listOf(
            "常宁宫", "何家营", "韦曲南", "航天城", "凤栖原", "三爻", "电视塔", "八里村",
            "小寨", "体育场", "南稍门", "永宁门", "钟楼", "北大街", "安远门", "龙首原",
            "大明宫西", "青少年中心", "凤城五路", "行政中心", "凤城十路", "北苑",
            "西安北站", "红会医院北区", "草滩"
        )
    )

    /** 算路只给本次乘车区间端点（韦曲南 → 钟楼），不能当成全程首末站。 */
    private val key = ScreenKey.MetroSegment(
        cityId = "076",
        lineName = "2号线",
        boardStopName = "韦曲南",
        alightStopName = "钟楼",
        viaStopNames = listOf("韦曲南", "航天城", "凤栖原", "钟楼"),
        lineColor = "",
        startStation = "韦曲南",
        endStation = "钟楼",
        firstTime = "0600",
        lastTime = "2350",
        rideDurationSeconds = 1620,
        rideDistanceMeters = 13310
    )

    @Test
    fun displaysNetworkTerminalsAndRideInterval_withoutBusWidgets() {
        var backClicks = 0
        var networkClicks = 0
        var toggleClicks = 0
        rule.setContent {
            TrackrTheme {
                MetroSegmentScreen(
                    key = key,
                    onBack = { backClicks++ },
                    onOpenMetroNetwork = { networkClicks++ },
                    lineInfo = lineInfo,
                    lineColorRgb = "255,0,0",
                    fullLineExpanded = false,
                    onToggleFullLine = { toggleClicks++ }
                )
            }
        }

        rule.onNodeWithTag("metro_segment_screen").assertIsDisplayed()
        rule.onNodeWithTag("metro_segment_line_name").assertIsDisplayed()
        rule.onNodeWithText("2号线").assertIsDisplayed()
        rule.onNodeWithText("全程首末站：常宁宫 → 草滩").assertIsDisplayed()
        rule.onNodeWithText("运营 06:00–23:50").assertIsDisplayed()
        rule.onNodeWithText("本次乘车：韦曲南 → 钟楼").assertIsDisplayed()
        rule.onNodeWithText("共 3 站 · 约 27 分钟 · 13.3 km").assertIsDisplayed()
        rule.onNodeWithText("展开线路全程 25 站").assertIsDisplayed()
        rule.onNodeWithTag("metro_segment_stop_list").assertIsDisplayed()
        rule.onNodeWithTag("metro_segment_stop_0").assertIsDisplayed()
        rule.onNodeWithTag("metro_segment_stop_3").assertIsDisplayed()
        rule.onNodeWithText("上车站").assertIsDisplayed()
        rule.onNodeWithText("下车站").assertIsDisplayed()
        // 地铁专属页面不出现公交实时到站、定时提醒、换向等公交控件
        rule.onAllNodesWithText("定时提醒").assertCountEquals(0)
        rule.onAllNodesWithText("换向").assertCountEquals(0)
        rule.onAllNodesWithText("实时公交").assertCountEquals(0)
        rule.onAllNodesWithText("全程首末站：韦曲南 → 钟楼").assertCountEquals(0)

        rule.onNodeWithTag("metro_segment_full_line_toggle").performClick()
        assertEquals(1, toggleClicks)
        rule.onNodeWithTag("metro_segment_open_network").performClick()
        assertEquals(1, networkClicks)
    }

    @Test
    fun expandedFullLine_showsAll25StopsWithBoardAlightMarkers() {
        rule.setContent {
            TrackrTheme {
                MetroSegmentScreen(
                    key = key,
                    onBack = {},
                    onOpenMetroNetwork = {},
                    lineInfo = lineInfo,
                    lineColorRgb = "255,0,0",
                    fullLineExpanded = true,
                    onToggleFullLine = {}
                )
            }
        }

        rule.onNodeWithText("线路全程站点 · 共 25 站").assertIsDisplayed()
        rule.onNodeWithTag("metro_segment_full_line_list").assertIsDisplayed()
        rule.onNodeWithText("常宁宫").assertIsDisplayed()
        rule.onNodeWithText("草滩").assertExists()
        rule.onNodeWithText("收起线路全程 25 站").assertIsDisplayed()
    }

    @Test
    fun withoutNetworkInfo_doesNotPresentRideIntervalAsFullLine() {
        rule.setContent {
            TrackrTheme {
                MetroSegmentScreen(
                    key = key,
                    onBack = {},
                    onOpenMetroNetwork = {},
                    lineInfo = null,
                    lineColorRgb = "255,0,0"
                )
            }
        }

        rule.onAllNodesWithText("全程首末站：韦曲南 → 钟楼").assertCountEquals(0)
        rule.onNodeWithText("本次乘车：韦曲南 → 钟楼").assertIsDisplayed()
        rule.onNodeWithTag("metro_segment_stop_list").assertIsDisplayed()
    }

    @Test
    fun withoutPlaintextStops_showsEmptyStateWithNetworkEntry() {
        rule.setContent {
            TrackrTheme {
                MetroSegmentScreen(
                    key = key.copy(viaStopNames = emptyList()),
                    onBack = {},
                    onOpenMetroNetwork = {},
                    lineInfo = lineInfo,
                    lineColorRgb = "255,0,0"
                )
            }
        }

        rule.onNodeWithText("未获取到该地铁段的经过站点").assertIsDisplayed()
        rule.onAllNodesWithTag("metro_segment_stop_list").assertCountEquals(0)
        rule.onNodeWithTag("metro_segment_open_network").assertIsDisplayed()
    }
}
