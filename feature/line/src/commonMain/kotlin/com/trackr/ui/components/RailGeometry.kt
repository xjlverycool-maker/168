package com.trackr.ui.components

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.trackr.core.model.BusStop
import com.trackr.core.model.LiveBus

/** 横排走向条的内容左右留白；与 [HorizontalRouteRail] 共用 */
internal val RailSidePadding = 16.dp

/** 按真实站距分配列宽时的可读下限与上限：短站名不窄于 48dp，长站距不把相邻站名拉散 */
private val MinRailColumnWidth = 48.dp
private val MaxRailColumnWidth = 104.dp
private const val MinWidthRatio = 0.7f
private const val MaxWidthRatio = 2.2f

/**
 * 横排走向条的纯几何布局：列宽、每站中心 x、内容总宽（均含 [RailSidePadding]）。
 *
 * 站距有效时按相邻两段站距的均值相对中位数的比例分配列宽（钳制在 [MinRailColumnWidth, MaxRailColumnWidth]），
 * 让长站距在视觉上真正更长；站距来自数据源真实站间里程，缺失时由站表坐标推算地理距离，
 * 两者皆不可得（缺站距、长度不对齐或含非法值）时退化为等宽 [HorizontalRailColumnWidth]。
 * 计算过程无组合、无动画、无状态槽，可直接单测。
 */
internal data class RailGeometry(
    val columnWidths: List<Dp>,
    val stationCenterX: List<Dp>,
    val contentWidth: Dp
) {
    /** 车辆在横条上的中心 x（dp，相对内容左边缘）；不在站表内时返回 null */
    fun busPositionX(stops: List<BusStop>, bus: LiveBus): Float? {
        val index = stops.indexOfFirst { it.order == bus.order }
        if (index < 0) return null
        val progress = when {
            bus.isArrived || !bus.hasValidProgress -> 1f
            index == 0 -> 0f
            else -> bus.segmentProgress.coerceIn(0f, 1f)
        }
        if (index == 0) return stationCenterX[0].value
        val fromX = stationCenterX[index - 1].value
        val toX = stationCenterX[index].value
        return fromX + (toX - fromX) * progress
    }
}

/**
 * @param stopDistancesMeters 与 [stops] 对齐的站距数组：`[0] = 0.0`，`[i]` = 第 i 站 → 第 i+1 站（米）
 * @param baseColumnWidth 无站距时的等宽列宽
 */
internal fun computeRailGeometry(
    stops: List<BusStop>,
    stopDistancesMeters: List<Double> = emptyList(),
    baseColumnWidth: Dp = HorizontalRailColumnWidth
): RailGeometry {
    val count = stops.size
    if (count == 0) {
        return RailGeometry(emptyList(), emptyList(), RailSidePadding * 2)
    }
    val aligned = stopDistancesMeters.size == count &&
        stopDistancesMeters[0] == 0.0 &&
        (1 until count).all { stopDistancesMeters[it].isFinite() && stopDistancesMeters[it] > 0.0 }
    val widths = if (!aligned) {
        List(count) { baseColumnWidth }
    } else {
        val sorted = (1 until count).map { stopDistancesMeters[it] }.sorted()
        // 下中位数：真实站距多为短段+少量长段，取上中位数会把多数列压到宽度下限、失去里程区分度
        val median = sorted[(sorted.size - 1) / 2]
        List(count) { i ->
            val left = if (i >= 1) stopDistancesMeters[i] else stopDistancesMeters.getOrNull(1) ?: median
            val right = if (i + 1 < count) stopDistancesMeters[i + 1] else stopDistancesMeters.getOrNull(count - 1) ?: median
            val average = (left + right) / 2.0
            val ratio = (average / median).toFloat().coerceIn(MinWidthRatio, MaxWidthRatio)
            (baseColumnWidth * ratio).coerceIn(MinRailColumnWidth, MaxRailColumnWidth)
        }
    }
    var cursor = RailSidePadding
    val centers = ArrayList<Dp>(count)
    for (w in widths) {
        centers += cursor + w / 2
        cursor += w
    }
    return RailGeometry(
        columnWidths = widths,
        stationCenterX = centers,
        contentWidth = cursor + RailSidePadding
    )
}

/** 与 [RailGeometry.busPositionX] 等价的等距下标口径，供不传站距的调用方使用 */
internal fun busRailPosition(stops: List<BusStop>, bus: LiveBus): Float? {
    val index = stops.indexOfFirst { it.order == bus.order }
    if (index < 0) return null
    if (bus.isArrived || !bus.hasValidProgress) return index.toFloat()
    if (index == 0) return 0f
    return (index - 1) + bus.segmentProgress.coerceIn(0f, 1f)
}
