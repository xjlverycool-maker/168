@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.trackr.feature.weather

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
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
import com.trackr.core.designsystem.icon.TrackrIcons
import com.trackr.ui.animation.LocalAnimationEnabled

/** 天气区块统一 24dp 外卡（与 16dp 内边距形成 8dp 同心圆角内层） */
private val WeatherCardShape = RoundedCornerShape(24.dp)

/** 卡片内层标题图标底托：36dp 触控区 + 8dp 同心圆角 */
private val LifeIconBadgeShape = RoundedCornerShape(8.dp)

/** 生活指数子卡片：16dp 圆角（24dp 外卡内层） */
private val LifeItemShape = RoundedCornerShape(16.dp)

/** 限行相关徽标：8dp 同心圆角 */
private val LimitBadgeShape = RoundedCornerShape(8.dp)

/**
 * 生活与出行区块：
 * - 8 项生活指数双列网格卡片（24dp 外卡 + 16dp 内边距 + 8dp 同心圆角 36dp 图标底托，全矢量图标零 Emoji；
 *   点击弹簧展开详情，路况/出行使用 `secondaryContainer / onSecondaryContainer` 高亮，动画受 [LocalAnimationEnabled] 门控）；
 * - 当前城市尾号限行卡片（加载 / 失败重试 / 今日不限行 / 暂无今日信息 / 限行规则）独立容错，
 *   失败不影响主天气与其他生活指数。
 */
@Composable
fun LifeAndTrafficGrid(
    life: LifeIndicesUi,
    expandedFields: Set<String>,
    onToggleExpand: (String) -> Unit,
    limitState: VehicleLimitUiState,
    onRetryVehicleLimit: () -> Unit,
    modifier: Modifier = Modifier,
    showLifeCard: Boolean = life.items.isNotEmpty(),
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (showLifeCard || life.items.isNotEmpty()) {
            LifeIndicesGridCard(
                life = life,
                expandedFields = expandedFields,
                onToggleExpand = onToggleExpand,
                modifier = Modifier.testTag("weather_life_card"),
            )
        }
        VehicleLimitCard(
            limitState = limitState,
            onRetry = onRetryVehicleLimit,
            modifier = Modifier.testTag("weather_vehicle_card"),
        )
    }
}

/** 8 项生活指数两列网格卡片：24dp 外卡 + 16dp 内边距 + 8dp 同心圆角。 */
@Composable
private fun LifeIndicesGridCard(
    life: LifeIndicesUi,
    expandedFields: Set<String>,
    onToggleExpand: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val animationsEnabled = LocalAnimationEnabled.current
    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        shape = WeatherCardShape,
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
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = LifeIconBadgeShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(36.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = TrackrIcons.WeatherSunny,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Text(
                    text = "生活与出行指数",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (life.dateLabel.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Text(
                            text = life.dateLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            if (life.items.isEmpty()) {
                Surface(
                    shape = LifeItemShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "当日暂无生活指数",
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp, horizontal = 12.dp),
                    )
                }
            } else {
                life.items.chunked(2).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        rowItems.forEach { item ->
                            val isExpanded = item.field in expandedFields
                            val isTravelHighlight = item.field == "RoadConditionIndex" || item.field == "TravelIndex"
                            val cardBg = if (isTravelHighlight) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            }
                            val cardContent = if (isTravelHighlight) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                            val secondaryContent = if (isTravelHighlight) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            val badgeBg = if (isTravelHighlight) {
                                MaterialTheme.colorScheme.surfaceContainerLowest
                            } else {
                                MaterialTheme.colorScheme.primaryContainer
                            }
                            val badgeContent = if (isTravelHighlight) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            }
                            Surface(
                                onClick = { onToggleExpand(item.field) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("weather_life_item_${item.field}")
                                    .animateContentSize(
                                        animationSpec = if (animationsEnabled) {
                                            MaterialTheme.motionScheme.defaultSpatialSpec()
                                        } else {
                                            snap()
                                        },
                                    ),
                                shape = LifeItemShape,
                                color = cardBg,
                                contentColor = cardContent,
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        // 36dp 图标底托 + 8dp 同心圆角（24dp 外卡 - 16dp 内边距）
                                        Surface(
                                            shape = LifeIconBadgeShape,
                                            color = badgeBg,
                                            contentColor = badgeContent,
                                            modifier = Modifier
                                                .size(36.dp)
                                                .testTag("weather_life_icon_${item.field}"),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = lifeIndexIcon(item.field),
                                                    contentDescription = null,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.label,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = secondaryContent,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = item.desc.ifBlank { "—" },
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = cardContent,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Text(
                                            text = "${item.level}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = secondaryContent,
                                        )
                                    }
                                    if (isExpanded) {
                                        Text(
                                            text = item.detail.ifBlank { "暂无更多建议" },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = secondaryContent,
                                        )
                                    }
                                }
                            }
                        }
                        if (rowItems.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

/** 今日尾号限行独立容错卡片：Loading / Loaded / Error 局部降级，不阻塞主天气展示。 */
@Composable
private fun VehicleLimitCard(
    limitState: VehicleLimitUiState,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        shape = WeatherCardShape,
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = LifeIconBadgeShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(36.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = TrackrIcons.Car,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Text(
                    text = "今日尾号限行",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            when (limitState) {
                VehicleLimitUiState.Loading -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularWavyProgressIndicator(modifier = Modifier.size(22.dp))
                        Text(
                            text = "正在查询当地今日限行政策…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                is VehicleLimitUiState.Error -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "限行信息暂不可用",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = onRetry,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text("重试")
                        }
                    }
                }

                is VehicleLimitUiState.Loaded -> {
                    val info = limitState.data
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = info.cityName,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (info.date.isNotBlank()) {
                            Text(
                                text = info.date,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    when (info.emptyReason) {
                        VehicleEmptyReason.NO_TODAY_INFO -> Text(
                            text = "${info.cityName}暂无今日限行信息",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        VehicleEmptyReason.FREE_TODAY -> Surface(
                            shape = LimitBadgeShape,
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        ) {
                            Text(
                                text = "${info.cityName} · 今日不限行",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }

                        null -> info.rules.forEach { rule ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Surface(
                                    shape = LimitBadgeShape,
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                ) {
                                    Text(
                                        text = rule.limitNumber,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    if (rule.limitTime.isNotBlank()) {
                                        Text(
                                            text = rule.limitTime,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    }
                                    if (rule.limitArea.isNotBlank()) {
                                        Text(
                                            text = rule.limitArea,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (rule.limitRule.isNotBlank() && rule.limitRule != rule.limitArea) {
                                        Text(
                                            text = rule.limitRule,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
