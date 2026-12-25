package com.trackr.ui.screens.linedetail.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import com.trackr.core.model.GeoPoint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 轨迹画布几何与配色纯函数：投影居中、拥堵语义色、车头朝向 */
class LineTrackGeometryTest {

    private val polyline = listOf(
        GeoPoint(lat = 22.60, lng = 108.30),
        GeoPoint(lat = 22.60, lng = 108.31),
        GeoPoint(lat = 22.61, lng = 108.31)
    )

    @Test
    fun projection_centersPolylineAtCanvasOrigin() {
        val projection = TrackProjection.of(polyline, IntSize(400, 600))
        assertEquals(3, projection.points.size)
        val xs = projection.points.map { it.x }
        val ys = projection.points.map { it.y }
        assertEquals(0f, (xs.min() + xs.max()) / 2f, 1e-3f)
        assertEquals(0f, (ys.min() + ys.max()) / 2f, 1e-3f)
        // 长边（经度方向水平延伸）没有被拉出画布
        assertTrue(xs.max() - xs.min() <= 400f && ys.max() - ys.min() <= 600f)

        // 画布外坐标按同一变换投影；无效坐标返回 null
        assertNotNull(projection.project(22.605, 108.305))
        assertNull(projection.project(0.0, 0.0))
    }

    @Test
    fun projection_emptyOnInvalidInputs() {
        assertEquals(0, TrackProjection.of(emptyList(), IntSize(100, 100)).points.size)
        assertEquals(0, TrackProjection.of(polyline, IntSize(0, 0)).points.size)
    }

    @Test
    fun congestionColor_mapsSemanticLevelsAndFallsBackToThemePrimary() {
        val fallback = Color(0xFF123456)
        assertEquals(Color(0xFF2E9D5B), trackCongestionColor("green", fallback))
        assertEquals(Color(0xFFF59E0B), trackCongestionColor("orange", fallback))
        assertEquals(Color(0xFFE53935), trackCongestionColor("red", fallback))
        assertEquals(fallback, trackCongestionColor("", fallback))
        assertEquals(fallback, trackCongestionColor("unknown", fallback))
    }

    @Test
    fun bearingDegrees_northAndEastAndWest() {
        val from = GeoPoint(lat = 22.6, lng = 108.3)
        assertEquals(0f, trackBearingDegrees(from, GeoPoint(22.61, 108.3)), 1e-2f)
        assertEquals(90f, trackBearingDegrees(from, GeoPoint(22.6, 108.31)), 1e-1f)
        assertEquals(270f, trackBearingDegrees(from, GeoPoint(22.6, 108.29)), 1e-1f)
    }

    @Test
    fun segmentIndex_mapsStationGapsOntoPolylinePoints() {
        // 33 站 / 443 个轨迹点 / 32 段路况：站序锚点 0..442，每段覆盖相邻两站之间
        val anchors = listOf<Int?>(0, 7, 24, 30, 442)
        val segments = trackSegmentIndexForPoints(pointCount = 443, stopAnchors = anchors, segmentCount = 4)
        assertEquals(443, segments.size)
        assertEquals(0, segments[0])
        assertEquals(0, segments[7])   // 站 1 的落点仍是第 1 段
        assertEquals(1, segments[8])   // 进入站 1 → 站 2 之间
        assertEquals(1, segments[24])
        assertEquals(2, segments[25])
        assertEquals(3, segments[31])
        assertEquals(3, segments[442])

        // 站序锚点递减（轨迹方向与站序相反）时同样按站间区间映射
        val reversed = trackSegmentIndexForPoints(pointCount = 10, stopAnchors = listOf<Int?>(9, 5, 1), segmentCount = 2)
        assertEquals(0, reversed[8])
        assertEquals(0, reversed[9])
        assertEquals(1, reversed[4])
        assertEquals(1, reversed[1])
        assertEquals(1, reversed[0])

        // 没有站序索引或没有路况时退回默认段
        assertEquals(listOf(0, 0, 0), trackSegmentIndexForPoints(3, listOf(null, null), 2).toList())
        assertEquals(listOf(0, 0), trackSegmentIndexForPoints(2, listOf(0, 1), 0).toList())
    }
}
