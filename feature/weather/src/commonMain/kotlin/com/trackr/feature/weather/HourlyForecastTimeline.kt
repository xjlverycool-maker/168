@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.trackr.feature.weather

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.trackr.core.network.weather.WeatherTexts
import kotlinx.collections.immutable.ImmutableList

/** 逐小时时间轴默认展示的小时数；展开后展示上游返回的全部（最多 120 小时）。 */
const val DEFAULT_HOURLY_COUNT: Int = 24

/**
 * 72~120 小时逐小时横向滚动时间轴：
 * - 默认只展示前 [DEFAULT_HOURLY_COUNT] 小时，点击「展开全部」一键切换；
 * - 每个小时格展示时间 / 天空图标 / 温度 / 降水概率（无概率时退回降水量）/ 风力；
 * - 格内用 Canvas 画与前后时刻相连的温度折线，滚动时折线连续。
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
    val temps = visible.map { it.temperatureValue }
    val minTemp = temps.minOrNull() ?: 0.0
    val maxTemp = temps.maxOrNull() ?: 0.0
    val span = (maxTemp - minTemp).takeIf { it > 0.05 } ?: 1.0
    val canExpand = hourly.size > DEFAULT_HOURLY_COUNT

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
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(
                    items = visible,
                    key = { index, point -> "${index}_${point.dayLabel}_${point.hourLabel}_${point.isNow}" },
                ) { index, point ->
                    val prevTemp = visible.getOrNull(index - 1)?.temperatureValue ?: point.temperatureValue
                    val nextTemp = visible.getOrNull(index + 1)?.temperatureValue ?: point.temperatureValue
                    HourlyCell(
                        point = point,
                        prevTemp = prevTemp,
                        nextTemp = nextTemp,
                        minTemp = minTemp,
                        tempSpan = span,
                    )
                }
            }
        }
    }
}

@Composable
private fun HourlyCell(
    point: HourlyPointUi,
    prevTemp: Double,
    nextTemp: Double,
    minTemp: Double,
    tempSpan: Double,
) {
    val isNow = point.isNow
    val containerColor = if (isNow) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val contentColor = if (isNow) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val secondaryColor = if (isNow) {
        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val lineColor = if (isNow) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        contentColor = contentColor,
        modifier = Modifier.width(78.dp),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = if (isNow) "现在" else point.hourLabel,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (isNow) FontWeight.Bold else FontWeight.Medium,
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
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp),
            ) {
                val pad = 3.dp.toPx()
                val usable = (size.height - pad * 2f).coerceAtLeast(1f)
                fun yOf(temp: Double): Float =
                    pad + usable * (1f - ((temp - minTemp) / tempSpan).toFloat().coerceIn(0f, 1f))
                val yCur = yOf(point.temperatureValue)
                val yPrev = yOf(prevTemp)
                val yNext = yOf(nextTemp)
                val path = Path().apply {
                    moveTo(0f, yPrev)
                    lineTo(size.width / 2f, yCur)
                    lineTo(size.width, yNext)
                }
                drawPath(
                    path = path,
                    color = lineColor,
                    style = Stroke(
                        width = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
                drawCircle(
                    color = lineColor,
                    radius = 2.5.dp.toPx(),
                    center = Offset(size.width / 2f, yCur),
                )
            }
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
}
