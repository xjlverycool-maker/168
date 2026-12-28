package com.trackr.core.domain.route

import com.trackr.core.model.DepartureTimeOption
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class DepartureTimeFormatTest {

    @Test
    fun epochMillisForDate_roundTripsDateAndTimeInChinaZone() {
        val date = LocalDate(2026, 12, 28)
        val epoch = DepartureTimeFormat.epochMillisFor(date, hour = 18, minute = 45)

        assertEquals("2026-12-28", DepartureTimeFormat.formatDate(epoch))
        assertEquals("18:45", DepartureTimeFormat.formatTime(epoch))
        assertEquals(date, DepartureTimeFormat.localDate(epoch))
        assertEquals("12月28日", DepartureTimeFormat.dateLabel(date))
    }

    @Test
    fun datePickerUtcMillis_roundTripsLocalDate() {
        val date = LocalDate(2026, 12, 28)
        val utcMillis = DepartureTimeFormat.utcPickerMillisForDate(date)

        assertEquals(date, DepartureTimeFormat.dateFromUtcPickerMillis(utcMillis))
    }

    @Test
    fun quickDayOffset_mapsDayOffsetsAndDisplayLabel() {
        val now = DepartureTimeFormat.epochMillisFor(LocalDate(2026, 12, 23), hour = 9, minute = 0)
        val tomorrow = DepartureTimeFormat.epochMillisFor(LocalDate(2026, 12, 24), hour = 8, minute = 30)
        val picked = DepartureTimeFormat.epochMillisFor(LocalDate(2026, 12, 28), hour = 8, minute = 30)
        val outOfRange = DepartureTimeFormat.epochMillisFor(LocalDate(2026, 12, 30), hour = 8, minute = 30)

        assertEquals(1, DepartureTimeFormat.quickDayOffset(tomorrow, now))
        assertEquals(5, DepartureTimeFormat.quickDayOffset(picked, now))
        assertEquals(null, DepartureTimeFormat.quickDayOffset(outOfRange, now))
        assertEquals(
            "明天 08:30 出发",
            DepartureTimeFormat.displayLabel(DepartureTimeOption.Scheduled(tomorrow), now)
        )
        assertEquals(
            "12月28日 08:30 出发",
            DepartureTimeFormat.displayLabel(DepartureTimeOption.Scheduled(picked), now)
        )
        assertEquals(LocalDate(2026, 12, 29), DepartureTimeFormat.dateForDayOffset(now, 6))
    }
}
