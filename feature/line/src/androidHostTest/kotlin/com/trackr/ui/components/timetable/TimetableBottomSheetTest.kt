package com.trackr.ui.components.timetable

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.DataSourceType
import com.trackr.core.model.LineTimetable
import com.trackr.core.model.TimetableSegment
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TimetableBottomSheetTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun testTimetableBottomSheet_rendersTimetableInfo() {
        val timetable = LineTimetable(
            lineId = "line_001",
            lineName = "49路",
            nextDeparture = "08:15",
            nextDepartureSource = "今日预测",
            segments = listOf(
                TimetableSegment(fromTime = "06:00", toTime = "09:00", intervalMinutes = 8)
            ),
            todayDepartures = listOf("08:15", "08:23", "08:31"),
            depDesc = "发车时刻仅供参考，请提前候车"
        )
        val line = BusLineDirection(
            lineId = "line_001",
            name = "49路",
            direction = 0,
            startStop = "汉口路",
            endStop = "上海体育馆",
            source = DataSourceType.CUSTOM
        )
        var dismissed = false

        composeTestRule.setContent {
            TrackrTheme {
                TimetableBottomSheet(
                    timetable = timetable,
                    line = line,
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeTestRule.onNodeWithText("49路 发车时刻表").assertIsDisplayed()
        composeTestRule.onNodeWithText("始发站：汉口路 → 终点：上海体育馆").assertIsDisplayed()
        composeTestRule.onNodeWithText("预计下一班发车：08:15 （今日预测）").assertIsDisplayed()
        // 运营时段在「发车间隔」和「按时段」分组卡片里各出现一次
        composeTestRule.onAllNodesWithText("06:00 – 09:00").assertCountEquals(2)
        composeTestRule.onNodeWithText("8 分钟/班").assertIsDisplayed()
        composeTestRule.onNodeWithText("按时段").assertExists()
        composeTestRule.onNodeWithText("完整列表").assertExists()
        composeTestRule.onNodeWithText("3 班 · 8 分钟/班").assertExists()
        // 班次区在弹窗中部，测试窗口较矮时可能在可视区外，只断言存在
        composeTestRule.onNodeWithText("08:15").assertExists()
        composeTestRule.onNodeWithText("08:23").assertExists()
        composeTestRule.onNodeWithText("08:31").assertExists()
        composeTestRule.onNodeWithText("发车时刻仅供参考，请提前候车").assertExists()
    }
}
