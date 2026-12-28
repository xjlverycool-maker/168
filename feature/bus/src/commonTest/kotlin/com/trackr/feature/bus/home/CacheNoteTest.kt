package com.trackr.feature.bus.home

import kotlin.test.Test
import kotlin.test.assertEquals

class CacheNoteTest {

    private val base = 1_700_000_000_000L

    @Test
    fun cacheAgeOf_underOneMinute_isJustNow() {
        assertEquals(CacheAge.JustNow, cacheAgeOf(base, base))
        assertEquals(CacheAge.JustNow, cacheAgeOf(base, base + 59_999L))
    }

    @Test
    fun cacheAgeOf_minutesHoursAndDays() {
        assertEquals(CacheAge.Minutes(1), cacheAgeOf(base, base + 60_000L))
        assertEquals(CacheAge.Minutes(59), cacheAgeOf(base, base + 59 * 60_000L + 59_000L))
        assertEquals(CacheAge.Hours(1), cacheAgeOf(base, base + 60L * 60 * 1000))
        assertEquals(CacheAge.Hours(23), cacheAgeOf(base, base + 24L * 60 * 60 * 1000 - 1))
        assertEquals(CacheAge.Days(1), cacheAgeOf(base, base + 24L * 60 * 60 * 1000))
        assertEquals(CacheAge.Days(6), cacheAgeOf(base, base + 7L * 24 * 60 * 60 * 1000 - 1))
    }

    @Test
    fun cacheAgeOf_futureTimestampOrClockRollback_isJustNow() {
        assertEquals(CacheAge.JustNow, cacheAgeOf(base + 10_000L, base))
    }
}
