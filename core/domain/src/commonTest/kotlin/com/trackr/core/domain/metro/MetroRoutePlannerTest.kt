package com.trackr.core.domain.metro

import com.trackr.core.model.MetroBounds
import com.trackr.core.model.MetroLine
import com.trackr.core.model.MetroNetwork
import com.trackr.core.model.MetroPoint
import com.trackr.core.model.MetroStation
import com.trackr.core.model.MetroStop
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MetroRoutePlannerTest {
    private fun stop(name: String, x: Float = 0f) =
        MetroStop(name = name, point = MetroPoint(x, 0f), lng = 0.0, lat = 0.0)

    private fun line(name: String, color: String, stops: List<String>, loop: Boolean = false) = MetroLine(
        name = name,
        fullName = name,
        colorHex = color,
        order = 0,
        loop = loop,
        stops = stops.mapIndexed { i, n -> stop(n, i.toFloat()) },
        tracks = emptyList()
    )

    private fun network(vararg lines: MetroLine): MetroNetwork {
        val stations = lines.flatMap { line -> line.stops.map { it.name to line } }
            .groupBy({ it.first }, { it.second })
            .map { (name, ls) ->
                MetroStation(
                    name = name,
                    point = MetroPoint(0f, 0f),
                    lng = 0.0,
                    lat = 0.0,
                    lines = ls.map { it.name }.distinct(),
                    colors = ls.map { it.colorHex }.distinct(),
                    isTransfer = ls.size > 1,
                )
            }
        return MetroNetwork("029", "西安市", lines.toList(), stations, MetroBounds(0f, 10f, 0f, 10f))
    }

    @Test
    fun directRoute_returnsOneLegWithStopCountAndColor() {
        val net = network(line("1号线", "01A2E2", listOf("A", "B", "C", "D")))
        val plan = MetroRoutePlanner.plan(net, "A", "D")!!
        assertEquals(1, plan.legs.size)
        val leg = plan.legs.single()
        assertEquals("1号线", leg.lineName)
        assertEquals("A", leg.fromStation)
        assertEquals("D", leg.toStation)
        assertEquals(3, leg.stopCount)
        assertEquals("01A2E2", leg.colorHex)
        assertEquals(0, plan.transferCount)
        assertEquals(3, plan.stopCount)
    }

    @Test
    fun intersectionStation_transfersOnceAndKeepsLegOrder() {
        val net = network(
            line("1号线", "red", listOf("A", "B", "C")),
            line("2号线", "blue", listOf("X", "B", "D")),
        )
        val plan = MetroRoutePlanner.plan(net, "A", "D")!!
        assertEquals(listOf("1号线", "2号线"), plan.legs.map { it.lineName })
        assertEquals("A" to "B", plan.legs[0].fromStation to plan.legs[0].toStation)
        assertEquals("B" to "D", plan.legs[1].fromStation to plan.legs[1].toStation)
        assertEquals(1, plan.transferCount)
        assertEquals(2, plan.stopCount)
        val reverse = MetroRoutePlanner.plan(net, "D", "A")!!
        assertEquals(listOf("2号线", "1号线"), reverse.legs.map { it.lineName })
    }

    @Test
    fun transferPenalty_prefersFewerTransfersOverSingleStopShortcut() {
        // 两段直达绕行比中间换乘两次少换乘：A-B-C-D 直达 3 站 vs A-E、E-F、F-D 三次换乘
        val net = network(
            line("直达线", "green", listOf("A", "B", "C", "D")),
            line("换乘线1", "red", listOf("A", "E")),
            line("换乘线2", "blue", listOf("E", "F")),
            line("换乘线3", "orange", listOf("F", "D")),
        )
        val plan = MetroRoutePlanner.plan(net, "A", "D")!!
        assertEquals(1, plan.legs.size)
        assertEquals("直达线", plan.legs.single().lineName)
    }

    @Test
    fun loopLine_canGoAcrossTheLastToFirstStation() {
        val net = network(
            line("环线", "orange", listOf("A", "B", "C", "D"), loop = true),
            line("支线", "green", listOf("Z", "A", "Y")),
        )
        val plan = MetroRoutePlanner.plan(net, "D", "A")!!
        assertTrue(plan.legs.any { it.lineName == "环线" })
        assertEquals(1, plan.stopCount)
    }

    @Test
    fun sameStation_returnsEmptyZeroPlan_andDisconnectedReturnsNull() {
        val net = network(
            line("1号线", "red", listOf("A", "B")),
            line("9号线", "blue", listOf("X", "Y")),
        )
        val same = MetroRoutePlanner.plan(net, "A", "A")!!
        assertEquals(emptyList(), same.legs)
        assertEquals(0, same.stopCount)
        assertNull(MetroRoutePlanner.plan(net, "A", "Y"))
    }
}
