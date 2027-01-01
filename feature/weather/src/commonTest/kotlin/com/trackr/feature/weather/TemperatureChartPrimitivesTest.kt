package com.trackr.feature.weather

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TemperatureChartPrimitivesTest {

    private fun assertFloatEquals(expected: Float, actual: Float, tolerance: Float = 0.001f) {
        assertTrue(
            kotlin.math.abs(expected - actual) <= tolerance,
            "expected $expected ± $tolerance, got $actual",
        )
    }

    @Test
    fun `共用温标对空序列与等值序列返回安全跨度`() {
        assertEquals(0.0 to 1.0, temperatureScale(emptyList()))
        assertEquals(20.0 to 1.0, temperatureScale(listOf(20.0, 20.0, 20.0)))
        assertEquals(0.0 to 1.0, temperatureScale(listOf(Double.NaN, Double.POSITIVE_INFINITY)))
        val (min, span) = temperatureScale(listOf(-3.0, 7.0, 2.0))
        assertEquals(-3.0, min)
        assertEquals(10.0, span)
    }

    @Test
    fun `温度归一化钳制到零一区间并处理非法跨度`() {
        assertFloatEquals(0f, normalizeTemperature(-3.0, -3.0, 10.0))
        assertFloatEquals(1f, normalizeTemperature(7.0, -3.0, 10.0))
        assertFloatEquals(0.5f, normalizeTemperature(2.0, -3.0, 10.0))
        assertFloatEquals(0f, normalizeTemperature(-99.0, 0.0, 10.0))
        assertFloatEquals(1f, normalizeTemperature(99.0, 0.0, 10.0))
        assertFloatEquals(0.5f, normalizeTemperature(5.0, 0.0, 0.0))
        assertFloatEquals(0.5f, normalizeTemperature(Double.NaN, 0.0, 10.0))
    }

    @Test
    fun `少于两个点时不生成曲线段`() {
        assertTrue(monotoneCubicSegments(emptyList()).isEmpty())
        assertTrue(monotoneCubicSegments(listOf(ChartPoint(0f, 10f))).isEmpty())
    }

    @Test
    fun `等值序列全部切线为零且曲线保持水平`() {
        val points = listOf(
            ChartPoint(0f, 40f),
            ChartPoint(10f, 40f),
            ChartPoint(20f, 40f),
        )
        val segments = monotoneCubicSegments(points)
        assertEquals(2, segments.size)
        segments.forEach {
            assertFloatEquals(0f, it.startTangent)
            assertFloatEquals(0f, it.endTangent)
            assertFloatEquals(40f, evaluateMonotoneCubic(it, 0.37f))
        }
    }

    @Test
    fun `线性升降序列的切线等于割线斜率且中点无偏差`() {
        val rising = listOf(ChartPoint(0f, 10f), ChartPoint(10f, 30f), ChartPoint(20f, 50f))
        val segments = monotoneCubicSegments(rising)
        assertEquals(2, segments.size)
        assertFloatEquals(2f, segments.first().startTangent)
        assertFloatEquals(2f, segments.first().endTangent)
        assertFloatEquals(20f, evaluateMonotoneCubic(segments.first(), 0.5f))

        val falling = listOf(ChartPoint(0f, 50f), ChartPoint(10f, 30f), ChartPoint(20f, 10f))
        val fallingSegments = monotoneCubicSegments(falling)
        assertFloatEquals(-2f, fallingSegments.first().startTangent)
        assertFloatEquals(40f, evaluateMonotoneCubic(fallingSegments.first(), 0.5f))
    }

    @Test
    fun `尖峰折线不过冲相邻端点范围`() {
        val points = listOf(
            ChartPoint(0f, 80f),
            ChartPoint(30f, 10f),
            ChartPoint(60f, 80f),
            ChartPoint(90f, 10f),
            ChartPoint(120f, 80f),
        )
        val segments = monotoneCubicSegments(points)
        assertEquals(4, segments.size)
        segments.forEachIndexed { index, segment ->
            val low = kotlin.math.min(segment.start.y, segment.end.y)
            val high = kotlin.math.max(segment.start.y, segment.end.y)
            for (step in 0..20) {
                val y = evaluateMonotoneCubic(segment, step / 20f)
                assertTrue(y >= low - 0.01f && y <= high + 0.01f, "段 $index 在 t=${step / 20f} 过冲: $y")
            }
        }
        // 局部极值处切线归零，形成平滑峰谷
        assertFloatEquals(0f, segments[0].endTangent)
        assertFloatEquals(0f, segments[1].startTangent)
    }

    @Test
    fun `子段截取与父段对应区间逐点重合`() {
        val points = listOf(
            ChartPoint(0f, 20f),
            ChartPoint(30f, 60f),
            ChartPoint(60f, 15f),
            ChartPoint(90f, 70f),
        )
        val parent = monotoneCubicSegments(points)[1]
        val a = 0.25f
        val b = 0.75f
        val sub = subMonotoneCubicSegment(parent, a, b)
        for (step in 0..20) {
            val s = step / 20f
            assertFloatEquals(
                evaluateMonotoneCubic(parent, a + (b - a) * s),
                evaluateMonotoneCubic(sub, s),
            )
        }
        val parentDx = parent.end.x - parent.start.x
        assertFloatEquals(evaluateMonotoneCubicDerivative(parent, a) / parentDx, sub.startTangent)
        assertFloatEquals(evaluateMonotoneCubicDerivative(parent, b) / parentDx, sub.endTangent)
    }

    @Test
    fun `横向命中判定返回最近点索引`() {
        val xs = listOf(0f, 40f, 80f, 120f)
        assertEquals(-1, nearestIndexByX(20f, emptyList()))
        assertEquals(0, nearestIndexByX(-100f, xs))
        assertEquals(3, nearestIndexByX(999f, xs))
        assertEquals(1, nearestIndexByX(35f, xs))
        assertEquals(2, nearestIndexByX(65f, xs))
    }
}
