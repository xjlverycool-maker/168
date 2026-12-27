package com.trackr.feature.metro

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import com.trackr.core.model.MetroBounds
import com.trackr.core.model.MetroNetwork
import com.trackr.core.model.MetroPoint
import kotlin.math.min

/** 地图视口四周基础留白（对齐高德全屏视口，左右 20dp 轻微安全区）。 */
internal val MetroMapPadding = 20.dp

/** 把示意坐标适配进画布的缩放（1 = 完整线网刚好放下）。 */
data class MetroFit(
    val scale: Float,
    val offset: Offset
) {
    fun toScreen(point: MetroPoint, width: Float, height: Float, zoom: Float, pan: Offset): Offset {
        val baseX = offset.x + point.x * scale
        val baseY = offset.y + point.y * scale
        return Offset(
            x = (baseX - width / 2f) * zoom + width / 2f + pan.x,
            y = (baseY - height / 2f) * zoom + height / 2f + pan.y,
        )
    }
}

/**
 * 计算可见线网的紧密包围盒：以主走线 `c` 与可见站点为准，过滤 NaN/Inf 等无效坐标，
 * 避免异常点把整张线网缩小并挤到画布一角。
 * `lp` 线路名锚点可能故意放在线路外侧（如深圳 20 号线 `0 460`），不计入几何包围盒。
 * 选中单条线路时只统计该线；没有有效点时回落到线路/全网原始 bounds。
 */
fun computeTightMetroBounds(network: MetroNetwork, selectedLineName: String? = null): MetroBounds {
    val targetLines = if (selectedLineName == null) {
        network.lines
    } else {
        network.lines.filter { it.name == selectedLineName }
    }
    val targetStations = if (selectedLineName == null) {
        network.stations
    } else {
        network.stations.filter { selectedLineName in it.lines }
    }
    val points = buildList {
        targetLines.forEach { line ->
            line.tracks.forEach { track ->
                track.forEach { point -> if (point.isValidMetroCoord()) add(point) }
            }
        }
        targetStations.forEach { station ->
            if (station.point.isValidMetroCoord()) add(station.point)
        }
    }
    if (points.isEmpty()) {
        return network.line(selectedLineName)?.bounds ?: network.bounds
    }
    var minX = Float.POSITIVE_INFINITY
    var maxX = Float.NEGATIVE_INFINITY
    var minY = Float.POSITIVE_INFINITY
    var maxY = Float.NEGATIVE_INFINITY
    for (point in points) {
        if (point.x < minX) minX = point.x
        if (point.x > maxX) maxX = point.x
        if (point.y < minY) minY = point.y
        if (point.y > maxY) maxY = point.y
    }
    return MetroBounds(minX = minX, maxX = maxX, minY = minY, maxY = maxY)
}

private fun MetroPoint.isValidMetroCoord(): Boolean = x.isFinite() && y.isFinite()

fun fitMetroBounds(bounds: MetroBounds, width: Float, height: Float, padding: Float): MetroFit {
    if (width <= 0f || height <= 0f) return MetroFit(1f, Offset.Zero)
    if (bounds.isEmpty) {
        return MetroFit(1f, Offset(width / 2f - bounds.minX, height / 2f - bounds.minY))
    }
    // 限制单侧 padding 不超过画布尺寸的 20%，防止小屏/分屏下可用宽高被压成负数
    val safePaddingX = padding.coerceIn(0f, width * 0.2f)
    val safePaddingY = padding.coerceIn(0f, height * 0.2f)
    val availableWidth = (width - safePaddingX * 2f).coerceAtLeast(1f)
    val availableHeight = (height - safePaddingY * 2f).coerceAtLeast(1f)
    val scale = min(availableWidth / bounds.width, availableHeight / bounds.height).coerceAtLeast(0.0001f)
    return MetroFit(
        scale = scale,
        offset = Offset(
            x = width / 2f - (bounds.minX + bounds.maxX) / 2f * scale,
            y = height / 2f - (bounds.minY + bounds.maxY) / 2f * scale,
        )
    )
}

/**
 * 站名标注左上角：按高德 subway 数据的 `lg` 八方位把文字放在站点周围
 * （0 上、1 右上、2 右、3 右下、4 下、5 左下、6 左、7 左上），未知值按下方兜底。
 */
fun placeMetroStationLabel(
    center: Offset,
    labelDirection: Int,
    textWidth: Float,
    textHeight: Float,
    gap: Float
): Offset = when (labelDirection) {
    0 -> Offset(center.x - textWidth / 2f, center.y - gap - textHeight)
    1 -> Offset(center.x + gap, center.y - gap - textHeight)
    2 -> Offset(center.x + gap, center.y - textHeight / 2f)
    3 -> Offset(center.x + gap, center.y + gap)
    5 -> Offset(center.x - gap - textWidth, center.y + gap)
    6 -> Offset(center.x - gap - textWidth, center.y - textHeight / 2f)
    7 -> Offset(center.x - gap - textWidth, center.y - gap - textHeight)
    else -> Offset(center.x - textWidth / 2f, center.y + gap)
}
