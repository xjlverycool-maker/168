package com.trackr.ui.components.timetable

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.DataSourceType
import com.trackr.core.model.LineTimetable
import com.trackr.core.model.TimetableDeparture
import com.trackr.core.model.TimetableDepartureStatus
import com.trackr.core.model.TimetableGroup
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 分组时刻表弹层：摘要卡、当前分组自动展开高亮、高峰 SuggestionChip、停发删除线徽标、备注弹窗 */
@RunWith(RobolectricTestRunner::class)
class GroupedTimetableSheetTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val line = BusLineDirection(
        lineId = "line_001",
        name = "10路",
        direction = 0,
        startStop = "起点站",
        endStop = "终点站",
        source = DataSourceType.CUSTOM
    )

    private fun groupedTimetable(planned: Boolean = true) = LineTimetable(
        lineId = "line_001",
        lineName = "10路",
        nextDepartureTime = "08:15",
        isPlannedSchedule = planned,
        groups = listOf(
            TimetableGroup(
                title = "工作日",
                peakLabel = "早高峰",
                isCurrentGroup = true,
                departures = listOf(
                    TimetableDeparture(
                        time = "07:30",
                        status = TimetableDepartureStatus.PAST,
                        isCancelled = true,
                        badgeText = "停发",
                        noteDetail = "车辆检修"
                    ),
                    TimetableDeparture(time = "08:15", status = TimetableDepartureStatus.CURRENT),
                    TimetableDeparture(time = "09:00", status = TimetableDepartureStatus.UPCOMING)
                )
            ),
            TimetableGroup(
                title = "周末",
                peakLabel = null,
                isCurrentGroup = false,
                departures = listOf(TimetableDeparture(time = "10:00", status = TimetableDepartureStatus.UPCOMING))
            )
        )
    )

    private fun show(timetable: LineTimetable) {
        composeTestRule.setContent {
            TrackrTheme {
                TimetableBottomSheet(timetable = timetable, line = line, onDismiss = {})
            }
        }
    }

    @Test
    fun groupedSheet_showsSummaryCurrentGroupFirstAndCollapsesOthers() {
        show(groupedTimetable())

        composeTestRule.onNodeWithText("下一班预计 08:15 发车").assertExists()
        composeTestRule.onNodeWithText("计划时刻表").assertExists()
        composeTestRule.onNodeWithText("工作日").assertExists()
        composeTestRule.onNodeWithText("早高峰").assertExists()
        // 当前分组默认展开：班次和停发徽标可见
        composeTestRule.onNodeWithText("07:30").assertExists()
        composeTestRule.onNodeWithText("08:15").assertExists()
        composeTestRule.onNodeWithText("停发").assertExists()
        // 非当前分组默认折叠，点击分组标题后展开
        composeTestRule.onNodeWithText("10:00").assertDoesNotExist()
        composeTestRule.onNodeWithText("周末").performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("10:00").assertExists()
    }

    @Test
    fun groupedSheet_estimatedDisclaimer() {
        show(groupedTimetable(planned = false))
        composeTestRule.onNodeWithText("历史推算，仅供参考").assertExists()
        composeTestRule.onNodeWithText("计划时刻表").assertDoesNotExist()
    }

    @Test
    fun groupedSheet_cancelledDepartureWithNoteOpensDetailDialog() {
        show(groupedTimetable())

        composeTestRule.onNodeWithTag("timetable_departure_0_0").performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("班次说明").assertExists()
        composeTestRule.onNodeWithText("车辆检修").assertExists()
    }
}
