package com.trackr.feature.weather

import androidx.compose.ui.graphics.Path

/** 将单调三次 Hermite 段序列追加到 [Path]；首段自动 moveTo，后续段连续衔接。 */
fun Path.appendMonotoneCubicSegments(
    segments: List<MonotoneCubicSegment>,
    offsetX: Float = 0f,
) {
    if (segments.isEmpty()) return
    moveTo(segments.first().start.x + offsetX, segments.first().start.y)
    segments.forEach { segment ->
        val dx = segment.end.x - segment.start.x
        cubicTo(
            segment.start.x + offsetX + dx / 3f,
            segment.start.y + segment.startTangent * dx / 3f,
            segment.end.x + offsetX - dx / 3f,
            segment.end.y - segment.endTangent * dx / 3f,
            segment.end.x + offsetX,
            segment.end.y,
        )
    }
}

/** 反向追加曲线段，用于闭合高低温面积带；从末段终点开始，不调用 moveTo。 */
fun Path.appendMonotoneCubicSegmentsReversed(
    segments: List<MonotoneCubicSegment>,
    offsetX: Float = 0f,
) {
    for (i in segments.lastIndex downTo 0) {
        val segment = segments[i]
        val dx = segment.end.x - segment.start.x
        cubicTo(
            segment.end.x + offsetX - dx / 3f,
            segment.end.y - segment.endTangent * dx / 3f,
            segment.start.x + offsetX + dx / 3f,
            segment.start.y + segment.startTangent * dx / 3f,
            segment.start.x + offsetX,
            segment.start.y,
        )
    }
}
