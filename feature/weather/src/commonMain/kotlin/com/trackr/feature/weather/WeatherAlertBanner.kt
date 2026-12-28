@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.trackr.feature.weather

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.trackr.core.designsystem.icon.TrackrIcons
import com.trackr.core.network.weather.WeatherTexts
import kotlinx.collections.immutable.ImmutableList

/**
 * 气象预警可展开卡片：
 * - 按蓝 / 黄 / 橙 / 红等级映射 M3 语义容器色（蓝 → secondaryContainer，黄 → tertiaryContainer，
 *   橙 → errorContainer，红 → errorContainer 并加粗描边层级）；
 * - 图标统一使用 [TrackrIcons.Warning]，不再使用 ⚠ 字符；
 * - 展开 / 收起走 `motionScheme.defaultSpatialSpec()` 弹簧动效。
 */
@Composable
fun WeatherAlertBanner(
    alerts: ImmutableList<AlertUi>,
    expandedIndices: Set<Int>,
    onToggleExpand: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        alerts.forEachIndexed { index, alert ->
            val level = alert.colorLevel ?: WeatherTexts.alertColor(alert.title)
            val (containerColor, contentColor) = alertColors(level)
            val isExpanded = index in expandedIndices

            Surface(
                onClick = { onToggleExpand(index) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("weather_alert_item_$index")
                    .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()),
                shape = RoundedCornerShape(20.dp),
                color = containerColor,
                contentColor = contentColor,
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = TrackrIcons.Warning,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = alert.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = contentColor,
                            maxLines = if (isExpanded) 4 else 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = if (isExpanded) "收起" else "展开",
                            style = MaterialTheme.typography.labelSmall,
                            color = contentColor.copy(alpha = 0.8f),
                        )
                    }
                    if (isExpanded) {
                        if (alert.description.isNotBlank()) {
                            Text(
                                text = alert.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = contentColor.copy(alpha = 0.92f),
                            )
                        }
                        if (alert.sourceLine.isNotBlank()) {
                            Text(
                                text = alert.sourceLine,
                                style = MaterialTheme.typography.labelSmall,
                                color = contentColor.copy(alpha = 0.75f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun alertColors(level: String?): Pair<androidx.compose.ui.graphics.Color, androidx.compose.ui.graphics.Color> {
    val scheme = MaterialTheme.colorScheme
    return when (level) {
        "红色" -> scheme.errorContainer to scheme.onErrorContainer
        "橙色" -> scheme.errorContainer.copy(alpha = 0.78f) to scheme.onErrorContainer
        "黄色" -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        "蓝色" -> scheme.secondaryContainer to scheme.onSecondaryContainer
        else -> scheme.surfaceContainerHigh to scheme.onSurface
    }
}
