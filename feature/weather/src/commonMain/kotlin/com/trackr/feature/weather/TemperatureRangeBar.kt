package com.trackr.feature.weather

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp

/**
 * 双端温度区间进度条：在统一温标里画出 `[rangeLeftPercent, rangeLeftPercent + rangeWidthPercent]`。
 * 三日常温对比与逐日预报列表共用，颜色全部取 M3 语义色（secondary → primary → tertiary 渐变）。
 */
@Composable
fun TemperatureRangeBar(
    rangeLeftPercent: Float,
    rangeWidthPercent: Float,
    modifier: Modifier = Modifier,
) {
    val barBrush = Brush.horizontalGradient(
        colors = listOf(
            MaterialTheme.colorScheme.secondary,
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.tertiary,
        ),
    )
    BoxWithConstraints(
        modifier = modifier
            .height(8.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
        val total = maxWidth
        val left = total * (rangeLeftPercent / 100f).coerceIn(0f, 1f)
        val maxBar = (total - left).coerceAtLeast(0.dp)
        val width = (total * (rangeWidthPercent / 100f))
            .coerceAtLeast(4.dp)
            .coerceAtMost(maxBar)
        if (width > 0.dp) {
            Box(
                modifier = Modifier
                    .offset(x = left)
                    .width(width)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(barBrush),
            )
        }
    }
}
