@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalResourceApi::class)

package com.trackr.feature.weather

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trackr.core.designsystem.component.FullscreenErrorView
import com.trackr.core.designsystem.component.FullscreenLoadingView
import com.trackr.core.designsystem.component.TrackrBottomSheet
import com.trackr.core.designsystem.resources.Res as DsRes
import com.trackr.core.designsystem.resources.ic_back
import com.trackr.core.designsystem.resources.ic_close
import com.trackr.core.designsystem.resources.ic_my_location
import com.trackr.core.designsystem.resources.ic_place
import com.trackr.core.designsystem.resources.ic_search
import com.trackr.core.designsystem.resources.ic_warning
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.network.weather.AqiTone
import com.trackr.core.network.weather.WeatherCity
import com.trackr.feature.weather.resources.Res as WRes
import com.trackr.feature.weather.resources.ic_weather_refresh
import com.trackr.feature.weather.resources.weather_alerts_count
import com.trackr.feature.weather.resources.weather_alerts_title
import com.trackr.feature.weather.resources.weather_aqi
import com.trackr.feature.weather.resources.weather_back
import com.trackr.feature.weather.resources.weather_city_close
import com.trackr.feature.weather.resources.weather_city_count_placeholder
import com.trackr.feature.weather.resources.weather_city_empty
import com.trackr.feature.weather.resources.weather_city_hint
import com.trackr.feature.weather.resources.weather_city_load_failed
import com.trackr.feature.weather.resources.weather_city_locating
import com.trackr.feature.weather.resources.weather_city_loading
import com.trackr.feature.weather.resources.weather_city_search_label
import com.trackr.feature.weather.resources.weather_city_search_placeholder
import com.trackr.feature.weather.resources.weather_city_title
import com.trackr.feature.weather.resources.weather_city_use_location
import com.trackr.feature.weather.resources.weather_daily_empty
import com.trackr.feature.weather.resources.weather_daily_title
import com.trackr.feature.weather.resources.weather_feels_like
import com.trackr.feature.weather.resources.weather_footer
import com.trackr.feature.weather.resources.weather_hourly_empty
import com.trackr.feature.weather.resources.weather_hourly_now
import com.trackr.feature.weather.resources.weather_hourly_title
import com.trackr.feature.weather.resources.weather_humidity
import com.trackr.feature.weather.resources.weather_keypoint_empty
import com.trackr.feature.weather.resources.weather_life_date
import com.trackr.feature.weather.resources.weather_life_empty
import com.trackr.feature.weather.resources.weather_life_level
import com.trackr.feature.weather.resources.weather_life_title
import com.trackr.feature.weather.resources.weather_loading
import com.trackr.feature.weather.resources.weather_refresh
import com.trackr.feature.weather.resources.weather_retry
import com.trackr.feature.weather.resources.weather_select_city
import com.trackr.feature.weather.resources.weather_title
import com.trackr.feature.weather.resources.weather_updated_at
import com.trackr.feature.weather.resources.weather_vehicle_area
import com.trackr.feature.weather.resources.weather_vehicle_free
import com.trackr.feature.weather.resources.weather_vehicle_less
import com.trackr.feature.weather.resources.weather_vehicle_loading
import com.trackr.feature.weather.resources.weather_vehicle_more
import com.trackr.feature.weather.resources.weather_vehicle_no_info
import com.trackr.feature.weather.resources.weather_vehicle_number
import com.trackr.feature.weather.resources.weather_vehicle_rule_label
import com.trackr.feature.weather.resources.weather_vehicle_time
import com.trackr.feature.weather.resources.weather_vehicle_title
import com.trackr.feature.weather.resources.weather_visibility
import com.trackr.feature.weather.resources.weather_wind
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource

/**
 * 天气与生活指数页（对应参考项目 `public/index.html` + `public/app.js` 的移动端视图）。
 *
 * 页面只负责展示 [WeatherUiState]，所有请求、限行日期判定、城市搜索都在 [WeatherViewModel] /
 * [WeatherLogic] 里完成；文案全部走资源（`values/strings.xml`），颜色全部走 M3 `colorScheme`
 * 与设计系统 `TrackrTheme.colors`，不写死色值。
 */
@Composable
fun WeatherScreen(
    state: WeatherUiState,
    onEvent: (WeatherEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val message = state.message
    LaunchedEffect(message?.id) {
        if (message != null) {
            snackbarHostState.showSnackbar(message.text)
            onEvent(WeatherEvent.DismissMessage(message.id))
        }
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = state.location?.name ?: stringResource(WRes.string.weather_title),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(WRes.string.weather_title),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { onEvent(WeatherEvent.Back) }) {
                        Icon(
                            imageVector = vectorResource(DsRes.drawable.ic_back),
                            contentDescription = stringResource(WRes.string.weather_back),
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { onEvent(WeatherEvent.Refresh) },
                        enabled = !state.refreshing,
                    ) {
                        Icon(
                            imageVector = vectorResource(WRes.drawable.ic_weather_refresh),
                            contentDescription = stringResource(WRes.string.weather_refresh),
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            state.location?.let { location ->
                LocationBar(location = location, onClick = { onEvent(WeatherEvent.OpenCityPicker) })
            }
            if (state.refreshing && state.content is WeatherContentState.Content) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Box(modifier = Modifier.fillMaxSize()) {
                when (val content = state.content) {
                    WeatherContentState.Loading -> FullscreenLoadingView(
                        message = stringResource(WRes.string.weather_loading),
                    )

                    is WeatherContentState.Error -> FullscreenErrorView(
                        errorMessage = content.message,
                        retryText = stringResource(WRes.string.weather_retry),
                        onRetry = { onEvent(WeatherEvent.Retry) },
                    )

                    is WeatherContentState.Content -> WeatherContent(
                        content = content,
                        onEvent = onEvent,
                    )
                }
            }
        }
    }

    state.cityPicker?.let { picker ->
        CityPickerSheet(
            picker = picker,
            locating = state.locating,
            onEvent = onEvent,
        )
    }
}

@Composable
private fun LocationBar(location: WeatherLocation, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            Icon(
                imageVector = vectorResource(DsRes.drawable.ic_place),
                contentDescription = null,
                modifier = Modifier
                    .padding(8.dp)
                    .size(18.dp),
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = location.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${location.latitude}, ${location.longitude}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = stringResource(WRes.string.weather_select_city),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun WeatherContent(
    content: WeatherContentState.Content,
    onEvent: (WeatherEvent) -> Unit,
) {
    val report = content.report
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "current") {
            CurrentWeatherCard(current = report.current)
        }
        if (report.alerts.isNotEmpty()) {
            item(key = "alerts") {
                AlertsSection(alerts = report.alerts)
            }
        }
        item(key = "vehicle") {
            VehicleLimitCard(limit = content.vehicleLimit)
        }
        item(key = "hourly") {
            SectionCard(title = stringResource(WRes.string.weather_hourly_title)) {
                if (report.hourly.isEmpty()) {
                    EmptyHint(stringResource(WRes.string.weather_hourly_empty))
                } else {
                    if (report.hourlyDescription.isNotBlank()) {
                        Text(
                            text = report.hourlyDescription,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    HourlyRow(hourly = report.hourly)
                }
            }
        }
        item(key = "daily") {
            SectionCard(title = stringResource(WRes.string.weather_daily_title)) {
                if (report.daily.isEmpty()) {
                    EmptyHint(stringResource(WRes.string.weather_daily_empty))
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        report.daily.forEach { day -> DailyRow(day = day) }
                    }
                }
            }
        }
        item(key = "life") {
            LifeSection(life = report.life)
        }
        item(key = "footer") {
            Text(
                text = stringResource(WRes.string.weather_footer),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun CurrentWeatherCard(current: CurrentWeatherUi) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = current.icon, fontSize = 52.sp)
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = "${current.temperature}°",
                            style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = current.condition,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                    Text(
                        text = stringResource(WRes.string.weather_feels_like, "${current.feelsLike}°"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = current.keypoint.ifBlank { stringResource(WRes.string.weather_keypoint_empty) },
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Spacer(modifier = Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                MetricCell(
                    label = stringResource(WRes.string.weather_humidity),
                    value = current.humidity,
                    modifier = Modifier.weight(1f),
                )
                MetricCell(
                    label = stringResource(WRes.string.weather_wind),
                    value = current.windSpeed,
                    supporting = current.windDirection,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                MetricCell(
                    label = stringResource(WRes.string.weather_aqi),
                    value = "${current.aqiDescription} ${current.aqi}",
                    supportingTone = current.aqiTone,
                    modifier = Modifier.weight(1f),
                )
                MetricCell(
                    label = stringResource(WRes.string.weather_visibility),
                    value = current.visibility,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(WRes.string.weather_updated_at, current.updatedAt),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MetricCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    supporting: String = "",
    supportingTone: AqiTone? = null,
) {
    val valueColor: Color = when (supportingTone) {
        AqiTone.GOOD -> TrackrTheme.colors.go
        AqiTone.FAIR, AqiTone.WARN -> TrackrTheme.colors.warn
        AqiTone.BAD -> MaterialTheme.colorScheme.error
        null -> MaterialTheme.colorScheme.onSurface
    }
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (supporting.isNotBlank()) {
            Text(
                text = supporting,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AlertsSection(alerts: List<AlertUi>) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = TrackrTheme.colors.warnContainer.copy(alpha = 0.55f),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = vectorResource(DsRes.drawable.ic_warning),
                    contentDescription = null,
                    tint = TrackrTheme.colors.warn,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(WRes.string.weather_alerts_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = stringResource(WRes.string.weather_alerts_count, alerts.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            alerts.forEachIndexed { index, alert ->
                if (index > 0) {
                    HorizontalDivider(color = TrackrTheme.colors.warn.copy(alpha = 0.2f))
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = alert.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TrackrTheme.colors.warn,
                    )
                    if (alert.sourceLine.isNotBlank()) {
                        Text(
                            text = alert.sourceLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (alert.description.isNotBlank()) {
                        Text(text = alert.description, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun VehicleLimitCard(limit: VehicleLimitUi?) {
    SectionCard(title = stringResource(WRes.string.weather_vehicle_title)) {
        if (limit == null) {
            Text(
                text = stringResource(WRes.string.weather_vehicle_loading),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@SectionCard
        }
        Column(modifier = Modifier.animateContentSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = limit.cityName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = limit.date,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            when {
                limit.emptyReason == VehicleEmptyReason.NO_TODAY_INFO -> Text(
                    text = stringResource(WRes.string.weather_vehicle_no_info),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                limit.emptyReason == VehicleEmptyReason.FREE_TODAY || limit.rules.isEmpty() -> Text(
                    text = stringResource(WRes.string.weather_vehicle_free),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = TrackrTheme.colors.go,
                )

                else -> VehicleRules(rules = limit.rules)
            }
        }
    }
}

@Composable
private fun VehicleRules(rules: List<VehicleLimitRuleUi>) {
    var expanded by rememberSaveable(rules.size, rules.first().limitNumber, rules.first().limitTime) {
        mutableStateOf(false)
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(WRes.string.weather_vehicle_number),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            rules.forEach { rule ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = TrackrTheme.colors.warnContainer,
                    contentColor = TrackrTheme.colors.warn,
                ) {
                    Text(
                        text = rule.limitNumber,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
            }
        }
        if (rules.first().limitTime.isNotBlank()) {
            Text(
                text = stringResource(WRes.string.weather_vehicle_time, rules.first().limitTime),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (rules.first().limitArea.isNotBlank()) {
            Text(
                text = stringResource(WRes.string.weather_vehicle_area, rules.first().limitArea),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(
            onClick = { expanded = !expanded },
            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
        ) {
            Text(
                text = stringResource(
                    if (expanded) WRes.string.weather_vehicle_less else WRes.string.weather_vehicle_more,
                ),
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                rules.forEachIndexed { index, rule ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(WRes.string.weather_vehicle_rule_label) + " ${index + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (rule.limitRule.isNotBlank()) {
                            Text(text = rule.limitRule, style = MaterialTheme.typography.bodySmall)
                        }
                        if (rules.size > 1) {
                            if (rule.limitNumber.isNotBlank()) {
                                Text(
                                    text = stringResource(WRes.string.weather_vehicle_number) + "：" + rule.limitNumber,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            if (rule.limitTime.isNotBlank()) {
                                Text(
                                    text = stringResource(WRes.string.weather_vehicle_time, rule.limitTime),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            if (rule.limitArea.isNotBlank()) {
                                Text(
                                    text = stringResource(WRes.string.weather_vehicle_area, rule.limitArea),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                    if (index < rules.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    }
                }
            }
        }
    }
}

@Composable
private fun HourlyRow(hourly: List<HourlyPointUi>) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(hourly) { point ->
            Column(
                modifier = Modifier.width(62.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = point.dayLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                Text(
                    text = if (point.isNow) stringResource(WRes.string.weather_hourly_now) else point.hourLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (point.isNow) FontWeight.Bold else FontWeight.Normal,
                    color = if (point.isNow) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
                Text(text = point.icon, fontSize = 24.sp)
                Text(
                    text = point.temperature,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = point.rain ?: " ",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun DailyRow(day: DailyPointUi) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.width(52.dp)) {
            Text(
                text = day.dayLabel,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Text(
                text = day.dateLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Text(
            text = day.icon,
            fontSize = 24.sp,
            modifier = Modifier.width(36.dp),
            textAlign = TextAlign.Center,
        )
        Text(
            text = day.condition,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(52.dp),
        )
        Text(
            text = day.low,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(36.dp),
            textAlign = TextAlign.End,
        )
        RangeBar(
            rangeLeft = day.rangeLeft,
            rangeWidth = day.rangeWidth,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp),
        )
        Text(
            text = day.high,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(36.dp),
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun RangeBar(rangeLeft: Float, rangeWidth: Float, modifier: Modifier = Modifier) {
    BoxWithConstraints(
        modifier = modifier
            .height(6.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Box(
            modifier = Modifier
                .offset(x = maxWidth * (rangeLeft / 100f))
                .width(maxWidth * (rangeWidth / 100f))
                .height(6.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
        )
    }
}

@Composable
private fun LifeSection(life: LifeIndicesUi) {
    SectionCard(
        title = stringResource(WRes.string.weather_life_title),
        subtitle = life.dateLabel.takeIf { it.isNotBlank() }?.let { stringResource(WRes.string.weather_life_date, it) },
    ) {
        if (life.items.isEmpty()) {
            EmptyHint(stringResource(WRes.string.weather_life_empty))
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                life.items.forEachIndexed { index, item ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = item.icon,
                            fontSize = 26.sp,
                            modifier = Modifier.width(36.dp),
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = item.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                ) {
                                    Text(
                                        text = stringResource(WRes.string.weather_life_level, item.level),
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            if (item.desc.isNotBlank()) {
                                Text(
                                    text = item.desc,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            if (item.detail.isNotBlank()) {
                                Text(
                                    text = item.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    subtitle: String? = null,
    content: @Composable () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun CityPickerSheet(
    picker: CityPickerUi,
    locating: Boolean,
    onEvent: (WeatherEvent) -> Unit,
) {
    TrackrBottomSheet(onDismissRequest = { onEvent(WeatherEvent.CloseCityPicker) }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .padding(horizontal = 18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(WRes.string.weather_city_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = stringResource(WRes.string.weather_city_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { onEvent(WeatherEvent.CloseCityPicker) }) {
                    Icon(
                        imageVector = vectorResource(DsRes.drawable.ic_close),
                        contentDescription = stringResource(WRes.string.weather_city_close),
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedTextField(
                value = picker.query,
                onValueChange = { onEvent(WeatherEvent.CityQueryChanged(it)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                placeholder = { Text(stringResource(WRes.string.weather_city_search_placeholder)) },
                leadingIcon = {
                    Icon(
                        imageVector = vectorResource(DsRes.drawable.ic_search),
                        contentDescription = stringResource(WRes.string.weather_city_search_label),
                    )
                },
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = { onEvent(WeatherEvent.UseMyLocation) },
                enabled = !locating,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
            ) {
                if (locating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        imageVector = vectorResource(DsRes.drawable.ic_my_location),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(
                        if (locating) WRes.string.weather_city_locating else WRes.string.weather_city_use_location,
                    ),
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            when {
                picker.loading -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(WRes.string.weather_city_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                picker.failed -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(WRes.string.weather_city_load_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                    )
                }

                picker.results.isEmpty() -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(WRes.string.weather_city_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                else -> {
                    Text(
                        text = stringResource(WRes.string.weather_city_count_placeholder, picker.totalCities),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(bottom = 16.dp),
                    ) {
                        items(picker.results, key = { it.id }) { city ->
                            CityRow(
                                city = city,
                                selected = city.id == picker.selectedCityId,
                                onClick = { onEvent(WeatherEvent.SelectCity(city.id)) },
                            )
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CityRow(city: WeatherCity, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = city.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = city.province,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        if (selected) {
            Text(
                text = city.pinyin,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
            )
        }
    }
}
