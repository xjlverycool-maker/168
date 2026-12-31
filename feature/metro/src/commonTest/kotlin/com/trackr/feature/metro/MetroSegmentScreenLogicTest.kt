package com.trackr.feature.metro

import com.trackr.core.navigation.ScreenKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MetroSegmentScreenLogicTest {

    private fun key(
        viaStopNames: List<String> = listOf("韦曲南", "航天城", "凤栖原", "钟楼"),
        boardStopName: String = "韦曲南",
        alightStopName: String = "钟楼",
        firstTime: String = "0600",
        lastTime: String = "2310",
        lineColor: String = "118,122,194",
        rideDurationSeconds: Int = 660,
        rideDistanceMeters: Int = 18600,
        startStation: String = "韦曲南",
        endStation: String = "纺织城"
    ) = ScreenKey.MetroSegment(
        cityId = "076",
        lineName = "2号线",
        boardStopName = boardStopName,
        alightStopName = alightStopName,
        viaStopNames = viaStopNames,
        lineColor = lineColor,
        startStation = startStation,
        endStation = endStation,
        firstTime = firstTime,
        lastTime = lastTime,
        rideDurationSeconds = rideDurationSeconds,
        rideDistanceMeters = rideDistanceMeters
    )

    @Test
    fun clock_formatsFourDigitsAndKeepsInvalid() {
        assertEquals("06:00", formatMetroSegmentClock("0600"))
        assertEquals("23:10", formatMetroSegmentClock("2310"))
        assertEquals("06:00", formatMetroSegmentClock("06:00"))
        assertEquals("", formatMetroSegmentClock(""))
    }

    @Test
    fun color_parsesRgbAndRejectsInvalid() {
        val color = parseMetroSegmentColor("118,122,194")
        assertEquals(118f, (color?.red ?: -1f) * 255f, 0.01f)
        assertEquals(122f, (color?.green ?: -1f) * 255f, 0.01f)
        assertEquals(194f, (color?.blue ?: -1f) * 255f, 0.01f)
        assertNull(parseMetroSegmentColor("300,0,0"))
        assertNull(parseMetroSegmentColor(""))
    }

    @Test
    fun badgeText_usesDarkInkOnBrightLineColor() {
        val darkGreen = parseMetroSegmentColor("12,195,163")!!
        val brightYellow = parseMetroSegmentColor("198,218,83")!!
        assertEquals(1f, metroSegmentBadgeTextColor(darkGreen).red, 0.01f)
        assertEquals(1f, metroSegmentBadgeTextColor(darkGreen).green, 0.01f)
        assertEquals(1f, metroSegmentBadgeTextColor(darkGreen).blue, 0.01f)
        assertEquals(0x1B / 255f, metroSegmentBadgeTextColor(brightYellow).red, 0.01f)
        assertEquals(0x1B / 255f, metroSegmentBadgeTextColor(brightYellow).green, 0.01f)
        assertEquals(0x1F / 255f, metroSegmentBadgeTextColor(brightYellow).blue, 0.01f)
    }

    @Test
    fun distance_formatsKmAndMeters() {
        assertEquals("13.3 km", formatMetroSegmentDistance(13310))
        assertEquals("860 米", formatMetroSegmentDistance(860))
        assertEquals("", formatMetroSegmentDistance(0))
    }

    @Test
    fun stops_cleanDedupeAndMarkBoardAlight() {
        val stops = metroSegmentStops(
            key(viaStopNames = listOf(" 韦曲南 ", "航天城", "航天城", "凤栖原", "钟楼"))
        )
        assertEquals(listOf("韦曲南", "航天城", "凤栖原", "钟楼"), stops.map { it.name })
        assertTrue(stops[0].isBoard)
        assertTrue(stops[3].isAlight)
        assertEquals(0, stops[0].index)
        assertEquals(3, stops[3].index)
    }

    @Test
    fun summary_carriesStopsDurationAndDistance() {
        assertEquals("共 3 站 · 约 11 分钟 · 18.6 km", metroSegmentSummary(key()))
        assertEquals("", metroSegmentSummary(key(viaStopNames = emptyList(), rideDurationSeconds = 0, rideDistanceMeters = 0)))
    }

    @Test
    fun fullLine_usesNetworkTerminalsAndReversesByRideDirection() {
        val info = MetroSegmentLineInfo(
            fullStart = "常宁宫",
            fullEnd = "草滩",
            stops = listOf("常宁宫", "何家营", "韦曲南", "航天城", "钟楼", "草滩")
        )
        val forward = key(startStation = "韦曲南", endStation = "钟楼")
        assertEquals("常宁宫" to "草滩", metroSegmentFullEndpoints(forward, info))
        val rows = metroFullLineStopRows(forward, info)
        assertEquals(6, rows.size)
        assertEquals(2, rows[2].index)
        assertTrue(rows[2].isBoard)
        assertTrue(rows[4].isAlight)
        assertEquals(false, rows[0].inRide)
        assertEquals(true, rows[2].inRide)
        assertEquals(true, rows[4].inRide)
        assertEquals(false, rows[5].inRide)

        val reverse = key(boardStopName = "钟楼", alightStopName = "韦曲南", startStation = "韦曲南", endStation = "钟楼")
        assertEquals("草滩" to "常宁宫", metroSegmentFullEndpoints(reverse, info))
        assertEquals("草滩", metroSegmentFullLineStops(info, "钟楼", "韦曲南").first())
    }

    @Test
    fun fullEndpoints_neverFallsBackToRideInterval() {
        val rideIntervalKey = key(startStation = "韦曲南", endStation = "钟楼")
        assertEquals("" to "", metroSegmentFullEndpoints(rideIntervalKey, null))
        val plaintextKey = key(startStation = "常宁宫", endStation = "草滩")
        assertEquals("常宁宫" to "草滩", metroSegmentFullEndpoints(plaintextKey, null))
    }
}
