package com.trackr.feature.weather

import kotlin.math.abs
import kotlin.math.max

/** 图表中的二维坐标（像素）；x 轴必须单调递增。 */
data class ChartPoint(val x: Float, val y: Float)

/** 单调三次 Hermite 曲线段：端点与端点切线（单位：y 像素 / x 像素）。 */
data class MonotoneCubicSegment(
    val start: ChartPoint,
    val end: ChartPoint,
    val startTangent: Float,
    val endTangent: Float,
)

private const val MIN_TEMPERATURE_SPAN = 1.0
private const val MAX_TANGENT_RATIO = 3f
private const val MIN_SEGMENT_DX = 0.0001f

/** 由温度序列求共用温标，返回 (minTemp, span)；空序列或非有限值退回 (0.0, 1.0)。 */
fun temperatureScale(values: List<Double>): Pair<Double, Double> {
    if (values.isEmpty()) return 0.0 to MIN_TEMPERATURE_SPAN
    var min = Double.POSITIVE_INFINITY
    var max = Double.NEGATIVE_INFINITY
    for (value in values) {
        if (!value.isFinite()) continue
        if (value < min) min = value
        if (value > max) max = value
    }
    if (!min.isFinite() || !max.isFinite()) return 0.0 to MIN_TEMPERATURE_SPAN
    val span = (max - min).takeIf { it > 0.0 } ?: MIN_TEMPERATURE_SPAN
    return min to span
}

/** 把温度归一化到 0f..1f（0 = 最冷，1 = 最热），供各栏共用温标换算。 */
fun normalizeTemperature(value: Double, minTemp: Double, span: Double): Float {
    if (!value.isFinite() || span <= 0.0) return 0.5f
    return ((value - minTemp) / span).toFloat().coerceIn(0f, 1f)
}

/**
 * Fritsch–Carlson 单调三次 Hermite 插值：斜率变号处切线归零，同号处取调和平均，
 * 保证单调区间内不出现过冲，避免温度曲线画出实际不存在的假极值。
 */
fun monotoneCubicSegments(points: List<ChartPoint>): List<MonotoneCubicSegment> {
    val count = points.size
    if (count < 2) return emptyList()
    val dx = FloatArray(count - 1) { i -> max(points[i + 1].x - points[i].x, MIN_SEGMENT_DX) }
    val delta = FloatArray(count - 1) { i -> (points[i + 1].y - points[i].y) / dx[i] }
    val tangent = FloatArray(count)
    tangent[0] = delta[0]
    tangent[count - 1] = delta[count - 2]
    for (i in 1 until count - 1) {
        val left = delta[i - 1]
        val right = delta[i]
        tangent[i] = if (left * right <= 0f) {
            0f
        } else {
            2f * left * right / (left + right)
        }
    }
    clampEndpointTangent(delta[0], tangent, 0)
    clampEndpointTangent(delta[count - 2], tangent, count - 1)
    return (0 until count - 1).map { i ->
        MonotoneCubicSegment(points[i], points[i + 1], tangent[i], tangent[i + 1])
    }
}

private fun clampEndpointTangent(secant: Float, tangent: FloatArray, index: Int) {
    if (secant == 0f || tangent[index] * secant <= 0f) {
        tangent[index] = 0f
    } else if (abs(tangent[index]) > MAX_TANGENT_RATIO * abs(secant)) {
        tangent[index] = MAX_TANGENT_RATIO * secant
    }
}

/** 计算 Hermite 段在 t ∈ [0,1] 处的 y 值。 */
fun evaluateMonotoneCubic(segment: MonotoneCubicSegment, t: Float): Float {
    val u = t.coerceIn(0f, 1f)
    val u2 = u * u
    val u3 = u2 * u
    val h00 = 2f * u3 - 3f * u2 + 1f
    val h10 = u3 - 2f * u2 + u
    val h01 = -2f * u3 + 3f * u2
    val h11 = u3 - u2
    val dx = max(segment.end.x - segment.start.x, MIN_SEGMENT_DX)
    return h00 * segment.start.y +
        h10 * dx * segment.startTangent +
        h01 * segment.end.y +
        h11 * dx * segment.endTangent
}

/** 计算 Hermite 段在 t ∈ [0,1] 处对 t 的导数 dy/dt。 */
fun evaluateMonotoneCubicDerivative(segment: MonotoneCubicSegment, t: Float): Float {
    val u = t.coerceIn(0f, 1f)
    val u2 = u * u
    val dx = max(segment.end.x - segment.start.x, MIN_SEGMENT_DX)
    return (6f * u2 - 6f * u) * segment.start.y +
        (3f * u2 - 4f * u + 1f) * dx * segment.startTangent +
        (-6f * u2 + 6f * u) * segment.end.y +
        (3f * u2 - 2f * u) * dx * segment.endTangent
}

/**
 * 按仿射重参数化截取 Hermite 段的 [tStart, tEnd] 子区间；
 * 子段端点切线取父段在该参数处的 dy/dx，因此与父段对应区间逐点重合。
 */
fun subMonotoneCubicSegment(
    segment: MonotoneCubicSegment,
    tStart: Float,
    tEnd: Float,
): MonotoneCubicSegment {
    val a = tStart.coerceIn(0f, 1f)
    val b = tEnd.coerceIn(0f, 1f)
    require(a < b) { "tStart must be less than tEnd" }
    val dx = max(segment.end.x - segment.start.x, MIN_SEGMENT_DX)
    return MonotoneCubicSegment(
        start = ChartPoint(segment.start.x + dx * a, evaluateMonotoneCubic(segment, a)),
        end = ChartPoint(segment.start.x + dx * b, evaluateMonotoneCubic(segment, b)),
        startTangent = evaluateMonotoneCubicDerivative(segment, a) / dx,
        endTangent = evaluateMonotoneCubicDerivative(segment, b) / dx,
    )
}

/** 在递增的 x 序列中返回距离 [x] 最近的索引；空序列返回 -1。 */
fun nearestIndexByX(x: Float, xs: List<Float>): Int {
    if (xs.isEmpty()) return -1
    var best = 0
    var bestDistance = abs(x - xs[0])
    for (i in 1 until xs.size) {
        val distance = abs(x - xs[i])
        if (distance < bestDistance) {
            bestDistance = distance
            best = i
        }
    }
    return best
}
