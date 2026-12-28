package com.trackr.ui.components.timetable

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.DataSourceType
import com.trackr.core.model.LineTimetable
import com.trackr.core.model.TimetableScheduleTag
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

    @Test
    fun testTimetableBottomSheet_forecastHistoryTabsAndEmptyStates() {
        val timetable = LineTimetable(
            lineId = "line_740",
            lineName = "740",
            nextDeparture = "08:15",
            nextDepartureSource = "今日发车预测",
            todayDepartures = listOf("06:30", "07:00", "08:15", "16:10"),
            segments = listOf(
                TimetableSegment(
                    fromTime = "06:00",
                    toTime = "10:00",
                    intervalMinutes = 8,
                    departures = listOf("06:30", "07:00", "08:15"),
                    rushType = 1
                ),
                TimetableSegment(
                    fromTime = "16:00",
                    toTime = "20:00",
                    intervalMinutes = 12,
                    departures = listOf("16:10"),
                    rushType = 2
                )
            ),
            yesterdaySegments = listOf(
                TimetableSegment(
                    fromTime = "06:00",
                    toTime = "16:00",
                    departures = listOf("12:35", "13:04"),
                    rushType = 0
                ),
                TimetableSegment(
                    fromTime = "16:00",
                    toTime = "20:00",
                    departures = listOf("16:10", "17:10"),
                    rushType = 2
                )
            ),
            yesterdayDepartures = listOf("12:35", "13:04", "16:10", "17:10"),
            beforeYesterdaySegments = listOf(
                TimetableSegment(
                    fromTime = "06:00",
                    toTime = "10:00",
                    departures = listOf("06:05", "06:25"),
                    rushType = 1
                )
            ),
            beforeYesterdayDepartures = listOf("06:05", "06:25"),
            scheduleTags = listOf(TimetableScheduleTag(name = "工作日", tip = "周一至周五运营")),
            predictionTips = "根据历史班次和用户反馈数据预测，发车时间可能根据运营情况调整，请关注实时信息。",
            timeTableType = 3,
            currentSegmentIndex = 0,
            currentDepartureIndex = 2,
            historyDepDesc = "历史数据仅供参考，请谨慎参考"
        )
        val line = BusLineDirection(
            lineId = "line_740",
            name = "740",
            direction = 1,
            startStop = "樊家十字",
            endStop = "太乙小学",
            source = DataSourceType.CUSTOM
        )

        composeTestRule.setContent {
            TrackrTheme {
                TimetableBottomSheet(timetable = timetable, line = line, onDismiss = {})
            }
        }

        // 顶部双页签 + 今日预测说明 + 标签
        composeTestRule.onNodeWithText("今日预测").assertIsDisplayed()
        composeTestRule.onNodeWithText("历史班次").assertExists()
        composeTestRule.onNodeWithText("根据历史班次和用户反馈数据预测，发车时间可能根据运营情况调整，请关注实时信息。").assertExists()
        composeTestRule.onNodeWithText("工作日：周一至周五运营").assertExists()
        // 早高峰标签（时段间隔 + 分组卡片各一处）
        composeTestRule.onAllNodesWithText("早高峰").assertCountEquals(2)
        composeTestRule.onAllNodesWithText("晚高峰").assertCountEquals(2)

        // 切到历史班次：昨天 / 前天 + 时段默认折叠
        composeTestRule.onNodeWithText("历史班次").performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("昨天").assertExists()
        composeTestRule.onNodeWithText("前天").assertExists()
        composeTestRule.onNodeWithText("06:00~16:00").assertExists()
        composeTestRule.onNodeWithText("16:00~20:00").assertExists()
        // 折叠时班次不显示；点开时段后显示三列网格里的班次
        composeTestRule.onAllNodesWithText("12:35").assertCountEquals(0)
        composeTestRule.onNodeWithText("16:00~20:00").performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("16:10").assertExists()
        composeTestRule.onNodeWithText("17:10").assertExists()
        composeTestRule.onNodeWithText("历史数据仅供参考，请谨慎参考").assertExists()

        // 切到前天：显示前天自己的时段和班次
        composeTestRule.onNodeWithText("前天").performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("06:00~10:00").assertExists()
        // 新的一天同样默认折叠，点开后才显示前天自己的班次
        composeTestRule.onNodeWithText("06:00~10:00").performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("06:05").assertExists()
        composeTestRule.onNodeWithText("06:25").assertExists()
    }

    @Test
    fun testTimetableBottomSheet_emptyForecastAndHistory() {
        val timetable = LineTimetable(
            lineId = "line_740",
            lineName = "740",
            predictionTips = "根据历史班次和用户反馈数据预测，发车时间可能根据运营情况调整，请关注实时信息。",
            timeTableType = 0
        )
        val line = BusLineDirection(
            lineId = "line_740",
            name = "740",
            direction = 1,
            startStop = "樊家十字",
            endStop = "太乙小学",
            source = DataSourceType.CUSTOM
        )

        composeTestRule.setContent {
            TrackrTheme {
                TimetableBottomSheet(timetable = timetable, line = line, onDismiss = {})
            }
        }

        composeTestRule.onNodeWithText("受路况、发车计划、运营情况等因素影响\n该线路暂时无法提供发车时间预测服务").assertExists()
        composeTestRule.onAllNodesWithText("预计下一班发车").assertCountEquals(0)

        composeTestRule.onNodeWithText("历史班次").performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("小车暂时没有收录该线路的历史数据").assertExists()
    }
}
