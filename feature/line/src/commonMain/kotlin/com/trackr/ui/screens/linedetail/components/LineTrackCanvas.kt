package com.trackr.ui.screens.linedetail.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trackr.core.model.BusStop
import com.trackr.core.model.GeoPoint
import com.trackr.core.model.LiveBus
import com.trackr.core.model.TrafficSegment
import com.trackr.feature.line.resources.Res as LineRes
import com.trackr.feature.line.resources.line_detail_track_center
import com.trackr.feature.line.resources.line_detail_track_canvas_desc
import com.trackr.feature.line.resources.line_track_end
import com.trackr.feature.line.resources.line_track_start
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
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
    val animationEnabled = LocalLineTrackAnimationEnabled.current

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember { mutableStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }

    val projection = remember(polyline, canvasSize) { TrackProjection.of(polyline, canvasSize) }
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

    // 点「居中当前候车站」：回到 1x 并把候车站移到画布中心
    LaunchedEffect(centerRequestToken, canvasSize) {
        if (centerRequestToken <= 0 || canvasSize == IntSize.Zero) return@LaunchedEffect
        val anchor = stopBasePositions.getOrNull(selectedIndex)
        zoom = 1f
        pan = if (anchor != null) Offset(-anchor.x, -anchor.y) else Offset.Zero
    }

    Box(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag("line_track_canvas")
                .semantics { contentDescription = canvasDescription }
                .onSizeChanged { canvasSize = it }
                .pointerInput(Unit) {
                    detectTransformGestures { centroid, panChange, zoomChange, _ ->
                        val newZoom = (zoom * zoomChange).coerceIn(1f, 6f)
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val base = (centroid - center - pan) / zoom
                        pan = centroid - center - base * newZoom + panChange
                        zoom = newZoom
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
                val busIndex = bus.polylineIndex
                val base = when {
                    busIndex != null && busIndex in projection.points.indices -> projection.points[busIndex]
                    else -> projection.project(bus.wgsLat, bus.wgsLng)
                } ?: return@forEach
                val pos = base.toScreen()
                if (pos.x < -80f || pos.y < -80f || pos.x > size.width + 80f || pos.y > size.height + 80f) {
                    return@forEach
                }
                val approaching = selectedOrder == null || bus.order <= selectedOrder
                val color = if (approaching) primary else onSurfaceVariant
                val angle = bus.angle ?: run {
                    val idx = bus.polylineIndex
                    if (idx != null && idx + 1 < polyline.size) trackBearingDegrees(polyline[idx], polyline[idx + 1]) else 0f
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

        FilledTonalButton(
            onClick = onCenterCurrentStop,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(12.dp)
                .testTag("line_track_center_button")
        ) {
            Text(text = centerLabel, fontSize = 12.sp)
        }
    }
}
