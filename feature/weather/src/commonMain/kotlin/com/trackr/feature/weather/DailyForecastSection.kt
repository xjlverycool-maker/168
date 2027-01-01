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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

/** 逐日预报默认展示天数；展开后展示上游返回的全部 15~16 天。 */
const val DEFAULT_DAILY_COUNT: Int = 7

/**
 * 15~16 天逐日预报列表：
 * - 默认折叠展示前 [DEFAULT_DAILY_COUNT] 天，点击「展开全部」一键展开全部天数；
 * - 顶部新增高/低温双线温度带轮廓，与下方列表共用 [selectedDateKey] 单一状态源，
 *   点击轮廓对应日期可同时切换行高亮与生活指数；
 * - 每行含日期 / 天气图标与文案 / 最低温 / [TemperatureRangeBar] / 最高温，温度条在全部天数共用温标；
 * - 每行可点击：按 `yyyy-MM-dd` 发出 [onSelectDate]，与生活指数卡片联动切换对应日期的穿衣 / 路况 / 洗车建议；
 *   当前选中日期使用 `primaryContainer / onPrimaryContainer` 高亮。
 */
@Composable
fun DailyForecastSection(
    daily: ImmutableList<DailyPointUi>,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    modifier: Modifier = Modifier,
    selectedDateKey: String? = null,
    onSelectDate: (String) -> Unit = {},
) {
    if (daily.isEmpty()) return
    val visible: ImmutableList<DailyPointUi> = if (isExpanded) {
        daily
    } else {
        daily.take(DEFAULT_DAILY_COUNT).toImmutableList()
    }
    val canExpand = daily.size > DEFAULT_DAILY_COUNT

    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "${daily.size} 日天气趋势",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (canExpand) {
                    TextButton(
                        onClick = onToggleExpand,
                        modifier = Modifier.testTag("weather_daily_toggle"),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = if (isExpanded) {
                                "收起至 $DEFAULT_DAILY_COUNT 天"
                            } else {
                                "展开全部 ${daily.size} 天"
                            },
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
            if (visible.size >= 2) {
                DailyTrendBand(
                    daily = visible,
                    selectedDateKey = selectedDateKey,
                    onSelectDate = onSelectDate,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp),
                )
            }
            visible.forEachIndexed { index, day ->
                val isSelected = selectedDateKey != null && day.dateKey == selectedDateKey
                val container = if (isSelected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLowest
                }
                val content = if (isSelected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
                val secondary = if (isSelected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
                Surface(
                    onClick = { if (day.dateKey.isNotBlank()) onSelectDate(day.dateKey) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("weather_daily_row_${day.dateKey.ifBlank { index.toString() }}"),
                    shape = RoundedCornerShape(12.dp),
                    color = container,
                    contentColor = content,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Column(modifier = Modifier.weight(0.8f)) {
                            Text(
                                text = day.dayLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = content,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = day.dateLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Row(
                            modifier = Modifier.weight(1.3f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            WeatherSkyconIcon(
                                skyconCode = day.skyconCode,
                                contentDescription = day.condition,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = day.condition,
                                style = MaterialTheme.typography.labelMedium,
                                color = secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Text(
                            text = day.low,
                            style = MaterialTheme.typography.labelMedium,
                            color = secondary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.weight(0.55f),
                            textAlign = TextAlign.End,
                        )
                        TemperatureRangeBar(
                            rangeLeftPercent = day.rangeLeft,
                            rangeWidthPercent = day.rangeWidth,
                            modifier = Modifier.weight(1.1f),
                        )
                        Text(
                            text = day.high,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = content,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.weight(0.55f),
                            textAlign = TextAlign.End,
                        )
                    }
                }
                if (index < visible.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                }
            }
        }
    }
}

@Composable
private fun DailyTrendBand(
    daily: ImmutableList<DailyPointUi>,
    selectedDateKey: String?,
    onSelectDate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val highColor = MaterialTheme.colorScheme.primary
    val lowColor = MaterialTheme.colorScheme.tertiary
    val bandColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
    val guideColor = MaterialTheme.colorScheme.outlineVariant
    val (minTemp, span) = temperatureScale(daily.flatMap { listOf(it.lowValue, it.highValue) })
    val selectedIndex = daily.indexOfFirst { it.dateKey == selectedDateKey }

    Canvas(
        modifier = modifier
            .testTag("weather_daily_trend")
            .semantics(mergeDescendants = true) {
                contentDescription = "逐日温度趋势，点击选择日期"
                onClick {
                    val key = if (selectedIndex >= 0) {
                        daily[selectedIndex].dateKey
                    } else {
                        daily.firstOrNull()?.dateKey.orEmpty()
                    }
                    if (key.isNotBlank()) onSelectDate(key)
                    true
                }
            }
            .pointerInput(daily, onSelectDate) {
                detectTapGestures { offset ->
                    val xs = daily.indices.map { size.width * (it + 0.5f) / daily.size }
                    val index = nearestIndexByX(offset.x, xs)
                    val key = daily.getOrNull(index)?.dateKey.orEmpty()
                    if (key.isNotBlank()) onSelectDate(key)
                }
            },
    ) {
        val pad = 6.dp.toPx()
        val usable = (size.height - pad * 2f).coerceAtLeast(1f)
        fun yOf(value: Double): Float = pad + usable * (1f - normalizeTemperature(value, minTemp, span))
        fun xOf(index: Int): Float = size.width * (index + 0.5f) / daily.size
        val highPoints = daily.mapIndexed { i, day -> ChartPoint(xOf(i), yOf(day.highValue)) }
        val lowPoints = daily.mapIndexed { i, day -> ChartPoint(xOf(i), yOf(day.lowValue)) }
        val highSegments = monotoneCubicSegments(highPoints)
        val lowSegments = monotoneCubicSegments(lowPoints)

        if (selectedIndex in daily.indices) {
            val x = xOf(selectedIndex)
            drawLine(
                color = guideColor,
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = 1.dp.toPx(),
            )
        }
        val bandPath = Path().apply {
            appendMonotoneCubicSegments(highSegments)
            appendMonotoneCubicSegmentsReversed(lowSegments)
            close()
        }
        drawPath(path = bandPath, color = bandColor)
        val stroke = Stroke(
            width = 2.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        drawPath(
            path = Path().apply { appendMonotoneCubicSegments(highSegments) },
            color = highColor,
            style = stroke,
        )
        drawPath(
            path = Path().apply { appendMonotoneCubicSegments(lowSegments) },
            color = lowColor,
            style = stroke,
        )
        daily.forEachIndexed { index, day ->
            val selected = index == selectedIndex
            val radius = (if (selected) 4f else 2.5f).dp.toPx()
            drawCircle(color = highColor, radius = radius, center = Offset(xOf(index), yOf(day.highValue)))
            drawCircle(color = lowColor, radius = radius, center = Offset(xOf(index), yOf(day.lowValue)))
        }
    }
}
