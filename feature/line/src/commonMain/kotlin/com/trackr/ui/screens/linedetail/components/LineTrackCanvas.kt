package com.trackr.ui.screens.linedetail.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trackr.core.designsystem.icon.TrackrIcons
import com.trackr.core.domain.math.RouteProjectionMath
import com.trackr.core.model.BusStop
import com.trackr.core.model.GeoPoint
import com.trackr.core.model.LiveBus
import com.trackr.core.model.TrafficSegment
import com.trackr.feature.line.resources.Res as LineRes
import com.trackr.feature.line.resources.line_detail_track_center
import com.trackr.feature.line.resources.line_detail_track_canvas_desc
import com.trackr.feature.line.resources.line_detail_track_focus_bus
import com.trackr.feature.line.resources.line_track_end
import com.trackr.feature.line.resources.line_track_start
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource

/** 测试可通过组合本地值关闭脉冲动画，避免无限帧动画让 waitForIdle 超时 */
val LocalLineTrackAnimationEnabled = staticCompositionLocalOf { true }

private val CongestionGreen = Color(0xFF2E9D5B)
private val CongestionOrange = Color(0xFFF59E0B)
private val CongestionRed = Color(0xFFE53935)

/** 将拥堵等级文本映射为语义色；未知等级回落为 [fallback]（主题主色） */
internal fun trackCongestionColor(level: String, fallback: Color): Color = when (level.trim().lowercase()) {
    "green" -> CongestionGreen
    "orange" -> CongestionOrange
    "red" -> CongestionRed
    else -> fallback
}

/**
 * 站间路况按站序映射到轨迹点：每项路况对应相邻两站之间的路段。
 *
 * 站点带 `polylineIndex` 时取相邻两站在轨迹上的落点区间；缺索引的站跳过。
 * 返回的数组与轨迹点一一对应，元素为该点所属路况段下标（无可用站序/无路况时全为 0）。
 */
internal fun trackSegmentIndexForPoints(
    pointCount: Int,
    stopAnchors: List<Int?>,
    segmentCount: Int
): IntArray {
    val result = IntArray(pointCount)
    if (pointCount <= 0 || segmentCount <= 0) return result
    val anchors = stopAnchors.mapNotNull { idx -> idx?.takeIf { it in 0 until pointCount } }
    if (anchors.size < 2) return result
    val gapCount = min(segmentCount, anchors.size - 1)
    val first = anchors.first()
    val last = anchors.last()
    val ascending = first <= last
    for (p in 0 until pointCount) {
        // 起终点之外的延伸部分：按轨迹方向归入首段 / 末段
        val beforeFirst = if (ascending) p < first else p > first
        val afterLast = if (ascending) p > last else p < last
        if (beforeFirst) {
            result[p] = 0
            continue
        }
        if (afterLast) {
            result[p] = gapCount - 1
            continue
        }
        var found = -1
        for (i in 0 until gapCount) {
            val lo = min(anchors[i], anchors[i + 1])
            val hi = max(anchors[i], anchors[i + 1])
            if (p in lo..hi) {
                found = i
                break
            }
        }
        result[p] = if (found >= 0) found else 0
    }
    return result
}

/** 相邻两个轨迹点的车头朝向（度，0 = 正北，顺时针） */
internal fun trackBearingDegrees(from: GeoPoint, to: GeoPoint): Float {
    val dLat = to.lat - from.lat
    val dLng = (to.lng - from.lng) * cos((from.lat + to.lat) / 2.0 * PI / 180.0)
    if (dLat == 0.0 && dLng == 0.0) return 0f
    val degrees = atan2(dLng, dLat) * 180.0 / PI
    val normalized = degrees.toFloat() % 360f
    return if (normalized < 0f) normalized + 360f else normalized
}

/**
 * 把经纬度点投影到以画布中心为原点的平面坐标（等距圆柱近似，只用于绘图形变感知，不做导航）。
 */
internal class TrackProjection private constructor(
    val points: List<Offset>,
    private val midLat: Double,
    private val midLng: Double,
    private val lngScale: Float,
    private val scale: Float
) {
    /** 地图外的坐标点按同一线性变换投影；无效坐标返回 null */
    fun project(lat: Double, lng: Double): Offset? {
        if (lat == 0.0 && lng == 0.0) return null
        val x = ((lng - midLng) * lngScale).toFloat() * scale
        val y = -((lat - midLat)).toFloat() * scale
        return Offset(x, y)
    }

    companion object {
        val EMPTY = TrackProjection(emptyList(), 0.0, 0.0, 1f, 1f)

        fun of(polyline: List<GeoPoint>, size: IntSize): TrackProjection {
            if (polyline.isEmpty() || size.width <= 0 || size.height <= 0) return EMPTY
            var minLat = Double.MAX_VALUE
            var maxLat = -Double.MAX_VALUE
            var minLng = Double.MAX_VALUE
            var maxLng = -Double.MAX_VALUE
            for (p in polyline) {
                if (p.lat < minLat) minLat = p.lat
                if (p.lat > maxLat) maxLat = p.lat
                if (p.lng < minLng) minLng = p.lng
                if (p.lng > maxLng) maxLng = p.lng
            }
            val midLat = (minLat + maxLat) / 2.0
            val midLng = (minLng + maxLng) / 2.0
            val lngScale = cos(midLat * PI / 180.0).toFloat().let { if (it <= 0f) 1f else it }
            val latSpan = max(maxLat - minLat, 1e-6)
            val lngSpan = max((maxLng - minLng) * lngScale, 1e-6)
            val padding = min(size.width, size.height) * 0.1f
            val usableW = (size.width - padding * 2).coerceAtLeast(1f)
            val usableH = (size.height - padding * 2).coerceAtLeast(1f)
            val scale = min(usableW / lngSpan.toFloat(), usableH / latSpan.toFloat())
            val projection = TrackProjection(emptyList(), midLat, midLng, lngScale, scale)
            val pts = polyline.map { p ->
                Offset(
                    x = ((p.lng - midLng) * lngScale).toFloat() * scale,
                    y = -((p.lat - midLat)).toFloat() * scale
                )
            }
            return TrackProjection(pts, midLat, midLng, lngScale, scale)
        }
    }
}

/** 车辆在轨迹上的落点：折线节点、投影垂足或原始坐标，以及用于平滑动画追踪的折线下标 */
internal data class BusTrackAnchor(
    val point: GeoPoint,
    val polylineIndex: Int?,
    val snapped: Boolean
)

/**
 * 解析车辆在轨迹折线上的落点：
 * 1. `polylineIndex` 在 `polyline.indices` 内时直接使用该节点；
 * 2. `polylineIndex` 缺失或越界且车辆经纬度有效时，调用 [RouteProjectionMath.projectPointToPolyline]
 *    吸附到折线垂足（同时得到最近的折线节点下标）；
 * 3. 无折线时回退原始经纬度；坐标无效或无法吸附时返回 null。
 */
internal fun resolveBusTrackAnchor(bus: LiveBus, polyline: List<GeoPoint>): BusTrackAnchor? {
    val index = bus.polylineIndex
    if (index != null && index in polyline.indices) {
        return BusTrackAnchor(point = polyline[index], polylineIndex = index, snapped = false)
    }
    val hasValidGps = bus.wgsLat != 0.0 && bus.wgsLng != 0.0
    if (!hasValidGps) return null
    val rawPoint = GeoPoint(lat = bus.wgsLat, lng = bus.wgsLng)
    if (polyline.isEmpty()) return BusTrackAnchor(point = rawPoint, polylineIndex = null, snapped = false)
    val projection = RouteProjectionMath.projectPointToPolyline(rawPoint, polyline)
    if (projection.nearestIndex !in polyline.indices) return null
    return BusTrackAnchor(point = projection.projectedPoint, polylineIndex = projection.nearestIndex, snapped = true)
}

private const val LINE_TRACK_BUS_ANIMATION_DURATION_MS = 900L
private const val LINE_TRACK_BUS_ANIMATION_FPS = 30
private const val LINE_TRACK_FOCUS_ZOOM = 1.8f
private const val LINE_TRACK_MAX_ZOOM = 6f
private const val LINE_TRACK_CAMERA_ANIMATION_MS = 320

/** 气泡底部快捷按钮文案：正在追踪该车 / 开往候车站 / 已过候车站（下车提醒） */
internal fun busCalloutActionLabel(isTrackingThisBus: Boolean, isHeadingToTarget: Boolean): String = when {
    isTrackingThisBus -> "正在追踪此车"
    isHeadingToTarget -> "追踪此车 · 到站提醒"
    else -> "下车提醒"
}

/**
 * 计算将画布中归一化锚点（0f..1f）移到视口中心所需的平移偏移量（纯函数）。
 *
 * 画布映射公式为 `screen = center + pan + base * zoom`，其中 `base = rawPos - center`；
 * 令 `screen == center`，解得 `pan = -(rawPos - center) * targetScale`。
 */
internal fun computeCenterPanOffset(
    targetNorm: Offset,
    canvasSize: Size,
    targetScale: Float
): Offset {
    if (canvasSize.width <= 0f || canvasSize.height <= 0f) return Offset.Zero
    val viewportCenter = Offset(canvasSize.width / 2f, canvasSize.height / 2f)
    val rawPos = Offset(targetNorm.x * canvasSize.width, targetNorm.y * canvasSize.height)
    return Offset(
        x = -(rawPos.x - viewportCenter.x) * targetScale,
        y = -(rawPos.y - viewportCenter.y) * targetScale
    )
}

/** 相机平滑聚焦动画的任务句柄；手势或新的居中请求会取消正在运行的动画 */
private class LineTrackCameraMotion {
    var job: Job? = null

    fun cancel() {
        job?.cancel()
        job = null
    }
}

/**
 * 车辆标记屏幕命中测试（纯函数）。
 *
 * [markerCenters] 传入的是已应用当前缩放 / 平移变换后的车辆屏幕中心坐标，
 * 因此双指缩放与单指拖动后点击依然精准。
 *
 * @param tapOffset 用户点击的画布局部坐标
 * @param markerCenters 车辆 ID → 当前屏幕中心坐标
 * @param hitRadiusPx 命中判定半径（建议 24.dp 对应的像素值，满足无障碍触控热区）
 * @return 半径内距离最近的车辆 ID；未命中任何车辆返回 null
 */
internal fun hitTestBusMarker(
    tapOffset: Offset,
    markerCenters: Map<String, Offset>,
    hitRadiusPx: Float
): String? {
    if (markerCenters.isEmpty() || hitRadiusPx <= 0f) return null
    val maxDistSq = hitRadiusPx * hitRadiusPx
    var bestBusId: String? = null
    var minDistSq = Float.POSITIVE_INFINITY
    for ((busId, center) in markerCenters) {
        val dx = tapOffset.x - center.x
        val dy = tapOffset.y - center.y
        val distSq = dx * dx + dy * dy
        if (distSq <= maxDistSq && distSq < minDistSq) {
            minDistSq = distSq
            bestBusId = busId
        }
    }
    return bestBusId
}

/** 车辆是否仍在开往（或已停在）当前候车站；已驶过候车站返回 false。 */
internal fun isBusHeadingToTarget(bus: LiveBus, targetOrder: Int?): Boolean =
    targetOrder == null || bus.order <= targetOrder

/**
 * 计算全部在途车辆在当前缩放 / 平移变换后的屏幕中心坐标（纯函数）。
 * 点击命中测试与选中气泡定位共用同一套坐标口径。
 */
internal fun busMarkerScreenPositions(
    buses: List<LiveBus>,
    anchors: Map<String, BusTrackAnchor?>,
    smoothCoordinates: Map<String, GeoPoint>,
    projection: TrackProjection,
    canvasSize: IntSize,
    zoom: Float,
    pan: Offset
): Map<String, Offset> {
    if (canvasSize.width <= 0 || canvasSize.height <= 0) return emptyMap()
    val center = Offset(canvasSize.width / 2f, canvasSize.height / 2f)
    return buildMap {
        buses.forEach { bus ->
            val anchor = anchors[bus.busId] ?: return@forEach
            val coordinate = smoothCoordinates[bus.busId] ?: anchor.point
            val base = projection.project(coordinate.lat, coordinate.lng) ?: return@forEach
            put(bus.busId, center + pan + base * zoom)
        }
    }
}

/**
 * 距候车站还有几站：LiveBus 本身没有 stopsAway 字段，按
 * 候车站站序 - 车辆正在接近的站序 推导；站序未知或已过站返回 null。
 */
internal fun busStopsAway(bus: LiveBus, targetOrder: Int?): Int? {
    if (targetOrder == null || targetOrder <= 0 || bus.order <= 0) return null
    return (targetOrder - bus.order).takeIf { it >= 0 }
}

/**
 * 格式化气泡内的到站摘要文案（纯函数）。
 *
 * 对齐 [LiveBus] 实际字段：车牌用 [LiveBus.friendlyPlate]、ETA 用 `etaSeconds`（<=0 表示无预测）、
 * 距离用 `distanceToTargetMeters`、已过站用 `order > targetOrder` 判定。
 */
internal fun formatBusCalloutEta(
    bus: LiveBus,
    targetStopName: String,
    targetOrder: Int?,
    isHeadingToTarget: Boolean
): String {
    if (!isHeadingToTarget) {
        return if (targetStopName.isNotBlank()) "已过候车站（$targetStopName）" else "已过当前候车站"
    }
    val parts = mutableListOf<String>()
    val stops = busStopsAway(bus, targetOrder)
    if (stops != null) {
        parts += when {
            stops == 0 && bus.isArrived -> "已到候车站"
            stops <= 1 && !bus.isArrived -> "即将到站"
            else -> "距候车站 $stops 站"
        }
    } else if (bus.isArrived) {
        parts += "已到候车站"
    }
    if (bus.etaSeconds > 0) {
        val mins = (bus.etaSeconds / 60.0).roundToInt()
        parts += if (mins < 1) "小于1分钟" else "约 $mins 分钟"
    }
    val distanceM = bus.distanceToTargetMeters
    if (distanceM != null && distanceM > 0) {
        parts += RouteProjectionMath.formatDistanceText(distanceM)
    }
    return if (parts.isEmpty()) "正在开往候车站" else parts.joinToString(" · ")
}

/**
 * 计算气泡在画布内的左上角偏移（纯函数）：
 * - 水平方向以车辆为中心并钳制在左右边距内；
 * - 垂直方向优先放在车辆上方，顶部空间不足时翻转到车辆下方；底部同样做防溢出钳制。
 */
internal fun computeBusCalloutOffset(
    anchor: Offset,
    bubbleWidthPx: Int,
    bubbleHeightPx: Int,
    canvasWidthPx: Int,
    canvasHeightPx: Int,
    marginPx: Int,
    markerGapPx: Int
): IntOffset {
    val maxX = (canvasWidthPx - bubbleWidthPx - marginPx).coerceAtLeast(marginPx)
    val desiredX = (anchor.x - bubbleWidthPx / 2f).roundToInt()
    val x = desiredX.coerceIn(marginPx, maxX)

    val maxY = (canvasHeightPx - bubbleHeightPx - marginPx).coerceAtLeast(marginPx)
    val aboveY = (anchor.y - bubbleHeightPx - markerGapPx).roundToInt()
    val belowY = (anchor.y + markerGapPx).roundToInt()
    val y = if (aboveY >= marginPx) {
        aboveY.coerceAtMost(maxY)
    } else {
        belowY.coerceIn(marginPx, maxY)
    }
    return IntOffset(x, y)
}

/**
 * 画布内悬浮的车辆实时到站气泡卡片（Material 3 Expressive 卡片，双端共用）。
 * 关闭按钮统一使用 [TrackrIcons.Close] 矢量图标，不使用 emoji。
 */
@Composable
internal fun BusTrackCalloutBubble(
    bus: LiveBus,
    targetStopName: String,
    targetOrder: Int?,
    isHeadingToTarget: Boolean,
    isTrackingThisBus: Boolean,
    onTrackBusClick: (LiveBus) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .widthIn(min = 184.dp, max = 248.dp)
            .testTag("bus_track_callout_bubble"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        tonalElevation = 3.dp,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = bus.friendlyPlate.ifBlank { bus.busId },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(28.dp)
                        .testTag("btn_close_bus_callout")
                ) {
                    Icon(
                        imageVector = TrackrIcons.Close,
                        contentDescription = "关闭车辆到站信息",
                        modifier = Modifier.size(15.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            val nextStop = bus.nextStopName.orEmpty().trim()
            if (nextStop.isNotEmpty()) {
                Text(
                    text = "${if (bus.isArrived) "已到站：" else "开往："}$nextStop",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val etaSummary = formatBusCalloutEta(
                bus = bus,
                targetStopName = targetStopName,
                targetOrder = targetOrder,
                isHeadingToTarget = isHeadingToTarget
            )
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (isHeadingToTarget) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                }
            ) {
                Text(
                    text = etaSummary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isHeadingToTarget) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // 底部快捷操作：联动单车追踪 / 下车提醒状态机（正在追踪时进入激活态）
            FilledTonalButton(
                onClick = { onTrackBusClick(bus) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(32.dp)
                    .testTag("btn_callout_track_bus"),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                colors = if (isTrackingThisBus) {
                    ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                } else {
                    ButtonDefaults.filledTonalButtonColors()
                }
            ) {
                Icon(
                    imageVector = TrackrIcons.Bell,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = busCalloutActionLabel(
                        isTrackingThisBus = isTrackingThisBus,
                        isHeadingToTarget = isHeadingToTarget
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * 追踪每辆车在折线上的历史下标：动画开关打开且本轮出现前进切片时，沿折线按帧率平滑插值；
 * 首次出现、原地、反向或动画关闭时直接落位到目标点（测试关闭动画时不会请求下一帧）。
 */
@Composable
internal fun rememberSmoothBusCoordinates(
    polyline: List<GeoPoint>,
    buses: List<LiveBus>,
    animationEnabled: Boolean
): Map<String, GeoPoint> {
    val coordinates = remember(polyline) { mutableStateMapOf<String, GeoPoint>() }
    LaunchedEffect(buses) {
        val activeIds = buses.map { it.busId }.toHashSet()
        coordinates.keys.filter { it !in activeIds }.forEach { coordinates.remove(it) }
    }
    buses.forEach { bus ->
        key(bus.busId) {
            SmoothBusCoordinateEffect(
                bus = bus,
                polyline = polyline,
                animationEnabled = animationEnabled,
                coordinates = coordinates
            )
        }
    }
    return coordinates
}

@Composable
private fun SmoothBusCoordinateEffect(
    bus: LiveBus,
    polyline: List<GeoPoint>,
    animationEnabled: Boolean,
    coordinates: SnapshotStateMap<String, GeoPoint>
) {
    val anchor = remember(polyline, bus.polylineIndex, bus.wgsLat, bus.wgsLng) {
        resolveBusTrackAnchor(bus, polyline)
    }
    val previousIndex = remember(polyline) { mutableStateOf<Int?>(null) }
    val targetPoint = anchor?.point
    val targetIndex = anchor?.polylineIndex
    LaunchedEffect(polyline, animationEnabled, targetIndex, targetPoint?.lat, targetPoint?.lng) {
        if (targetPoint == null) {
            coordinates.remove(bus.busId)
            previousIndex.value = null
            return@LaunchedEffect
        }
        val path = if (animationEnabled && targetIndex != null) {
            RouteProjectionMath.extractMoveSubPath(polyline, previousIndex.value, targetIndex)
        } else {
            emptyList()
        }
        if (path.size >= 2) {
            RouteProjectionMath.interpolateAlongPathFlow(
                path = path,
                durationMillis = LINE_TRACK_BUS_ANIMATION_DURATION_MS,
                fps = LINE_TRACK_BUS_ANIMATION_FPS
            ).collect { point -> coordinates[bus.busId] = point }
        }
        coordinates[bus.busId] = targetPoint
        previousIndex.value = targetIndex
    }
}

/**
 * 线路轨迹画布（纯 Compose Canvas，Android / iOS 通用）：
 * - 轨迹按站间路况分段着色（畅通绿 / 缓行橙 / 拥堵红 / 默认主题主色）；
 * - 起点、终点、当前候车站（脉冲高亮圈）与全部在途车辆（按角度旋转的方向箭头 + 车牌/自编号）；
 * - 区分开往候车站的车辆与已过站车辆；
 * - 支持双指缩放、单指拖动；「居中当前候车站」复位。
 */
@Composable
fun LineTrackCanvas(
    polyline: List<GeoPoint>,
    stops: List<BusStop>,
    buses: List<LiveBus>,
    trafficSegments: List<TrafficSegment>,
    selectedStop: BusStop?,
    centerRequestToken: Int,
    onCenterCurrentStop: () -> Unit,
    trackedBusId: String? = null,
    onTrackBus: (LiveBus) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val surface = MaterialTheme.colorScheme.surface
    val textMeasurer = rememberTextMeasurer()
    val startLabel = stringResource(LineRes.string.line_track_start)
    val endLabel = stringResource(LineRes.string.line_track_end)
    val canvasDescription = stringResource(LineRes.string.line_detail_track_canvas_desc)
    val centerLabel = stringResource(LineRes.string.line_detail_track_center)
    val focusBusLabel = stringResource(LineRes.string.line_detail_track_focus_bus)
    val animationEnabled = LocalLineTrackAnimationEnabled.current

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    // 相机状态随折线（方向切换）重置；选择态同理
    var zoom by remember(polyline) { mutableStateOf(1f) }
    var pan by remember(polyline) { mutableStateOf(Offset.Zero) }
    // 只保存选中的 busId：实时轮询更新 buses 后，气泡内容自动跟随最新数据
    var selectedBusId by remember(polyline) { mutableStateOf<String?>(null) }
    var bubbleMeasuredSize by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val markerHitRadiusPx = with(density) { 24.dp.toPx() }
    val cameraScope = rememberCoroutineScope()
    val cameraMotion = remember(polyline) { LineTrackCameraMotion() }
    DisposableEffect(polyline) {
        onDispose { cameraMotion.cancel() }
    }

    // 聚焦车辆：动画开关打开时平滑过渡；关闭时直接落位（测试环境不产生帧动画）
    fun moveCameraTo(targetZoom: Float, targetPan: Offset) {
        cameraMotion.cancel()
        if (!animationEnabled) {
            zoom = targetZoom
            pan = targetPan
            return
        }
        val startZoom = zoom
        val startPan = pan
        cameraMotion.job = cameraScope.launch {
            Animatable(0f).animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = LINE_TRACK_CAMERA_ANIMATION_MS,
                    easing = FastOutSlowInEasing
                )
            ) {
                zoom = startZoom + (targetZoom - startZoom) * value
                pan = Offset(
                    x = startPan.x + (targetPan.x - startPan.x) * value,
                    y = startPan.y + (targetPan.y - startPan.y) * value
                )
            }
        }
    }

    val projection = remember(polyline, canvasSize) { TrackProjection.of(polyline, canvasSize) }
    val busAnchors = remember(polyline, buses) {
        buses.associate { bus -> bus.busId to resolveBusTrackAnchor(bus, polyline) }
    }
    val smoothBusCoordinates = rememberSmoothBusCoordinates(polyline, buses, animationEnabled)
    val stopBasePositions = remember(polyline, stops, projection) {
        stops.mapIndexed { index, stop ->
            val anchorIndex = stop.polylineIndex
            when {
                anchorIndex != null && anchorIndex in projection.points.indices -> projection.points[anchorIndex]
                else -> projection.project(stop.wgsLat, stop.wgsLng)
            }
        }
    }
    val pointSegments = remember(polyline.size, stops, trafficSegments.size) {
        trackSegmentIndexForPoints(
            pointCount = polyline.size,
            stopAnchors = stops.map { it.polylineIndex },
            segmentCount = trafficSegments.size
        )
    }
    val selectedIndex = remember(stops, selectedStop) {
        selectedStop?.let { picked -> stops.indexOfFirst { it.order == picked.order && it.stopId == picked.stopId }.takeIf { it >= 0 } ?: stops.indexOfFirst { it.order == picked.order } } ?: -1
    }

    val pulse: Float = if (animationEnabled) {
        val transition = rememberInfiniteTransition(label = "line_track_pulse")
        val value by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1100, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "line_track_pulse_value"
        )
        value
    } else {
        0.5f
    }

    // 实时刷新后选中的车辆已下线（驶过终点 / 停运）：自动收起气泡
    LaunchedEffect(buses, selectedBusId) {
        val current = selectedBusId
        if (current != null && buses.none { it.busId == current }) {
            selectedBusId = null
        }
    }

    // 当前选中车辆与该车在画布上的屏幕锚点（随缩放 / 平移 / 平滑动画实时更新）
    val selectedBus = selectedBusId?.let { id -> buses.firstOrNull { it.busId == id } }
    val selectedAnchorOffset = if (selectedBus == null) {
        null
    } else {
        val anchor = busAnchors[selectedBus.busId]
        val coordinate = smoothBusCoordinates[selectedBus.busId] ?: anchor?.point
        if (coordinate == null) {
            null
        } else {
            val base = projection.project(coordinate.lat, coordinate.lng)
            if (base == null) {
                null
            } else {
                val center = Offset(canvasSize.width / 2f, canvasSize.height / 2f)
                center + pan + base * zoom
            }
        }
    }

    // 点「居中当前候车站」：回到 1x 并把候车站移到画布中心
    LaunchedEffect(centerRequestToken, canvasSize) {
        if (centerRequestToken <= 0 || canvasSize == IntSize.Zero) return@LaunchedEffect
        cameraMotion.cancel()
        val anchor = stopBasePositions.getOrNull(selectedIndex)
        zoom = 1f
        pan = if (anchor != null) Offset(-anchor.x, -anchor.y) else Offset.Zero
    }

    // 点击回调总读取最新组合状态（缩放 / 平移 / 平滑动画坐标 / 实时车辆列表）
    val markerCentersProvider by rememberUpdatedState(newValue = {
        busMarkerScreenPositions(
            buses = buses,
            anchors = busAnchors,
            smoothCoordinates = smoothBusCoordinates,
            projection = projection,
            canvasSize = canvasSize,
            zoom = zoom,
            pan = pan
        )
    })

    Box(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag("line_track_canvas")
                .semantics { contentDescription = canvasDescription }
                .onSizeChanged { canvasSize = it }
                .pointerInput(polyline) {
                    detectTransformGestures { centroid, panChange, zoomChange, _ ->
                        cameraMotion.cancel()
                        val newZoom = (zoom * zoomChange).coerceIn(1f, LINE_TRACK_MAX_ZOOM)
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val base = (centroid - center - pan) / zoom
                        pan = centroid - center - base * newZoom + panChange
                        zoom = newZoom
                    }
                }
                .pointerInput(polyline, markerHitRadiusPx) {
                    detectTapGestures { tapOffset ->
                        val hitId = hitTestBusMarker(
                            tapOffset = tapOffset,
                            markerCenters = markerCentersProvider(),
                            hitRadiusPx = markerHitRadiusPx
                        )
                        // 再次点击同一辆车切换收起，点击空白处收起
                        selectedBusId = if (hitId == selectedBusId) null else hitId
                    }
                }
        ) {
            val center = Offset(size.width / 2f, size.height / 2f)
            fun Offset.toScreen(): Offset = center + pan + this * zoom
            val screenPoints = projection.points.map { it.toScreen() }
            if (screenPoints.size >= 2) {
                val strokeWidth = 5.dp.toPx()
                // 连续同色路段合并成一条圆角折线
                var segStart = 0
                while (segStart < screenPoints.size - 1) {
                    fun levelAt(pointIndex: Int): String =
                        trafficSegments.getOrNull(pointSegments.getOrNull(pointIndex) ?: 0)?.congestionLevel.orEmpty()
                    val level = levelAt(segStart)
                    var segEnd = segStart + 1
                    while (segEnd < screenPoints.size - 1 &&
                        trackCongestionColor(levelAt(segEnd), primary) ==
                        trackCongestionColor(level, primary)
                    ) {
                        segEnd += 1
                    }
                    val path = Path().apply {
                        moveTo(screenPoints[segStart].x, screenPoints[segStart].y)
                        for (i in segStart + 1..segEnd) lineTo(screenPoints[i].x, screenPoints[i].y)
                    }
                    drawPath(
                        path = path,
                        color = trackCongestionColor(level, primary),
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    segStart = segEnd
                }
            }

            // 全部站点：小圆点；起点 / 终点特殊标注
            val stopDotRadius = 3.5.dp.toPx()
            stops.forEachIndexed { index, stop ->
                val base = stopBasePositions.getOrNull(index) ?: return@forEachIndexed
                val pos = base.toScreen()
                val isStart = index == 0
                val isEnd = index == stops.lastIndex && stops.lastIndex != 0
                val isSelected = index == selectedIndex
                if (isSelected) {
                    // 脉冲高亮圈
                    val ringRadius = (11.dp.toPx()) + (5.dp.toPx()) * pulse
                    drawCircle(color = primary.copy(alpha = 0.18f + 0.22f * (1f - pulse)), radius = ringRadius, center = pos)
                    drawCircle(color = primary, radius = 7.dp.toPx(), center = pos)
                    drawCircle(color = surface, radius = 3.dp.toPx(), center = pos)
                    val labelLayout = textMeasurer.measure(
                        text = AnnotatedString(stop.name),
                        style = TextStyle(color = onSurface, fontSize = 11.sp, fontWeight = FontWeight.Bold),
                        maxLines = 1
                    )
                    drawText(
                        textLayoutResult = labelLayout,
                        topLeft = Offset(
                            x = pos.x - labelLayout.size.width / 2f,
                            y = (pos.y - 18.dp.toPx() - labelLayout.size.height).coerceAtLeast(2.dp.toPx())
                        )
                    )
                } else {
                    val dotColor = when {
                        isStart -> primary
                        isEnd -> onSurface
                        else -> surface
                    }
                    drawCircle(color = dotColor, radius = stopDotRadius, center = pos)
                    drawCircle(color = onSurfaceVariant.copy(alpha = 0.85f), radius = stopDotRadius, center = pos, style = Stroke(width = 1.5.dp.toPx()))
                    if ((isStart || isEnd) && stops.size > 1) {
                        val text = if (isStart) startLabel else endLabel
                        val layout = textMeasurer.measure(
                            text = AnnotatedString(text),
                            style = TextStyle(color = onSurface, fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                            maxLines = 1
                        )
                        drawText(
                            textLayoutResult = layout,
                            topLeft = Offset(
                                x = pos.x - layout.size.width / 2f,
                                y = if (isStart) pos.y + 6.dp.toPx() else (pos.y - 6.dp.toPx() - layout.size.height)
                            )
                        )
                    }
                }
            }

            // 在途车辆：方向箭头 + 车牌 / 自编号；区分开往候车站与已过站
            val selectedOrder = selectedStop?.order
            val vehicleRadius = 8.dp.toPx()
            buses.forEach { bus ->
                val anchor = busAnchors[bus.busId] ?: return@forEach
                val coordinate = smoothBusCoordinates[bus.busId] ?: anchor.point
                val base = projection.project(coordinate.lat, coordinate.lng) ?: return@forEach
                val pos = base.toScreen()
                if (pos.x < -80f || pos.y < -80f || pos.x > size.width + 80f || pos.y > size.height + 80f) {
                    return@forEach
                }
                val approaching = isBusHeadingToTarget(bus, selectedOrder)
                val color = if (approaching) primary else onSurfaceVariant
                val isSelected = bus.busId == selectedBusId
                val angle = bus.angle ?: run {
                    val idx = anchor.polylineIndex
                    when {
                        idx != null && idx + 1 < polyline.size -> trackBearingDegrees(polyline[idx], polyline[idx + 1])
                        idx != null && idx > 0 && idx < polyline.size -> trackBearingDegrees(polyline[idx - 1], polyline[idx])
                        else -> 0f
                    }
                }
                drawCircle(
                    color = surface,
                    radius = vehicleRadius + 2.5.dp.toPx(),
                    center = pos
                )
                drawCircle(
                    color = color.copy(alpha = if (approaching) 0.16f else 0.10f),
                    radius = vehicleRadius + 2.5.dp.toPx(),
                    center = pos
                )
                rotate(degrees = angle, pivot = pos) {
                    val arrow = Path().apply {
                        moveTo(pos.x, pos.y - vehicleRadius)
                        lineTo(pos.x - vehicleRadius * 0.68f, pos.y + vehicleRadius * 0.72f)
                        lineTo(pos.x, pos.y + vehicleRadius * 0.36f)
                        lineTo(pos.x + vehicleRadius * 0.68f, pos.y + vehicleRadius * 0.72f)
                        close()
                    }
                    drawPath(arrow, color)
                }
                if (isSelected) {
                    // 选中高亮描边
                    drawCircle(
                        color = color,
                        radius = vehicleRadius + 5.dp.toPx(),
                        center = pos,
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
                val plate = bus.friendlyPlate
                if (plate.isNotBlank()) {
                    val plateLayout = textMeasurer.measure(
                        text = AnnotatedString(plate),
                        style = TextStyle(
                            color = if (approaching) onSurface else onSurfaceVariant,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        maxLines = 1
                    )
                    drawText(
                        textLayoutResult = plateLayout,
                        topLeft = Offset(
                            x = pos.x - plateLayout.size.width / 2f,
                            y = pos.y + vehicleRadius + 3.dp.toPx()
                        )
                    )
                }
            }
        }

        // 气泡先于右下角浮动按钮绘制：气泡展开时不会被遮挡，双态按钮始终可见可点
        if (selectedBus != null && selectedAnchorOffset != null && canvasSize != IntSize.Zero) {
            val marginPx = with(density) { 12.dp.roundToPx() }
            val markerGapPx = with(density) { 18.dp.roundToPx() }
            val fallbackWidthPx = with(density) { 248.dp.roundToPx() }
            val fallbackHeightPx = with(density) { 144.dp.roundToPx() }
            val bubbleWidthPx = if (bubbleMeasuredSize.width > 0) bubbleMeasuredSize.width else fallbackWidthPx
            val bubbleHeightPx = if (bubbleMeasuredSize.height > 0) bubbleMeasuredSize.height else fallbackHeightPx
            val bubbleOffset = computeBusCalloutOffset(
                anchor = selectedAnchorOffset,
                bubbleWidthPx = bubbleWidthPx,
                bubbleHeightPx = bubbleHeightPx,
                canvasWidthPx = canvasSize.width,
                canvasHeightPx = canvasSize.height,
                marginPx = marginPx,
                markerGapPx = markerGapPx
            )
            BusTrackCalloutBubble(
                bus = selectedBus,
                targetStopName = selectedStop?.name.orEmpty(),
                targetOrder = selectedStop?.order,
                isHeadingToTarget = isBusHeadingToTarget(selectedBus, selectedStop?.order),
                isTrackingThisBus = trackedBusId == selectedBus.busId,
                onTrackBusClick = onTrackBus,
                onDismiss = { selectedBusId = null },
                modifier = Modifier
                    .offset { IntOffset(bubbleOffset.x, bubbleOffset.y) }
                    .onSizeChanged { bubbleMeasuredSize = it }
            )
        }

        // 双态聚焦按钮：选中车辆时「聚焦车辆」（缩放 + 居中到车辆），否则沿用「居中当前候车站」
        FilledTonalButton(
            onClick = {
                val bus = selectedBus
                val coordinate = bus?.let { smoothBusCoordinates[it.busId] ?: busAnchors[it.busId]?.point }
                val base = coordinate?.let { projection.project(it.lat, it.lng) }
                if (bus != null && base != null && canvasSize != IntSize.Zero) {
                    val targetZoom = max(zoom, LINE_TRACK_FOCUS_ZOOM).coerceAtMost(LINE_TRACK_MAX_ZOOM)
                    val canvasWidth = canvasSize.width.toFloat()
                    val canvasHeight = canvasSize.height.toFloat()
                    val center = Offset(canvasWidth / 2f, canvasHeight / 2f)
                    val targetNorm = Offset(
                        x = (base.x + center.x) / canvasWidth,
                        y = (base.y + center.y) / canvasHeight
                    )
                    val targetPan = computeCenterPanOffset(
                        targetNorm = targetNorm,
                        canvasSize = Size(canvasWidth, canvasHeight),
                        targetScale = targetZoom
                    )
                    moveCameraTo(targetZoom, targetPan)
                } else {
                    onCenterCurrentStop()
                }
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(12.dp)
                .testTag("line_track_center_button")
        ) {
            Text(text = if (selectedBus != null) focusBusLabel else centerLabel, fontSize = 12.sp)
        }
    }
}
