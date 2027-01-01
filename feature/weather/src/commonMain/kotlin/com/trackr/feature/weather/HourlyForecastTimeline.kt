@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.trackr.feature.weather

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.trackr.core.network.weather.WeatherTexts
import kotlinx.collections.immutable.ImmutableList

/** 逐小时时间轴默认展示的小时数；展开后展示上游返回的全部（最多 120 小时）。 */
const val DEFAULT_HOURLY_COUNT: Int = 24

private val HOURLY_CELL_WIDTH = 78.dp
private val HOURLY_CELL_GAP = 6.dp
private val HOURLY_CURVE_HEIGHT = 28.dp

/**
 * 72~120 小时逐小时横向滚动时间轴：
 * - 默认只展示前 [DEFAULT_HOURLY_COUNT] 小时，点击「展开全部」一键切换；
 * - 每个小时格展示时间 / 天空图标 / 温度 / 降水概率（无概率时退回降水量）/ 风力；
 * - 底部用一条跨格连续的单调三次温度曲线连接所有小时，点选曲线区可切换跟随十字线与焦点读数；
 * - 曲线与格内文字共用同一温标，避免分段折线首尾拉平造成的温度走势失真。
 */
@Composable
fun HourlyForecastTimeline(
    description: String,
    hourly: ImmutableList<HourlyPointUi>,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (hourly.isEmpty()) return
    val visible = if (isExpanded) hourly else hourly.take(DEFAULT_HOURLY_COUNT)
    val (minTemp, tempSpan) = temperatureScale(visible.map { it.temperatureValue })
    val normalized = visible.map { normalizeTemperature(it.temperatureValue, minTemp, tempSpan) }
    val canExpand = hourly.size > DEFAULT_HOURLY_COUNT
    var selectedIndex by remember(visible) {
        mutableIntStateOf(visible.indexOfFirst { it.isNow }.coerceAtLeast(0))
    }

    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "逐小时预报",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (description.isNotBlank()) {
                        Text(
                            text = description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (canExpand) {
                    TextButton(
                        onClick = onToggleExpand,
                        modifier = Modifier.testTag("weather_hourly_toggle"),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = if (isExpanded) {
                                "收起至 $DEFAULT_HOURLY_COUNT 小时"
                            } else {
                                "展开全部 ${hourly.size} 小时"
                            },
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                itemsIndexed(
                    items = visible,
                    key = { index, point -> "${index}_${point.dayLabel}_${point.hourLabel}_${point.isNow}" },
                ) { index, point ->
                    HourlyCell(
                        point = point,
                        index = index,
                        normalized = normalized,
                        isFocused = index == selectedIndex,
                        onFocus = { selectedIndex = index },
                    )
                }
            }
        }
    }
}

@Composable
private fun HourlyCell(
    point: HourlyPointUi,
    index: Int,
    normalized: List<Float>,
    isFocused: Boolean,
    onFocus: () -> Unit,
) {
    val containerColor = if (isFocused) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val contentColor = if (isFocused) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val secondaryColor = if (isFocused) {
        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val lineColor = if (isFocused) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.tertiary
    }
    val crosshairColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.35f)

    Column(modifier = Modifier.width(HOURLY_CELL_WIDTH + HOURLY_CELL_GAP)) {
        Surface(
            modifier = Modifier.width(HOURLY_CELL_WIDTH),
            shape = RoundedCornerShape(16.dp),
            color = containerColor,
            contentColor = contentColor,
        ) {
            Column(
                modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = if (point.isNow) "现在" else point.hourLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Medium,
                    color = contentColor,
                    maxLines = 1,
                )
                Text(
                    text = point.dayLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = secondaryColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                WeatherSkyconIcon(
                    skyconCode = point.skyconCode,
                    contentDescription = WeatherTexts.skyconLabel(point.skyconCode).ifBlank { "天气" },
                    modifier = Modifier.size(22.dp),
                )
                Text(
                    text = point.temperature,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = contentColor,
                    maxLines = 1,
                )
                when {
                    point.rainChance != null -> Text(
                        text = "降水 ${point.rainChance}%",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (point.rainChance > 0) MaterialTheme.colorScheme.primary else secondaryColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    point.rain != null -> Text(
                        text = point.rain,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    else -> Text(
                        text = " ",
                        style = MaterialTheme.typography.labelSmall,
                        color = secondaryColor,
                        maxLines = 1,
                    )
                }
                if (point.windSpeed.isNotBlank()) {
                    Text(
                        text = point.windSpeed,
                        style = MaterialTheme.typography.labelSmall,
                        color = secondaryColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(HOURLY_CURVE_HEIGHT)
                .clearAndSetSemantics {}
                .testTag("weather_hourly_curve_$index")
                .pointerInput(index) {
                    detectTapGestures { onFocus() }
                },
        ) {
            val slot = size.width
            val pad = 3.dp.toPx()
            val usable = (size.height - pad * 2f).coerceAtLeast(1f)
            fun yOf(norm: Float): Float = pad + usable * (1f - norm)
            val globalPoints = normalized.mapIndexed { i, value ->
                ChartPoint((i + 0.5f) * slot, yOf(value))
            }
            val segments = monotoneCubicSegments(globalPoints)
            val offsetX = -index * slot
            val path = Path()

            fun appendCubic(segment: MonotoneCubicSegment) {
                val dx = segment.end.x - segment.start.x
                path.cubicTo(
                    segment.start.x + offsetX + dx / 3f,
                    segment.start.y + segment.startTangent * dx / 3f,
                    segment.end.x + offsetX - dx / 3f,
                    segment.end.y - segment.endTangent * dx / 3f,
                    segment.end.x + offsetX,
                    segment.end.y,
                )
            }

            if (index > 0) {
                val left = subMonotoneCubicSegment(segments[index - 1], 0.5f, 1f)
                path.moveTo(left.start.x + offsetX, left.start.y)
                appendCubic(left)
            } else {
                path.moveTo(0f, yOf(normalized[0]))
                path.lineTo(slot / 2f, yOf(normalized[0]))
            }
            if (index < normalized.lastIndex) {
                val right = subMonotoneCubicSegment(segments[index], 0f, 0.5f)
                appendCubic(right)
            } else {
                path.lineTo(slot / 2f, yOf(normalized[index]))
            }
            drawPath(
                path = path,
                color = lineColor,
                style = Stroke(
                    width = (if (isFocused) 2.75f else 2f).dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
            val centerX = slot / 2f
            val centerY = yOf(normalized[index])
            if (isFocused) {
                drawLine(
                    color = crosshairColor,
                    start = Offset(centerX, 0f),
                    end = Offset(centerX, size.height),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            drawCircle(
                color = lineColor,
                radius = (if (isFocused) 4f else 2.5f).dp.toPx(),
                center = Offset(centerX, centerY),
            )
        }
    }
}
