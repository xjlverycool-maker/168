package com.trackr.ui.screens.stopdetail

import com.trackr.core.domain.arrival.ArrivalTone
import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.LiveBus
import com.trackr.core.model.NearbyStop
import com.trackr.core.model.NearbyStopLineStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 站点页的线路行：上游给的两行状态（「末班时间已过」+「末班 19:30」）都要保留，
 * 且「末班时间已过」要按不在运营处理（沉底排序、橙色提醒），不能被旧词表漏掉。
 */
class StopDetailMapperTest {

    private fun status(
        lineId: String,
        name: String,
        statusText: String = "",
        statusDetail: String = "",
        buses: List<LiveBus> = emptyList()
    ) = NearbyStopLineStatus(
        line = BusLineDirection(
            lineId = lineId,
            name = name,
            startStop = "太乙小学",
            endStop = "长安汽车站",
            firstTime = "06:00",
            lastTime = "19:30"
        ),
        targetOrder = 6,
        targetStopId = "s-xincun",
        targetStopName = "新一村",
        statusText = statusText,
        statusDetail = statusDetail,
        approachingBuses = buses
    )

    @Test
    fun lastBusEnded_keepsSecondLineAndUsesWarningTone() {
        val arrival = arrivalOf(status("l740", "740", statusText = "末班时间已过", statusDetail = "末班 19:30"))

        assertEquals("末班时间已过", arrival.value)
        assertEquals("末班 19:30", arrival.detail)
        assertEquals("末班时间已过 · 末班 19:30", arrival.short)
        assertEquals(ArrivalTone.Warn, arrival.tone)
    }

    @Test
    fun lastBusEnded_isOutOfService_andSortedAfterRunningLine() {
        val running = status(
            lineId = "l335", name = "335",
            buses = listOf(LiveBus(busId = "b1", plateOrFleetNo = "", order = 4, etaSeconds = 300))
        )
        val ended = status(lineId = "l740", name = "740", statusText = "末班时间已过", statusDetail = "末班 19:30")

        assertTrue(isInService(running))
        assertFalse(isInService(ended), "「末班时间已过」不在旧词表里，但也是末班已过")

        val stop = NearbyStop(stopId = "s-xincun", name = "新一村", lines = listOf(ended, running))
        val rows = rowsOf(cityId = "076", stop = stop, favoriteIds = emptySet())

        assertEquals(listOf("335", "740"), rows.map { it.lineName }, "末班已过的线要沉底")
        assertEquals("末班 19:30", rows.last().arrival.detail)
    }
}
