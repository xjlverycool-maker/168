package com.trackr.ui.components.timetable

import com.trackr.core.model.LineTimetable
import com.trackr.core.model.TimetableSegment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TimetableGroupingTest {

    @Test
    fun groupBySegments_prefersSegmentDeparturesAndCollectsLeftovers() {
        val timetable = LineTimetable(
            lineId = "l1",
            lineName = "324",
            segments = listOf(
                TimetableSegment(
                    fromTime = "06:00",
                    toTime = "10:00",
                    intervalMinutes = 10,
                    departures = listOf("06:00", "06:10")
                )
            ),
            todayDepartures = listOf("06:00", "06:10", "12:30")
        )

        val groups = groupDeparturesBySegment(timetable)

        assertEquals(2, groups.size)
        assertEquals(listOf("06:00", "06:10"), groups[0].departures)
        assertNull(groups[1].segment)
        assertEquals(listOf("12:30"), groups[1].departures)
    }

    @Test
    fun groupBySegments_fallsBackToTimeRangeWhenSegmentDeparturesMissing() {
        val timetable = LineTimetable(
            lineId = "l1",
            lineName = "324",
            segments = listOf(
                TimetableSegment(fromTime = "06:00", toTime = "10:00", intervalMinutes = 10)
            ),
            todayDepartures = listOf("06:00", "09:59", "10:00", "10:01")
        )

        val groups = groupDeparturesBySegment(timetable)

        assertEquals(2, groups.size)
        // 结束时刻 10:00 归入本时段（首班 06:00、末班 19:30 这类边界不能丢）
        assertEquals(listOf("06:00", "09:59", "10:00"), groups[0].departures)
        assertEquals(listOf("10:01"), groups[1].departures)
    }

    @Test
    fun groupBySegments_noSegmentsReturnsEmpty() {
        val timetable = LineTimetable(
            lineId = "l1",
            lineName = "324",
            todayDepartures = listOf("08:00", "09:00")
        )

        assertTrue(groupDeparturesBySegment(timetable).isEmpty())
    }

    @Test
    fun groupDayDepartures_withoutSegments_keepsSingleUngroupedBlock() {
        val groups = groupDayDepartures(listOf("12:35", "13:04"), emptyList())
        assertEquals(1, groups.size)
        assertNull(groups[0].segment)
        assertEquals(listOf("12:35", "13:04"), groups[0].departures)
    }

    @Test
    fun groupDayDepartures_splitsByRushSegmentsAndCollectsLeftovers() {
        val segments = listOf(
            TimetableSegment(fromTime = "06:00", toTime = "16:00", departures = listOf("12:35"), rushType = 0),
            TimetableSegment(fromTime = "16:00", toTime = "20:00", departures = listOf("16:10", "17:10"), rushType = 2)
        )
        val groups = groupDayDepartures(listOf("12:35", "16:10", "17:10", "21:00"), segments)
        assertEquals(3, groups.size)
        assertEquals(2, groups[1].segment?.rushType)
        assertEquals(listOf("16:10", "17:10"), groups[1].departures)
        assertNull(groups[2].segment)
        assertEquals(listOf("21:00"), groups[2].departures)
    }

    @Test
    fun highlightedTodayDeparture_prefersCurrSegmentDepartureOverNextDeparture() {
        val withCurr = LineTimetable(
            lineId = "l1",
            lineName = "740",
            nextDeparture = "08:15",
            todayDepartures = listOf("08:15", "16:10"),
            segments = listOf(
                TimetableSegment(fromTime = "06:00", toTime = "10:00", departures = listOf("08:15")),
                TimetableSegment(fromTime = "16:00", toTime = "20:00", departures = listOf("16:10"))
            ),
            currentSegmentIndex = 1,
            currentDepartureIndex = 0
        )
        assertEquals("16:10", withCurr.highlightedTodayDeparture())

        val withoutCurr = withCurr.copy(currentSegmentIndex = -1, currentDepartureIndex = -1)
        assertEquals("08:15", withoutCurr.highlightedTodayDeparture())
    }
}
