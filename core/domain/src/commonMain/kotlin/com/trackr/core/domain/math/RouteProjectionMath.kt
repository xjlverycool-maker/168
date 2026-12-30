package com.trackr.core.domain.math

import com.trackr.core.model.BusStop
import com.trackr.core.model.GeoPoint
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 车辆在走向条（Route Rail）上的站间正交投影插值与同名反向站匹配工具
 * 算法移植自 misakano7545/yulin-bus-activity
 */
object RouteProjectionMath {

    /**
     * 计算车辆在「上一站 prevStop (order-1) → 正在接近的站 targetStop (order)」段内的比例 [0.0f, 1.0f]。
     * - 1.0f 表示到达 targetStop
     * - 0.0f 表示刚离开 prevStop
     * - 若车辆 state == Arrived (isArrived = true)，恒返回 1.0f
     */
    fun computeSegmentProgress(
        busLat: Double,
        busLng: Double,
        isArrived: Boolean,
        prevStop: BusStop?,
        targetStop: BusStop?
    ): Float {
        if (isArrived || prevStop == null || targetStop == null) return 1.0f
        if (busLat == 0.0 || busLng == 0.0 ||
            prevStop.wgsLat == 0.0 || prevStop.wgsLng == 0.0 ||
            targetStop.wgsLat == 0.0 || targetStop.wgsLng == 0.0
        ) {
            return 1.0f
        }
        val k = cos(busLat * PI / 180.0)
        val ax = prevStop.wgsLng * k
        val ay = prevStop.wgsLat
        val bx = targetStop.wgsLng * k
        val by = targetStop.wgsLat
        val dx = bx - ax
        val dy = by - ay
        val dd = dx * dx + dy * dy
        if (dd <= 1e-12) return 1.0f

        val t = (((busLng * k - ax) * dx) + ((busLat - ay) * dy)) / dd
        return min(1.0, max(0.0, t)).toFloat()
    }

    private val BRACKET_ANNOTATION_REGEX = Regex("[（(][^）)]*[）)]")

    /**
     * 剥离站名中的中英文括号附注，获取核心站名（例如 "金城商厦（市中医院）" -> "金城商厦"）
     */
    fun coreStopName(rawName: String): String {
        return rawName.replace(BRACKET_ANNOTATION_REGEX, "").trim()
    }

    /**
     * 在反向线路站表中查找与当前选中站对应的同名候车站：
     * 1. 优先精确匹配全站名
     * 2. 次选匹配剥离括号后的核心站名
     *
     * 找不到就返回 null，由调用方决定退到哪个默认站（换向要据此告诉用户「站变了」）。
     */
    fun findOppositeStop(currentStop: BusStop, reverseStops: List<BusStop>): BusStop? {
        if (reverseStops.isEmpty()) return null
        reverseStops.firstOrNull { it.name == currentStop.name }?.let { return it }
        val core = coreStopName(currentStop.name)
        return reverseStops.firstOrNull { coreStopName(it.name) == core }
    }

    /**
     * 格式化剩余秒数为可读中文文案
     */
    fun formatEtaText(etaSeconds: Int, isArrivedAtTarget: Boolean = false): String {
        if (isArrivedAtTarget) return "已到站"
        if (etaSeconds <= 0) return "暂无预测"
        if (etaSeconds <= 60) return "即将到站"
        val mins = (etaSeconds / 60.0).roundToInt().coerceAtLeast(1)
        return "约 $mins 分钟"
    }

    /**
     * 计算两个经纬度坐标点之间的测地直线距离（米，基于 Haversine 公式）
     */
    fun calculateDistanceMeters(
        lat1: Double,
        lng1: Double,
        lat2: Double,
        lng2: Double
    ): Int? {
        if (lat1 <= 0.0 || lng1 <= 0.0 || lat2 <= 0.0 || lng2 <= 0.0) return null
        val earthRadius = 6371000.0 // 地球平均半径（米）
        val dLat = toRadians(lat2 - lat1)
        val dLng = toRadians(lng2 - lng1)
        val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
                kotlin.math.cos(toRadians(lat1)) * kotlin.math.cos(toRadians(lat2)) *
                kotlin.math.sin(dLng / 2) * kotlin.math.sin(dLng / 2)
        val c = 2 * kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt(1 - a))
        return (earthRadius * c).roundToInt()
    }

    /** 有用户坐标时本地重新算距离（WGS-84），没有才用上游给的米数。 */
    fun resolveDistanceMeters(
        serverDistance: Int?,
        userLat: Double?,
        userLng: Double?,
        stationLat: Double,
        stationLng: Double
    ): Int? {
        if (userLat != null && userLng != null) {
            val local = calculateDistanceMeters(userLat, userLng, stationLat, stationLng)
            if (local != null) return local
        }
        return serverDistance?.takeIf { it > 0 }
    }

    /**
     * 格式化距离文本（小于1公里显示米，大于等于1公里显示公里）
     */
    fun formatDistanceText(meters: Int?): String {
        if (meters == null || meters <= 0) return ""
        return if (meters < 1000) {
            "${meters}米"
        } else {
            formatKilometers(meters)
        }
    }

    /**
     * 角度转弧度。和 JDK `Math.toRadians` 乘同一个常数（`Math.DEGREES_TO_RADIANS`），结果逐位相同。
     */
    fun toRadians(degrees: Double): Double = degrees * DEGREES_TO_RADIANS

    /** JDK `Math.DEGREES_TO_RADIANS` 的值 */
    private const val DEGREES_TO_RADIANS = 0.017453292519943295

    /**
     * 米数 → 「1.3公里」：保留 1 位小数，四舍五入（第二位 ≥ 5 进位）。
     * 等同于原来的 `String.format(Locale.CHINA, "%.1f公里", meters / 1000.0)`：
     * 米数是整数，`meters / 1000.0` 的十进制写法最多 3 位小数，(meters + 50) / 100 就是 HALF_UP 取整后的十分位数。
     */
    internal fun formatKilometers(meters: Int): String {
        val tenths = (meters + 50) / 100
        return "${tenths / 10}.${tenths % 10}公里"
    }

    private val TRAILING_TAG_REGEX = Regex("""\s*\[[^\[\]]+]$""")

    /** 折线逆向投影结果：最近节点索引、垂足坐标与点到折线的最短距离（米）。 */
    data class PolylineProjection(
        val nearestIndex: Int,
        val projectedPoint: GeoPoint,
        val distanceMeters: Double
    )

    /**
     * 把经纬度点投影到折线上：局部等距圆柱近似成平面后逐段求垂足，支持 U 形弯道回折消歧
     * （取距离最短的那一段臂）与首尾端点钳制（投影比例限制在 [0, 1]）。
     *
     * - 空折线返回 `nearestIndex = -1`、原点与 0；
     * - 单点折线返回该点；
     * - 垂足比例 `t < 0.5` 归前节点，`t >= 0.5` 归后节点。
     */
    fun projectPointToPolyline(point: GeoPoint, polyline: List<GeoPoint>): PolylineProjection {
        if (polyline.isEmpty()) return PolylineProjection(nearestIndex = -1, projectedPoint = point, distanceMeters = 0.0)
        if (polyline.size == 1) return PolylineProjection(nearestIndex = 0, projectedPoint = polyline[0], distanceMeters = 0.0)

        val radLat = point.lat * PI / 180.0
        val metersPerDegLat = 111132.92 - 559.82 * cos(2 * radLat)
        val metersPerDegLng = 111412.84 * cos(radLat)
        val px = point.lng * metersPerDegLng
        val py = point.lat * metersPerDegLat

        var bestIndex = 0
        var bestPoint = polyline[0]
        var minDistSq = Double.POSITIVE_INFINITY
        for (i in 0 until polyline.size - 1) {
            val a = polyline[i]
            val b = polyline[i + 1]
            val ax = a.lng * metersPerDegLng
            val ay = a.lat * metersPerDegLat
            val bx = b.lng * metersPerDegLng
            val by = b.lat * metersPerDegLat
            val abx = bx - ax
            val aby = by - ay
            val abLenSq = abx * abx + aby * aby
            val t = if (abLenSq == 0.0) {
                0.0
            } else {
                (((px - ax) * abx + (py - ay) * aby) / abLenSq).coerceIn(0.0, 1.0)
            }
            val dx = px - (ax + t * abx)
            val dy = py - (ay + t * aby)
            val distSq = dx * dx + dy * dy
            if (distSq < minDistSq) {
                minDistSq = distSq
                bestPoint = GeoPoint(
                    lat = round((a.lat + t * (b.lat - a.lat)) * 1e7) / 1e7,
                    lng = round((a.lng + t * (b.lng - a.lng)) * 1e7) / 1e7
                )
                bestIndex = if (t < 0.5) i else i + 1
            }
        }
        return PolylineProjection(
            nearestIndex = bestIndex,
            projectedPoint = bestPoint,
            distanceMeters = round(sqrt(minDistSq) * 100.0) / 100.0
        )
    }

    /**
     * 抽取两次轮询间车辆沿折线前进的子路径（两端都包含）。
     * 起点索引缺失、任一索引越界、或未发生前进（`toIndex <= fromIndex`）时返回空列表。
     */
    fun extractMoveSubPath(polyline: List<GeoPoint>, fromIndex: Int?, toIndex: Int): List<GeoPoint> {
        if (polyline.isEmpty() || fromIndex == null) return emptyList()
        if (fromIndex !in polyline.indices || toIndex !in polyline.indices) return emptyList()
        if (toIndex <= fromIndex) return emptyList()
        return polyline.subList(fromIndex, toIndex + 1).toList()
    }

    /**
     * 沿折线按帧率均匀插值，首帧为起点、末帧为终点。
     * 每帧之间 `delay` 一帧时长，可直接在协程 / `LaunchedEffect` 中收集驱动平滑移动；
     * 空路径不发射，单点路径只发射一次。
     */
    fun interpolateAlongPathFlow(
        path: List<GeoPoint>,
        durationMillis: Long,
        fps: Int
    ): Flow<GeoPoint> = flow {
        if (path.isEmpty()) return@flow
        if (path.size == 1) {
            emit(path[0])
            return@flow
        }
        val safeDuration = durationMillis.coerceAtLeast(0L)
        val totalFrames = (((safeDuration / 1000.0) * fps.coerceAtLeast(1)).toInt()).coerceAtLeast(1)
        val frameDelayMillis = safeDuration / totalFrames
        val segmentCount = path.size - 1
        for (frame in 0..totalFrames) {
            val progress = frame.toDouble() / totalFrames
            val scaled = progress * segmentCount
            val segment = scaled.toInt().coerceAtMost(segmentCount - 1)
            val localT = scaled - segment
            val from = path[segment]
            val to = path[segment + 1]
            emit(
                GeoPoint(
                    lat = from.lat + (to.lat - from.lat) * localT,
                    lng = from.lng + (to.lng - from.lng) * localT
                )
            )
            if (frame < totalFrames) delay(frameDelayMillis.milliseconds)
        }
    }

    /**
     * 路线名称智能排序：纯数字线路按数值升序排在前面，带字母/汉字专线排在后面
     */
    fun compareLineNames(a: String, b: String): Int {
        val cleanA = a.replace(TRAILING_TAG_REGEX, "").trim()
        val cleanB = b.replace(TRAILING_TAG_REGEX, "").trim()
        val numA = cleanA.removeSuffix("路").toIntOrNull()
        val numB = cleanB.removeSuffix("路").toIntOrNull()
        return when {
            numA != null && numB != null -> {
                val cmp = numA.compareTo(numB)
                if (cmp != 0) cmp else {
                    // 若数字相同，基础名短的（无后缀）排在前面
                    val lenCmp = a.length.compareTo(b.length)
                    if (lenCmp != 0) lenCmp else a.compareTo(b)
                }
            }
            numA != null -> -1
            numB != null -> 1
            else -> {
                val cleanCmp = cleanA.compareTo(cleanB)
                if (cleanCmp != 0) cleanCmp else {
                    val lenCmp = a.length.compareTo(b.length)
                    if (lenCmp != 0) lenCmp else a.compareTo(b)
                }
            }
        }
    }
}
