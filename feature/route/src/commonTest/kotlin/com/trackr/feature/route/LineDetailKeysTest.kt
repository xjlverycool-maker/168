package com.trackr.feature.route

import com.trackr.core.model.CandidateLine
import com.trackr.core.model.TransitViaStop
import com.trackr.core.navigation.ScreenKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class LineDetailKeysTest {

    @Test
    fun busSegment_routesToRealtimeLineDetail() {
        val key = CandidateLine(
            cityId = "034",
            lineId = "amap_123",
            lineName = "49路",
            fromStopOrder = 1,
            toStopOrder = 6,
            startStopName = "人民广场",
            endStopName = "上海体育馆"
        ).toRouteLineKey()

        val detail = assertIs<ScreenKey.LineDetail>(key)
        assertEquals("amap_123", detail.lineId)
        assertEquals(1, detail.targetOrder)
        assertEquals("人民广场", detail.boardStopName)
        assertEquals("上海体育馆", detail.alightStopName)
        assertEquals("49路", detail.lineName)
    }

    @Test
    fun metroSegment_routesToDedicatedMetroPageWithPlaintextStops() {
        val key = CandidateLine(
            cityId = "076",
            lineId = "610100020622",
            lineName = "2号线",
            isMetro = true,
            startStopName = "韦曲南",
            endStopName = "钟楼",
            lineColor = "118,122,194",
            startStation = "韦曲南",
            endStation = "纺织城",
            firstTime = "0600",
            lastTime = "2310",
            rideDurationSeconds = 660,
            rideDistanceMeters = 18600,
            viaStops = listOf(
                TransitViaStop("韦曲南"),
                TransitViaStop("航天城"),
                TransitViaStop("凤栖原"),
                TransitViaStop("钟楼")
            )
        ).toRouteLineKey()

        val metro = assertIs<ScreenKey.MetroSegment>(key)
        assertEquals("2号线", metro.lineName)
        assertEquals("韦曲南", metro.boardStopName)
        assertEquals("钟楼", metro.alightStopName)
        assertEquals("118,122,194", metro.lineColor)
        assertEquals("韦曲南", metro.startStation)
        assertEquals("纺织城", metro.endStation)
        assertEquals("0600", metro.firstTime)
        assertEquals("2310", metro.lastTime)
        assertEquals(660, metro.rideDurationSeconds)
        assertEquals(18600, metro.rideDistanceMeters)
        assertEquals(listOf("韦曲南", "航天城", "凤栖原", "钟楼"), metro.viaStopNames)
    }
}
