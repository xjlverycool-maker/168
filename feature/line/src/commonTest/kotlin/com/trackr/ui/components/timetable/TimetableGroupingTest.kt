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
}
