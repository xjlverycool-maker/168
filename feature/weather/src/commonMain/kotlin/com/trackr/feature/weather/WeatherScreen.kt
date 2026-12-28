@file:OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalResourceApi::class,
    ExperimentalLayoutApi::class,
)

package com.trackr.feature.weather

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.trackr.core.designsystem.icon.TrackrIcons
import com.trackr.core.network.weather.GeoPlace
import com.trackr.core.network.weather.WeatherCity
import com.trackr.ui.animation.LocalAnimationEnabled
import com.trackr.feature.weather.resources.Res as WRes
import com.trackr.feature.weather.resources.weather_back
import com.trackr.feature.weather.resources.weather_city_empty
import com.trackr.feature.weather.resources.weather_city_locating
import com.trackr.feature.weather.resources.weather_city_search_label
import com.trackr.feature.weather.resources.weather_city_title
import com.trackr.feature.weather.resources.weather_city_use_location
import com.trackr.feature.weather.resources.weather_loading
import com.trackr.feature.weather.resources.weather_refresh
import com.trackr.feature.weather.resources.weather_retry
import kotlinx.collections.immutable.ImmutableList
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.stringResource

/**
 * 天气与生活指数页（Material 3 Expressive）。
 *
 * 页面只做装配：把不可变 [WeatherUiState] 分发给各高内聚无状态子组件
 * （[WeatherTopHeroSection] / [WeatherAlertBanner] / [MinutelyRainCard] / [ThreeDayComparisonCard] /
 * [HourlyForecastTimeline] / [DailyForecastSection] / [LifeAndTrafficGrid]），
 * 所有请求、限行独立加载、城市搜索、同步公交城市都在 [WeatherViewModel] / [WeatherLogic] 中完成；
 * 文案/颜色全部走资源与 M3 `colorScheme` 语义令牌，图标全部走 [TrackrIcons] 矢量。
 */
@Composable
fun WeatherScreen(
    state: WeatherUiState,
    onEvent: (WeatherEvent) -> Unit,
    modifier: Modifier = Modifier,
    onNavigateBack: (() -> Unit)? = null,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("weather_root"),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            CenterAlignedTopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                navigationIcon = {
                    if (onNavigateBack != null) {
                        IconButton(onClick = onNavigateBack) {
                            Icon(
                                imageVector = TrackrIcons.Back,
                                contentDescription = stringResource(WRes.string.weather_back),
                            )
                        }
                    }
                },
                title = {
                    Text(
                        text = "天气",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                },
                actions = {
                    IconButton(
                        onClick = { onEvent(WeatherEvent.Refresh) },
                        enabled = !state.isRefreshing,
                    ) {
                        Icon(
                            imageVector = TrackrIcons.Refresh,
                            contentDescription = stringResource(WRes.string.weather_refresh),
                        )
                    }
                    IconButton(
                        onClick = { onEvent(WeatherEvent.RequestCurrentLocation) },
                        enabled = !state.isLocating,
                        modifier = Modifier.testTag("weather_locate"),
                    ) {
                        Icon(
                            imageVector = TrackrIcons.MyLocation,
                            contentDescription = "定位当前位置",
                            tint = if (state.isLocationEnabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = { onEvent(WeatherEvent.Refresh) },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // 已有数据时刷新 / 定位中的静默波浪进度条
                AnimatedVisibility(visible = state.isLocating || (state.isRefreshing && state.report != null)) {
                    LinearWavyProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("weather_linear_progress"),
                    )
                }

                when {
                    state.isLoading && state.report == null -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("weather_loading"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                CircularWavyProgressIndicator()
                                Text(
                                    text = stringResource(WRes.string.weather_loading),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    state.errorMessage != null && state.report == null -> {
                        WeatherErrorFallback(
                            message = state.errorMessage,
                            onRetry = { onEvent(WeatherEvent.Refresh) },
                        )
                    }

                    else -> {
                        val report = state.report ?: return@Column
                        WeatherReportList(
                            state = state,
                            report = report,
                            onEvent = onEvent,
                        )
                    }
                }
            }
        }
    }

    if (state.isCitySheetOpen) {
        CityPickerBottomSheet(
            query = state.citySearchQuery,
            hotCities = state.hotCities,
            filteredCities = state.filteredCities,
            geoResults = state.geoSearchResults,
            isGeoSearching = state.isGeoSearching,
            selectedCityId = state.selectedCityId,
            isLocating = state.isLocating,
            onQueryChange = { onEvent(WeatherEvent.UpdateCityQuery(it)) },
            onSelectCity = { onEvent(WeatherEvent.SelectCity(it)) },
            onSelectGeoPlace = { onEvent(WeatherEvent.SelectGeoPlace(it)) },
            onRequestLocation = { onEvent(WeatherEvent.RequestCurrentLocation) },
            onDismiss = { onEvent(WeatherEvent.DismissCitySheet) },
        )
    }
}

@Composable
private fun WeatherReportList(
    state: WeatherUiState,
    report: WeatherReportUi,
    onEvent: (WeatherEvent) -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("weather_content"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (report.alerts.isNotEmpty()) {
            item(key = "weather_alerts") {
                WeatherAlertBanner(
                    alerts = report.alerts,
                    expandedIndices = state.expandedAlertIndices,
                    onToggleExpand = { onEvent(WeatherEvent.ToggleAlertExpand(it)) },
                    modifier = Modifier.testTag("weather_alert_section"),
                )
            }
        }

        item(key = "current_hero") {
            WeatherTopHeroSection(
                location = state.location,
                current = report.current,
                locateMode = state.locateMode,
                isLocationEnabled = state.isLocationEnabled,
                isLocating = state.isLocating,
                onOpenCitySheet = { onEvent(WeatherEvent.OpenCitySheet) },
                onCycleLocateMode = { onEvent(WeatherEvent.CycleLocateMode) },
                modifier = Modifier.testTag("weather_hero_card"),
                cacheBadgeText = state.cacheUpdatedAtLabel,
                isOfflineCache = state.isOfflineCache,
            )
        }

        state.syncableCity?.let { city ->
            item(key = "sync_city") {
                FilledTonalButton(
                    onClick = { onEvent(WeatherEvent.SyncCityToBus(city)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("weather_sync_city"),
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Text(
                        text = "设为公交查询城市 · ${city.name}",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        report.minutely?.let { minutely ->
            item(key = "minutely_rain") {
                MinutelyRainCard(minutely = minutely)
            }
        }

        if (report.threeDay.isNotEmpty()) {
            item(key = "three_day") {
                ThreeDayComparisonCard(days = report.threeDay)
            }
        }

        if (report.hourly.isNotEmpty()) {
            item(key = "hourly_forecast") {
                HourlyForecastTimeline(
                    description = report.hourlyDescription,
                    hourly = report.hourly,
                    isExpanded = state.isHourlyExpanded,
                    onToggleExpand = { onEvent(WeatherEvent.ToggleHourlyExpand) },
                    modifier = Modifier.testTag("weather_hourly_card"),
                )
            }
        }

        if (report.daily.isNotEmpty()) {
            item(key = "daily_forecast") {
                DailyForecastSection(
                    daily = report.daily,
                    isExpanded = state.isDailyExpanded,
                    onToggleExpand = { onEvent(WeatherEvent.ToggleDailyExpand) },
                    modifier = Modifier.testTag("weather_daily_card"),
                    selectedDateKey = state.selectedLifeDate,
                    onSelectDate = { onEvent(WeatherEvent.SelectLifeDate(it)) },
                )
            }
        }

        item(key = "life_and_traffic") {
            LifeAndTrafficGrid(
                life = report.life,
                expandedFields = state.expandedLifeFields,
                onToggleExpand = { onEvent(WeatherEvent.ToggleLifeIndexExpand(it)) },
                limitState = state.vehicleLimitState,
                onRetryVehicleLimit = { onEvent(WeatherEvent.RetryVehicleLimit) },
                showLifeCard = report.lifeDays.isNotEmpty(),
            )
        }

        item(key = "footer") {
            Text(
                text = "数据来自彩云天气 · 已做 30 分钟本地缓存",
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
private fun WeatherErrorFallback(
    message: String,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp)
            .testTag("weather_error"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "天气数据加载失败",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(20.dp))
        FilledTonalButton(
            onClick = onRetry,
            modifier = Modifier.testTag("weather_retry"),
        ) {
            Text(text = stringResource(WRes.string.weather_retry))
        }
    }
}

@Composable
private fun CityPickerBottomSheet(
    query: String,
    hotCities: ImmutableList<WeatherCity>,
    filteredCities: ImmutableList<WeatherCity>,
    geoResults: ImmutableList<GeoPlace>,
    isGeoSearching: Boolean,
    selectedCityId: String?,
    isLocating: Boolean,
    onQueryChange: (String) -> Unit,
    onSelectCity: (WeatherCity) -> Unit,
    onSelectGeoPlace: (GeoPlace) -> Unit,
    onRequestLocation: () -> Unit,
    onDismiss: () -> Unit,
) {
    val animationsEnabled = LocalAnimationEnabled.current
    val sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag("weather_city_sheet"),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .animateContentSize(
                    animationSpec = if (animationsEnabled) {
                        MaterialTheme.motionScheme.defaultSpatialSpec()
                    } else {
                        snap()
                    },
                ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(WRes.string.weather_city_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                FilledTonalButton(
                    onClick = onRequestLocation,
                    enabled = !isLocating,
                    modifier = Modifier.testTag("weather_city_use_location"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    if (isLocating) {
                        CircularWavyProgressIndicator(modifier = Modifier.size(16.dp))
                    } else {
                        Icon(
                            imageVector = TrackrIcons.MyLocation,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            if (isLocating) WRes.string.weather_city_locating else WRes.string.weather_city_use_location,
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // 搜索框：M3 1.5+ TextFieldState API，与外部 query 状态双向同步（snapshotFlow 下一帧派发）
            val queryState = rememberTextFieldState(initialText = query)
            val latestQuery by rememberUpdatedState(query)
            LaunchedEffect(query) {
                if (queryState.text.toString() != query) {
                    queryState.setTextAndPlaceCursorAtEnd(query)
                }
            }
            LaunchedEffect(queryState) {
                snapshotFlow { queryState.text.toString() }.collect { current ->
                    if (current != latestQuery) onQueryChange(current)
                }
            }
            OutlinedTextField(
                state = queryState,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("weather_city_search"),
                lineLimits = TextFieldLineLimits.SingleLine,
                shape = RoundedCornerShape(16.dp),
                placeholder = {
                    Text(
                        text = "搜索城市名、省份或拼音",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = TrackrIcons.Search,
                        contentDescription = stringResource(WRes.string.weather_city_search_label),
                    )
                },
                trailingIcon = {
                    if (queryState.text.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(
                                imageVector = TrackrIcons.Close,
                                contentDescription = "清空",
                            )
                        }
                    }
                },
            )
            if (query.isBlank() && hotCities.isNotEmpty()) {
                Text(
                    text = "热门城市",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    hotCities.forEach { city ->
                        FilterChip(
                            selected = city.id == selectedCityId,
                            onClick = { onSelectCity(city) },
                            label = { Text(city.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.testTag("weather_hot_city_${city.id}"),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                        )
                    }
                }
            }
            if (filteredCities.isEmpty()) {
                when {
                    isGeoSearching -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(120.dp)
                                .testTag("weather_geo_searching"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularWavyProgressIndicator(modifier = Modifier.size(24.dp))
                                Text(
                                    text = "正在搜索候选区县…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    geoResults.isNotEmpty() -> {
                        Text(
                            text = "候选区县（在线）",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("weather_geo_results"),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            geoResults.forEachIndexed { index, place ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onSelectGeoPlace(place) }
                                        .padding(horizontal = 12.dp, vertical = 12.dp)
                                        .testTag("weather_geo_row_$index"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = TrackrIcons.LocationOn,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = place.name,
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (place.address.isNotBlank() && place.address != place.name) {
                                            Text(
                                                text = place.address,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                                if (index < geoResults.lastIndex) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                                    )
                                }
                            }
                        }
                    }

                    else -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(120.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(WRes.string.weather_city_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(
                        items = filteredCities,
                        key = { it.id },
                    ) { city ->
                        val isSelected = city.id == selectedCityId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelectCity(city) }
                                .padding(horizontal = 12.dp, vertical = 12.dp)
                                .testTag("weather_city_row_${city.id}"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = city.name,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = city.province,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                        )
                    }
                }
            }
        }
    }
}
