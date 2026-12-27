package com.trackr.core.network.provider.rule

import kotlin.math.roundToInt

/**
 * 站间数组兜底估算（规则 `endpoints.line.busesRequest.fallbackEstimate`，语义见 [FallbackEstimateMapping]）。
 *
 * 纯函数：不读网络、不依赖具体数据源字段名。里程与耗时各自独立判断，算不出的那一项返回 `null`。
 */
internal object SegmentEtaEstimator {

    data class Estimate(val distanceMeters: Int?, val etaSeconds: Int?)

    /**
     * @param busOrder 车辆站序（1 起，与站表 `order` 一致）
     * @param targetOrder 目标站序（1 起）
     * @param isArrived 车辆是否已到站（已到站时当前这一段的剩余里程不计行驶时间与停站时间）
     * @param distanceToNextStop 车辆到下一站的距离（米）
     * @param distances 站间距离（米），下标 `i` 是第 `i+1` 站到第 `i+2` 站
     * @param speeds 站间速度（米/分钟），下标同 [distances]；为 `null` 时不估算耗时
     * @param dwellSecondsPerStop 每停靠一站额外计入的秒数
     */
    fun estimate(
        busOrder: Int,
        targetOrder: Int,
        isArrived: Boolean,
        distanceToNextStop: Double,
        distances: List<Double?>,
        speeds: List<Double?>?,
        dwellSecondsPerStop: Int
    ): Estimate? {
        if (busOrder < 1 || targetOrder < busOrder) return null
        val firstSegment = busOrder - 1
        val lastSegment = targetOrder - 2
        val nextMeters = if (distanceToNextStop.isFinite() && distanceToNextStop > 0.0) distanceToNextStop else 0.0
        val dwell = dwellSecondsPerStop.coerceAtLeast(0)

        var meters = nextMeters
        var distanceOk = true
        for (i in firstSegment..lastSegment) {
            val d = distances.getOrNull(i)
            if (d == null || !d.isFinite() || d < 0.0) {
                distanceOk = false
                break
            }
            meters += d
        }
        val distanceMeters = if (distanceOk) meters.roundToInt().coerceAtLeast(0) else null

        val etaSeconds: Int? = if (speeds == null) {
            null
        } else run eta@{
            var seconds = 0.0
            if (!isArrived) {
                // 当前所在路段的平均速度：下标与站序的对应关系同站间数组（车辆站序 o 走的是第 o-2 段）
                val currentSpeed = speeds.getOrNull(busOrder - 2)
                if (currentSpeed == null || !currentSpeed.isFinite() || currentSpeed <= 0.0) return@eta null
                seconds += nextMeters / currentSpeed * 60.0
            }
            for (i in firstSegment..lastSegment) {
                val d = distances.getOrNull(i)
                val speed = speeds.getOrNull(i)
                if (d == null || speed == null || !d.isFinite() || d < 0.0 || !speed.isFinite() || speed <= 0.0) {
                    return@eta null
                }
                seconds += d / speed * 60.0
                if (!(isArrived && i == firstSegment)) seconds += dwell
            }
            seconds.roundToInt().coerceAtLeast(0)
        }

        if (distanceMeters == null && etaSeconds == null) return null
        return Estimate(distanceMeters = distanceMeters, etaSeconds = etaSeconds)
    }
}
