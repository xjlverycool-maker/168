package com.trackr.feature.metro

import androidx.compose.ui.geometry.Offset
import com.trackr.core.model.MetroBounds
import com.trackr.core.model.MetroPoint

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

fun fitMetroBounds(bounds: MetroBounds, width: Float, height: Float, padding: Float): MetroFit {
    if (width <= 0f || height <= 0f) return MetroFit(1f, Offset.Zero)
    if (bounds.isEmpty) {
        return MetroFit(1f, Offset(width / 2f - bounds.minX, height / 2f - bounds.minY))
    }
    val availableWidth = (width - padding * 2f).coerceAtLeast(1f)
    val availableHeight = (height - padding * 2f).coerceAtLeast(1f)
    val scale = minOf(availableWidth / bounds.width, availableHeight / bounds.height).coerceAtLeast(0.0001f)
    return MetroFit(
        scale = scale,
        offset = Offset(
            x = width / 2f - (bounds.minX + bounds.maxX) / 2f * scale,
            y = height / 2f - (bounds.minY + bounds.maxY) / 2f * scale,
        )
    )
}
