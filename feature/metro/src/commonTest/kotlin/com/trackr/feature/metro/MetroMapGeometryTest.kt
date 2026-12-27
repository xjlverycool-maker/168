package com.trackr.feature.metro

import androidx.compose.ui.geometry.Offset
import com.trackr.core.model.MetroBounds
import com.trackr.core.model.MetroLine
import com.trackr.core.model.MetroNetwork
import com.trackr.core.model.MetroPoint
import com.trackr.core.model.MetroStation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MetroMapGeometryTest {
    @Test
    fun fitCentersBoundsInsideCanvasWithPadding() {
        val bounds = MetroBounds(0f, 100f, 0f, 50f)
        val fit = fitMetroBounds(bounds, width = 300f, height = 200f, padding = 20f)
        // 可用宽 260 -> 260/100=2.6；可用高 160 -> 160/50=3.2，取更小的 2.6，宽刚好填满，高居中
        assertEquals(2.6f, fit.scale, 0.0001f)
        val topLeft = fit.toScreen(MetroPoint(0f, 0f), 300f, 200f, 1f, Offset.Zero)
        val bottomRight = fit.toScreen(MetroPoint(100f, 50f), 300f, 200f, 1f, Offset.Zero)
        assertEquals(20f, topLeft.x, 0.001f)
        assertEquals(280f, bottomRight.x, 0.001f)
        assertTrue(topLeft.y > 20f && bottomRight.y < 180f)
    }

    @Test
    fun zoomAndPan_transformAroundCanvasCenter() {
        val bounds = MetroBounds(0f, 100f, 0f, 100f)
        val fit = fitMetroBounds(bounds, 300f, 300f, 20f)
        val center = fit.toScreen(MetroPoint(50f, 50f), 300f, 300f, zoom = 1f, pan = Offset.Zero)
        assertEquals(Offset(150f, 150f), center)
        val zoomed = fit.toScreen(MetroPoint(50f, 50f), 300f, 300f, zoom = 2f, pan = Offset(12f, -4f))
        assertEquals(Offset(162f, 146f), zoomed)
        val corner = fit.toScreen(MetroPoint(0f, 0f), 300f, 300f, zoom = 2f, pan = Offset.Zero)
        assertEquals(fit.toScreen(MetroPoint(0f, 0f), 300f, 300f, 1f, Offset.Zero) * 2f - Offset(150f, 150f), corner)
    }

    @Test
    fun placeStationLabel_followsEightDirectionsOfAmapLg() {
        val center = Offset(100f, 100f)
        val w = 40f
        val h = 10f
        val gap = 4f
        // 0 上：水平居中，文字在站点上方
        assertEquals(Offset(80f, 86f), placeMetroStationLabel(center, 0, w, h, gap))
        // 1 右上
        assertEquals(Offset(104f, 86f), placeMetroStationLabel(center, 1, w, h, gap))
        // 2 右
        assertEquals(Offset(104f, 95f), placeMetroStationLabel(center, 2, w, h, gap))
        // 3 右下
        assertEquals(Offset(104f, 104f), placeMetroStationLabel(center, 3, w, h, gap))
        // 4 下（兜底）
        assertEquals(Offset(80f, 104f), placeMetroStationLabel(center, 4, w, h, gap))
        assertEquals(Offset(80f, 104f), placeMetroStationLabel(center, 9, w, h, gap))
        // 5 左下
        assertEquals(Offset(56f, 104f), placeMetroStationLabel(center, 5, w, h, gap))
        // 6 左
        assertEquals(Offset(56f, 95f), placeMetroStationLabel(center, 6, w, h, gap))
        // 7 左上
        assertEquals(Offset(56f, 86f), placeMetroStationLabel(center, 7, w, h, gap))
        // 文字框都不压住站点中心
        for (direction in 0..7) {
            val topLeft = placeMetroStationLabel(center, direction, w, h, gap)
            val box = androidx.compose.ui.geometry.Rect(topLeft.x, topLeft.y, topLeft.x + w, topLeft.y + h)
            assertTrue(!box.contains(center), "direction $direction should not cover center")
        }
    }

    @Test
    fun emptyOrZeroCanvas_doesNotCrash() {
        val zero = fitMetroBounds(MetroBounds(0f, 0f, 0f, 0f), 300f, 300f, 20f)
        assertEquals(1f, zero.scale)
        val noSize = fitMetroBounds(MetroBounds(0f, 100f, 0f, 100f), 0f, 0f, 20f)
        assertEquals(1f, noSize.scale)
        assertEquals(Offset.Zero, noSize.offset)
    }

    @Test
    fun tightBounds_ignoresInvalidCoords_andStaysCentered() {
        val line = MetroLine(
            name = "1号线",
            fullName = "1号线",
            colorHex = "E60012",
            order = 1,
            stops = listOf(
                stop("甲", 10f, 20f),
                stop("乙", 100f, 50f),
            ),
            tracks = listOf(
                listOf(MetroPoint(Float.NaN, 0f), MetroPoint(10f, 20f), MetroPoint(100f, 50f)),
            ),
        )
        val network = MetroNetwork(
            cityCode = "4403",
            cityName = "深圳市",
            lines = listOf(line),
            stations = listOf(
                station("甲", 10f, 20f),
                station("乙", 100f, 50f),
            ),
            // 模拟旧 bounds 被异常点污染：纵向跨度被拉大
            bounds = MetroBounds(0f, 100f, 0f, 50f),
        )
        val tight = computeTightMetroBounds(network)
        assertEquals(MetroBounds(10f, 100f, 20f, 50f), tight)

        // FitCenter：画布内上下左右余量对称（严格居中）
        val fit = fitMetroBounds(tight, 400f, 600f, 40f)
        val topLeft = fit.toScreen(MetroPoint(10f, 20f), 400f, 600f, 1f, Offset.Zero)
        val bottomRight = fit.toScreen(MetroPoint(100f, 50f), 400f, 600f, 1f, Offset.Zero)
        assertTrue(topLeft.x < bottomRight.x)
        assertTrue(topLeft.y < bottomRight.y)
        assertEquals(40f, topLeft.x, 0.01f)
        assertEquals(360f, bottomRight.x, 0.01f)
        // FitCenter：上下留白严格相等（内容垂直居中）
        assertEquals(topLeft.y, 600f - bottomRight.y, 0.01f)
        assertTrue(topLeft.y > 40f)
    }

    @Test
    fun tightBounds_selectedLineOnly_ignoresOtherLines() {
        val lineA = MetroLine(
            name = "A线", fullName = "A线", colorHex = "FF0000", order = 1,
            stops = listOf(stop("A1", Float.NaN, 0f), stop("A2", 100f, 100f)),
            tracks = listOf(listOf(MetroPoint(Float.NaN, 0f), MetroPoint(100f, 100f))),
        )
        val lineB = MetroLine(
            name = "B线", fullName = "B线", colorHex = "0000FF", order = 2,
            stops = listOf(stop("B1", 500f, 500f), stop("B2", 600f, 600f)),
            tracks = listOf(listOf(MetroPoint(500f, 500f), MetroPoint(600f, 600f))),
        )
        val network = MetroNetwork(
            cityCode = "4403",
            cityName = "深圳市",
            lines = listOf(lineA, lineB),
            stations = listOf(station("A1", 0f, 0f), station("A2", 100f, 100f), station("B1", 500f, 500f), station("B2", 600f, 600f)),
            bounds = MetroBounds(500f, 600f, 500f, 600f),
        )
        assertEquals(MetroBounds(500f, 600f, 500f, 600f), computeTightMetroBounds(network, "B线"))
        // A 线有效点只剩 (100,100) → 退化包围盒，fit 仍不崩溃且映射到画布中心
        val aBounds = computeTightMetroBounds(network, "A线")
        assertEquals(MetroBounds(100f, 100f, 100f, 100f), aBounds)
        val fit = fitMetroBounds(aBounds, 300f, 300f, 20f)
        assertEquals(Offset(150f, 150f), fit.toScreen(MetroPoint(100f, 100f), 300f, 300f, 1f, Offset.Zero))
    }

    private fun stop(name: String, x: Float, y: Float) = com.trackr.core.model.MetroStop(
        name = name, point = MetroPoint(x, y), lng = 0.0, lat = 0.0
    )

    private fun station(name: String, x: Float, y: Float) = MetroStation(
        name = name, point = MetroPoint(x, y), lng = 0.0, lat = 0.0,
        lines = listOf("1号线"), colors = listOf("E60012"), isTransfer = false
    )
}
