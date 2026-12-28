@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.trackr.feature.weather

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList

/** 逐日预报默认展示天数；展开后展示上游返回的全部 15~16 天。 */
const val DEFAULT_DAILY_COUNT: Int = 7

/**
 * 15~16 天逐日预报列表：
 * - 默认折叠展示前 [DEFAULT_DAILY_COUNT] 天，点击「展开全部」一键展开全部天数；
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
    val visible = if (isExpanded) daily else daily.take(DEFAULT_DAILY_COUNT)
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
