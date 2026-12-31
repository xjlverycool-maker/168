package com.trackr.ui.components

import androidx.compose.ui.unit.dp
import com.trackr.core.model.BusStop
import com.trackr.core.model.LiveBus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 横排走向条纯几何：无站距退化为等宽，有真实站距按里程比例分配列宽 */
class RailGeometryTest {

    private val stops = listOf(
        BusStop(stopId = "1", name = "甲", order = 1),
        BusStop(stopId = "2", name = "乙", order = 2),
        BusStop(stopId = "3", name = "丙", order = 3),
        BusStop(stopId = "4", name = "丁", order = 4)
    )

    @Test
    fun `emptyStops_returnsPaddingOnlyContentWidth`() {
        val geometry = computeRailGeometry(emptyList(), emptyList())
        assertEquals(RailSidePadding * 2, geometry.contentWidth)
        assertTrue(geometry.columnWidths.isEmpty())
    }

    @Test
    fun `missingOrMisalignedDistances_fallsBackToEqualColumns`() {
        for (distances in listOf(
            emptyList<Double>(),
            listOf(0.0, 500.0, 500.0),
            listOf(0.0, 500.0, 500.0, 500.0, 500.0),
            listOf(1.0, 500.0, 500.0, 500.0),
            listOf(0.0, -1.0, 500.0, 500.0)
        )) {
            val geometry = computeRailGeometry(stops, distances)
            assertEquals(List(4) { HorizontalRailColumnWidth }, geometry.columnWidths)
            assertEquals(RailSidePadding * 2 + HorizontalRailColumnWidth * 4, geometry.contentWidth)
        }
    }

    @Test
    fun `realDistances_allocateWiderColumnsAroundLongSegments`() {
        // 第 2->3 段 2000m，其余 400~500m
        val distances = listOf(0.0, 400.0, 2000.0, 500.0)
        val geometry = computeRailGeometry(stops, distances)

        assertTrue("长站距两侧列应更宽", geometry.columnWidths[1].value > geometry.columnWidths[0].value)
        assertTrue("长站距两侧列应更宽", geometry.columnWidths[2].value > geometry.columnWidths[3].value)
        assertTrue("列宽有上限", geometry.columnWidths.all { it <= 104.dp })
        assertTrue("列宽有下限", geometry.columnWidths.all { it >= 48.dp })
        // 站心严格递增
        for (i in 1 until geometry.stationCenterX.size) {
            assertTrue(geometry.stationCenterX[i] > geometry.stationCenterX[i - 1])
        }
        val widthsSum = geometry.columnWidths.fold(0f) { acc, w -> acc + w.value }
        assertEquals(RailSidePadding * 2 + widthsSum.dp, geometry.contentWidth)
    }

    @Test
    fun `busPositionX_interpolatesAlongActualSegmentAndClampsEndpoints`() {
        val distances = listOf(0.0, 400.0, 2000.0, 500.0)
        val geometry = computeRailGeometry(stops, distances)
        val bus = LiveBus(
            busId = "b1",
            plateOrFleetNo = "沪A1234",
            order = 3,
            segmentProgress = 0.5f,
            wgsLat = 31.0,
            wgsLng = 121.0
        )
        val expected = (geometry.stationCenterX[1].value + geometry.stationCenterX[2].value) / 2f
        assertEquals(expected, geometry.busPositionX(stops, bus) ?: -1f, 0.001f)

        val arrived = bus.copy(isArrived = true)
        assertEquals(geometry.stationCenterX[2].value, geometry.busPositionX(stops, arrived) ?: -1f, 0.001f)
        assertNull(geometry.busPositionX(stops, bus.copy(order = 99)))
    }

    @Test
    fun `busRailPosition_keepsEqualWidthIndexSemantics`() {
        val bus = LiveBus(
            busId = "b2",
            plateOrFleetNo = "沪A5678",
            order = 3,
            segmentProgress = 0.25f,
            wgsLat = 31.0,
            wgsLng = 121.0
        )
        assertEquals(1.25f, busRailPosition(stops, bus) ?: -1f, 0.001f)
        assertNull(busRailPosition(stops, bus.copy(order = 99)))
    }
}
