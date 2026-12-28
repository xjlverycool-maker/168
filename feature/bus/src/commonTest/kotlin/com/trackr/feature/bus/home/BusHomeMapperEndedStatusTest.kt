package com.trackr.feature.bus.home

import com.trackr.core.domain.arrival.ArrivalTone
import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.NearbyStopLineStatus
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 上游数据源会给两行状态：`statusText`「末班时间已过」+ `statusDetail`「末班 19:30」。
 * 首页附近卡片和收藏站预览都要把第二行落到小字，和官方「末班时间已过 / 末班 19:30」一致；
 * 同时「末班时间已过」不能被旧词表（只认「末班已过」）漏判成普通灰色状态。
 */
class BusHomeMapperEndedStatusTest {

    private fun status(
        statusText: String,
        statusDetail: String = "",
        lastTime: String = "19:30",
        preArrivalTime: String? = null
    ) = NearbyStopLineStatus(
        line = BusLineDirection(
            lineId = "b798a3a69f69bb8f9f09f7d5",
            name = "740",
            startStop = "太乙小学",
            endStop = "长安汽车站",
            firstTime = "06:00",
            lastTime = lastTime
        ),
        targetOrder = 6,
        targetStopId = "s-xincun",
        targetStopName = "新一村",
        statusText = statusText,
        statusDetail = statusDetail,
        preArrivalTime = preArrivalTime
    )

    @Test
    fun nearbyLastBusEnded_showsSecondLineAndWarningTone() {
        val arrival = BusHomeMapper.arrivalFor(
            status(statusText = "末班时间已过", statusDetail = "末班 19:30"),
            nextDepartureIsFromStart = false
        )

        assertEquals("末班时间已过", arrival.big)
        assertEquals("末班 19:30", arrival.small)
        assertEquals(ArrivalTone.Warn, arrival.tone)
    }

    @Test
    fun favoriteStopLastBusEnded_doesNotFallBackToNextDeparture() {
        // 收藏站预览会把 preArrivalTime 当始发下一班；但末班已过时不能再写「下一班 xx」
        val display = BusHomeMapper.arrivalDisplayFor(
            status(
                statusText = "末班时间已过",
                statusDetail = "末班 19:30",
                preArrivalTime = "20:00"
            ),
            nextDepartureIsFromStart = true
        )

        assertEquals("末班时间已过", display.value)
        assertEquals("末班 19:30", display.detail)
        assertEquals("末班时间已过 · 末班 19:30", display.short)
        assertEquals(ArrivalTone.Warn, display.tone)
    }
}
