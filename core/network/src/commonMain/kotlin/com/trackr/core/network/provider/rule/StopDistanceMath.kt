package com.trackr.core.network.provider.rule

import com.trackr.core.model.BusStop
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 真实站距口径与车辆段内进度推算（纯函数，不读网络、不依赖具体数据源字段名）。
 *
 * 规则数据源 `lines[].line.stopDistances` 实测口径（13 份 HAR 全量解包、2685 帧验证）：
 * - 数组长度 = 站点数，`stopDistances[0] = 0.0` 为首站占位，`stopDistances[i]`（i ≥ 1）
 *   是第 i 站 → 第 i+1 站的距离（米）；
 * - `buses[].distanceToTgt` 是车辆到 `targetOrder` 站的距离：当 `order == targetOrder` 时
 *   即到下一站的剩余距离；当 `order < targetOrder` 时等于
 *   `Σ stopDistances[order .. targetOrder-1] + 当前段剩余`。
 *
 * 规则数据源 `dislist` 一类长度 = 站点数 - 1 的纯站间数组，由 [normalize] 前置 0.0 对齐。
 */
internal object StopDistanceMath {

    private const val OVERFLOW_TOLERANCE_METERS = 1.0
    private const val EARTH_RADIUS_METERS = 6371000.0
    private const val MAX_SEGMENT_METERS = 50_000.0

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
        if (distance < 0) return null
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
        // 车辆已停靠在正在接近的 order 站时，整米取整 / 浮点误差会让剩余为负，按已到站记 1.0
        if (remaining <= 0.0) return 1.0f
        if (remaining > segmentLength + OVERFLOW_TOLERANCE_METERS) return null
        return (1.0 - remaining / segmentLength).toFloat().coerceIn(0f, 1f)
    }

    /**
     * 规则未提供站距数组时，由站表 WGS84 坐标按 haversine 推算相邻站地理直线距离（米），
     * 输出与 [normalize] 同口径的 `0.0 + n-1 段`。仅用于横排走向条按里程比例分配列宽；
     * 直线距离短于道路里程，不用于车辆段内进度推算（进度仍只认数据源提供的真实站距）。
     * 任一站缺坐标或任一段距离非正 / 超过 50km 时返回空列表，由调用方退化为等宽。
     */
    fun fromCoordinates(stops: List<BusStop>): List<Double> {
        if (stops.size < 2) return emptyList()
        val ordered = stops.sortedBy { it.order }
        val result = ArrayList<Double>(ordered.size)
        result.add(0.0)
        for (i in 1 until ordered.size) {
            val from = ordered[i - 1]
            val to = ordered[i]
            if (!hasValidCoordinate(from) || !hasValidCoordinate(to)) return emptyList()
            val meters = haversineMeters(from.wgsLat, from.wgsLng, to.wgsLat, to.wgsLng)
            if (!meters.isFinite() || meters <= 0.0 || meters > MAX_SEGMENT_METERS) return emptyList()
            result.add(meters)
        }
        return result
    }

    private fun hasValidCoordinate(stop: BusStop): Boolean =
        !(stop.wgsLat == 0.0 && stop.wgsLng == 0.0) &&
            stop.wgsLat > -90.0 && stop.wgsLat < 90.0 &&
            stop.wgsLng > -180.0 && stop.wgsLng < 180.0

    private fun haversineMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = (lat2 - lat1) * PI / 180.0
        val dLng = (lng2 - lng1) * PI / 180.0
        val a = sin(dLat / 2.0) * sin(dLat / 2.0) +
            cos(lat1 * PI / 180.0) * cos(lat2 * PI / 180.0) *
            sin(dLng / 2.0) * sin(dLng / 2.0)
        return 2.0 * EARTH_RADIUS_METERS * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }
}

/**
 * 方向级站距档案：严格绑定到单一方向（`BusLineDirection.lineId`），
 * 且数组下标与站表 `order` 一一对齐（`0.0 + n-1 段`）。
 *
 * - **方向隔离**：每个方向只解析自己的站距数组；[progressFor] 要求调用方传入的方向 ID 与档案一致才采信，
 *   避免反方向或另一趟方向的站距串进当前车辆进度。
 * - **数组对齐**：站表 `order` 必须连续为 `1..N`（允许输入乱序，按 `order` 排序对齐），
 *   原始站距经 [StopDistanceMath.normalize] 严格归一；长度不符、含非法值或首项非 0 时整份拒绝，不补 0 凑数。
 * - **坐标兜底**：[fromCoordinates] 产出的档案 [isReal] 为 `false`，只允许用于横排走向条列宽，
 *   绝不参与车辆段内进度。
 */
internal data class DirectionDistanceProfile(
    val directionId: String,
    val stopDistances: List<Double>,
    val isReal: Boolean
) {
    /** 仅同方向且真实站距时参与车辆段内进度；方向不匹配或坐标推算时返回 null，交由调用方回退原进度口径。 */
    fun progressFor(
        directionId: String?,
        order: Int,
        targetOrder: Int,
        distanceToTargetMeters: Int?,
        isArrived: Boolean = false
    ): Float? {
        if (!isReal || directionId?.trim() != this.directionId) return null
        if (isArrived) return 1.0f
        return StopDistanceMath.progress(stopDistances, order, targetOrder, distanceToTargetMeters)
    }

    companion object {
        /** 按方向解析真实站距；站表 order 不对齐或数组长度/值不对齐时返回 null（不补齐、不跨方向复用） */
        fun resolveReal(
            directionId: String?,
            stops: List<BusStop>,
            rawDistances: List<Double?>?
        ): DirectionDistanceProfile? {
            val id = directionId?.trim().orEmpty()
            if (id.isEmpty() || !isOrderAligned(stops) || rawDistances.isNullOrEmpty()) return null
            val normalized = StopDistanceMath.normalize(rawDistances, stops.size)
            return if (normalized.isEmpty()) null else DirectionDistanceProfile(id, normalized, isReal = true)
        }

        /** 同方向坐标兜底档案：只供列宽，[isReal] 恒为 `false` */
        fun fromCoordinates(directionId: String?, stops: List<BusStop>): DirectionDistanceProfile? {
            val id = directionId?.trim().orEmpty()
            if (id.isEmpty() || !isOrderAligned(stops)) return null
            val estimated = StopDistanceMath.fromCoordinates(stops)
            return if (estimated.isEmpty()) null else DirectionDistanceProfile(id, estimated, isReal = false)
        }

        /** 站表 order 必须恰好是 `1..N`（允许输入顺序打乱，按 order 排序后与站距数组下标对齐） */
        private fun isOrderAligned(stops: List<BusStop>): Boolean {
            if (stops.size < 2) return false
            stops.sortedBy { it.order }.forEachIndexed { index, stop ->
                if (stop.order != index + 1) return false
            }
            return true
        }
    }
}
