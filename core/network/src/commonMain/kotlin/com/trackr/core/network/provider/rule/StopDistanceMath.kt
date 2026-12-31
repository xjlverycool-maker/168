package com.trackr.core.network.provider.rule

/**
 * 真实站距口径与车辆段内进度推算（纯函数，不读网络、不依赖具体数据源字段名）。
 *
 * 车来了 `lines[].line.stopDistances` 实测口径（13 份 HAR 全量解包、2685 帧验证）：
 * - 数组长度 = 站点数，`stopDistances[0] = 0.0` 为首站占位，`stopDistances[i]`（i ≥ 1）
 *   是第 i 站 → 第 i+1 站的距离（米）；
 * - `buses[].distanceToTgt` 是车辆到 `targetOrder` 站的距离：当 `order == targetOrder` 时
 *   即到下一站的剩余距离；当 `order < targetOrder` 时等于
 *   `Σ stopDistances[order .. targetOrder-1] + 当前段剩余`。
 *
 * 掌上公交 `dislist` 一类长度 = 站点数 - 1 的纯站间数组，由 [normalize] 前置 0.0 对齐。
 */
internal object StopDistanceMath {

    private const val OVERFLOW_TOLERANCE_METERS = 1.0

    /** 把数据源站距数组归一成与站表对齐的 `0.0 + n-1 段`；无法对齐或含非法值时返回空列表。 */
    fun normalize(raw: List<Double?>, stopCount: Int): List<Double> {
        if (stopCount < 2 || raw.isEmpty()) return emptyList()
        if (raw.any { it == null || !it.isFinite() || it < 0.0 }) return emptyList()
        val values = raw.mapNotNull { it }
        return when (values.size) {
            stopCount -> if (values.first() == 0.0) values else emptyList()
            stopCount - 1 -> listOf(0.0) + values
            else -> emptyList()
        }
    }

    /**
     * 由真实站距与 `distanceToTargetMeters` 推算车辆在当前段 `(order-1) → order` 的进度 [0, 1]。
     *
     * `progress = 1 - remainingToOrder / stopDistances[order - 1]`，
     * 其中 `remainingToOrder = distanceToTargetMeters - Σ stopDistances[order .. targetOrder-1]`。
     * 缺段距、站序越界、剩余距离超出段长时返回 `null`，由调用方回退原有 `segmentProgress`。
     */
    fun progress(
        stopDistances: List<Double>,
        order: Int,
        targetOrder: Int,
        distanceToTargetMeters: Int?
    ): Float? {
        val distance = distanceToTargetMeters ?: return null
        val lastStopIndex = stopDistances.size - 1
        if (order < 1 || order > lastStopIndex || targetOrder < order || targetOrder > stopDistances.size) return null
        val segmentLength = stopDistances[order - 1]
        if (!segmentLength.isFinite() || segmentLength <= 0.0) return null
        var staticSum = 0.0
        for (i in order until targetOrder) {
            val d = stopDistances[i]
            if (!d.isFinite() || d < 0.0) return null
            staticSum += d
        }
        val remaining = distance - staticSum
        if (remaining < 0.0 || remaining > segmentLength + OVERFLOW_TOLERANCE_METERS) return null
        return (1.0 - remaining / segmentLength).toFloat().coerceIn(0f, 1f)
    }
}
