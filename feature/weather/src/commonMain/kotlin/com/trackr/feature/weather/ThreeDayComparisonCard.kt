@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.trackr.feature.weather

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList

/**
 * “昨天 · 今天 · 明天”三日横向对比卡片：
 * - 利用 `begin = now - 86400` 返回的昨日数据，突出今日/明日相对昨日的最高温、最低温变化；
 * - 三日共用同一温度刻度，用 [TemperatureRangeBar] 直观呈现升降温；
 * - 今天列使用 primaryContainer 高亮，昨日 / 明日使用 surfaceContainerLow。
 */
@Composable
fun ThreeDayComparisonCard(
    days: ImmutableList<ThreeDayPointUi>,
    modifier: Modifier = Modifier,
) {
    if (days.isEmpty()) return
    ElevatedCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("weather_three_day_card"),
        shape = RoundedCornerShape(20.dp),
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
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "三日温度对比",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "昨天 · 今天 · 明天，看升降温和天气演变",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                days.forEach { day ->
                    val isToday = day.role == ThreeDayRole.TODAY
                    val container = if (isToday) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    }
                    val content = if (isToday) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                    val secondary = if (isToday) {
                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .testTag("weather_three_day_${day.role.name.lowercase()}"),
                        shape = RoundedCornerShape(16.dp),
                        color = container,
                        contentColor = content,
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = day.dayLabel,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = content,
                                maxLines = 1,
                            )
                            Text(
                                text = day.dateLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = secondary,
                                maxLines = 1,
                            )
                            WeatherSkyconIcon(
                                skyconCode = day.skyconCode,
                                contentDescription = day.condition,
                                modifier = Modifier.size(26.dp),
                            )
                            Text(
                                text = day.condition,
                                style = MaterialTheme.typography.labelMedium,
                                color = content,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = day.high,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = content,
                                    maxLines = 1,
                                )
                                Text(
                                    text = day.low,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = secondary,
                                    maxLines = 1,
                                )
                            }
                            TemperatureRangeBar(
                                rangeLeftPercent = day.rangeLeft,
                                rangeWidthPercent = day.rangeWidth,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            val deltaText = buildDeltaText(day)
                            if (deltaText != null) {
                                Text(
                                    text = deltaText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = secondary,
                                    maxLines = 2,
                                    textAlign = TextAlign.Center,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun buildDeltaText(day: ThreeDayPointUi): String? {
    val parts = buildList {
        day.highDelta?.let { add("最高 $it") }
        day.lowDelta?.let { add("最低 $it") }
    }
    if (parts.isEmpty()) return null
    return "较昨日 ${parts.joinToString(" · ")}"
}
