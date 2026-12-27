package com.trackr.feature.metro

import androidx.compose.ui.geometry.Offset
import com.trackr.core.model.MetroBounds
import com.trackr.core.model.MetroPoint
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
    fun emptyOrZeroCanvas_doesNotCrash() {
        val zero = fitMetroBounds(MetroBounds(0f, 0f, 0f, 0f), 300f, 300f, 20f)
        assertEquals(1f, zero.scale)
        val noSize = fitMetroBounds(MetroBounds(0f, 100f, 0f, 100f), 0f, 0f, 20f)
        assertEquals(1f, noSize.scale)
        assertEquals(Offset.Zero, noSize.offset)
    }
}
