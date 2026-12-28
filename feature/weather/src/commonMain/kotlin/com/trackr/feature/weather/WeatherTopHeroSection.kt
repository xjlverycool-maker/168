@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalResourceApi::class,
)

package com.trackr.feature.weather

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.trackr.core.designsystem.icon.TrackrIcons
import com.trackr.core.domain.privacy.NearbyLocateMode
import com.trackr.core.network.weather.AqiTone
import org.jetbrains.compose.resources.ExperimentalResourceApi

/**
 * 天气页顶部 Hero：
 * - 城市切换胶囊（点击打开城市选择面板）；
 * - 隐私定位状态标签（点击循环切换 自动 / 手动 / 关闭），关闭后仅使用城市中心；
 * - 超大字号实时温度 + 体感/湿度/风向；
 * - `MaterialShapes`（graphics-shapes）气象徽章底托，内嵌 [AnimatedWeatherHeroIcon] 动态主视觉
 *   （Meteocons Lottie，减弱动画 / 测试 / 解析异常时自动回退 `TrackrIcons` 静态矢量）；
 * - 按天空状况映射的 M3 语义色动态渐变容器；
 * - 旧缓存 / 离线兜底时展示「缓存数据 · 更新于…」/「离线缓存 · 更新于…」角标（[cacheBadgeText] + [isOfflineCache]）。
 */
@Composable
fun WeatherTopHeroSection(
    location: WeatherLocation,
    current: CurrentWeatherUi,
    locateMode: NearbyLocateMode,
    isLocationEnabled: Boolean,
    isLocating: Boolean,
    onOpenCitySheet: () -> Unit,
    onCycleLocateMode: () -> Unit,
    modifier: Modifier = Modifier,
    cacheBadgeText: String? = null,
    isOfflineCache: Boolean = false,
) {
    val heroGradient = Brush.linearGradient(colors = heroGradientColors(current.skyconCode))
    val badgeShape = MaterialShapes.Sunny.toShape()

    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(heroGradient),
        ) {
            // graphics-shapes 太阳徽章底托：舞台化超大天气图标
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 34.dp, y = (-30).dp)
                    .size(168.dp)
                    .clip(badgeShape)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.28f)),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(
                        onClick = onOpenCitySheet,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .testTag("weather_city_trigger"),
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.62f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = TrackrIcons.LocationOn,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = location.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Icon(
                                imageVector = TrackrIcons.ArrowDropDown,
                                contentDescription = "切换城市",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    // 隐私定位状态标签：点击快速切换 自动 / 手动 / 关闭
                    Surface(
                        onClick = onCycleLocateMode,
                        modifier = Modifier.testTag("weather_location_mode_chip"),
                        shape = RoundedCornerShape(50),
                        color = if (isLocationEnabled) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.62f)
                        },
                        contentColor = if (isLocationEnabled) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = TrackrIcons.MyLocation,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = locateModeLabel(locateMode, isLocating),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.Top) {
                        Text(
                            text = "${current.temperature}",
                            style = MaterialTheme.typography.displayLarge,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "°",
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(badgeShape)
                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.66f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                // 动轨：顶部头图 Meteocons Lottie 动态图标（降级时自动回退 TrackrIcons 静态图标）
                                AnimatedWeatherHeroIcon(
                                    skyconCode = current.skyconCode,
                                    contentDescription = current.condition,
                                    modifier = Modifier.size(40.dp),
                                )
                            }
                            Text(
                                text = current.condition,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = "体感 ${current.feelsLike}°",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (current.keypoint.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.68f),
                    ) {
                        Text(
                            text = current.keypoint,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AqiStatusBadge(
                        aqi = current.aqi,
                        description = current.aqiDescription,
                        tone = current.aqiTone,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = current.updatedAt,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // 缓存更新时间戳角标：30 分钟 ~ 24 小时旧缓存 / 离线兜底
                if (!cacheBadgeText.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier.testTag("weather_cache_badge"),
                        shape = RoundedCornerShape(50),
                        color = if (isOfflineCache) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                        contentColor = if (isOfflineCache) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        },
                    ) {
                        Text(
                            text = if (isOfflineCache) {
                                "离线缓存 · 更新于 $cacheBadgeText"
                            } else {
                                "缓存数据 · 更新于 $cacheBadgeText"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        WeatherMetricTile(
                            icon = { Icon(TrackrIcons.Drop, contentDescription = null, modifier = Modifier.size(14.dp)) },
                            label = "湿度",
                            value = current.humidity,
                            modifier = Modifier.weight(1f),
                        )
                        WeatherMetricTile(
                            icon = { Icon(TrackrIcons.WeatherWind, contentDescription = null, modifier = Modifier.size(14.dp)) },
                            label = current.windDirection.ifBlank { "风向" },
                            value = current.windSpeed,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        WeatherMetricTile(
                            icon = { Icon(TrackrIcons.Navigation, contentDescription = null, modifier = Modifier.size(14.dp)) },
                            label = "能见度",
                            value = current.visibility,
                            modifier = Modifier.weight(1f),
                        )
                        WeatherMetricTile(
                            icon = { Icon(TrackrIcons.Thermometer, contentDescription = null, modifier = Modifier.size(14.dp)) },
                            label = "体感温度",
                            value = "${current.feelsLike}°",
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                if (current.sunrise.isNotBlank() || current.sunset.isNotBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (current.sunrise.isNotBlank()) {
                            SunTimeLabel(
                                icon = { Icon(TrackrIcons.Sunrise, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                text = "日出 ${current.sunrise}",
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (current.sunset.isNotBlank()) {
                            SunTimeLabel(
                                icon = { Icon(TrackrIcons.Sunset, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                text = "日落 ${current.sunset}",
                                modifier = Modifier.weight(1f),
                                alignEnd = true,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Hero 定位状态标签文案。 */
internal fun locateModeLabel(mode: NearbyLocateMode, isLocating: Boolean = false): String = when {
    isLocating -> "定位中…"
    mode == NearbyLocateMode.AUTO -> "自动定位"
    mode == NearbyLocateMode.MANUAL -> "手动定位"
    else -> "定位关闭"
}

/** 按天空状况从 M3 语义色派生渐变；不写死色值，深浅色主题自动适配。 */
@Composable
private fun heroGradientColors(skyconCode: String): List<Color> {
    val scheme = MaterialTheme.colorScheme
    return when {
        skyconCode.startsWith("CLEAR") ->
            listOf(scheme.primaryContainer, scheme.tertiaryContainer, scheme.surfaceContainerLow)
        skyconCode.contains("RAIN") || skyconCode.contains("STORM") ->
            listOf(scheme.secondaryContainer, scheme.primaryContainer, scheme.surfaceContainerLow)
        skyconCode.contains("SNOW") ->
            listOf(scheme.surfaceContainerHigh, scheme.secondaryContainer, scheme.surfaceContainerLow)
        skyconCode.contains("HAZE") || skyconCode == "FOG" ||
            skyconCode.contains("DUST") || skyconCode == "SAND" ->
            listOf(scheme.surfaceContainerHigh, scheme.surfaceContainerLow, scheme.surfaceContainerLowest)
        skyconCode == "WIND" ->
            listOf(scheme.tertiaryContainer, scheme.secondaryContainer, scheme.surfaceContainerLow)
        else ->
            listOf(scheme.secondaryContainer, scheme.surfaceContainerLow, scheme.surfaceContainerLowest)
    }
}

@Composable
private fun AqiStatusBadge(
    aqi: Int,
    description: String,
    tone: AqiTone,
) {
    val (container, content) = when (tone) {
        AqiTone.GOOD -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        AqiTone.FAIR -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        AqiTone.WARN -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        AqiTone.BAD -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = container,
        contentColor = content,
    ) {
        Text(
            text = "AQI $aqi · $description",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun WeatherMetricTile(
    icon: @Composable () -> Unit,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.68f),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                icon()
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SunTimeLabel(
    icon: @Composable () -> Unit,
    text: String,
    modifier: Modifier = Modifier,
    alignEnd: Boolean = false,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp, if (alignEnd) Alignment.End else Alignment.Start),
    ) {
        icon()
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}
