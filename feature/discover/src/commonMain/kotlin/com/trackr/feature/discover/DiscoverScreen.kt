@file:OptIn(ExperimentalMaterial3Api::class)

package com.trackr.feature.discover

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import com.trackr.core.designsystem.theme.adaptiveImageShape
import com.trackr.core.designsystem.resources.Res as DsRes
import com.trackr.core.designsystem.resources.ic_chevron_right
import com.trackr.core.designsystem.resources.ic_download
import com.trackr.core.designsystem.resources.ic_my_location
import com.trackr.core.designsystem.resources.ic_location_on
import com.trackr.core.designsystem.resources.ic_search
import com.trackr.core.designsystem.resources.ic_sunrise
import com.trackr.core.designsystem.resources.ic_sunset
import com.trackr.core.designsystem.resources.ic_weather_sunny
import com.trackr.core.model.DiscoverAirItem
import com.trackr.core.model.DiscoverContentItem
import com.trackr.core.model.DiscoverFeed
import com.trackr.core.model.DiscoverHotItem
import com.trackr.core.model.DiscoverMemeItem
import com.trackr.core.model.DiscoverRecruitItem
import com.trackr.core.model.DiscoverWeather
import com.trackr.core.model.DiscoverWeatherHour
import com.trackr.core.model.DiscoverWeiboItem
import com.trackr.core.network.weather.WeatherCity
import com.trackr.ui.animation.LocalAnimationEnabled
import com.trackr.ui.bottombar.LocalBottomBarHeight
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.vectorResource
import com.trackr.feature.discover.resources.Res as DiscoverRes
import com.trackr.feature.discover.resources.discover_hotspot_bg

/** 官方发现页（公交漫步 H5）的固定品牌色：Hotspot 卡片上的红 H 与蓝色「本地热点」标签 */
private val HotspotRed = Color(0xFFFF6C60)
private val HotspotInk = Color(0xFF111111)
private val HotspotBlue = Color(0xFF006EFA)

/** 信息流卡片统一外圆角 24dp；内边距 16dp → 内层图片 / 容器同心 8dp（红线 8） */
private val FeedCardShape = RoundedCornerShape(24.dp)
private val FeedInnerShape = RoundedCornerShape(8.dp)

private const val SECTION_PREVIEW_COUNT = 5

/**
 * 原生「发现」页：对齐官方「公交漫步」H5 的模块顺序与「有数据才显示」的规则。
 *
 * 模块：Hotspot 今日XX 卡片 →（段子型城市的标题）→ 今日气温 → 正在发生（本地热点）→
 * 发现身边好玩（按 tag 归类）→ 本地招聘 → 特价机票 → 快乐速递（段子）→ 微博热搜 → 免责声明。
 * 所有失败/空/不支持状态都在本页内处理，不依赖也不影响 WeatherViewModel。
 */
@Composable
fun DiscoverScreen(
    state: DiscoverUiState,
    onEvent: (DiscoverEvent) -> Unit,
    onOpenWeather: (WeatherCity) -> Unit,
    onOpenLink: (String) -> Unit,
    onOpenDataSource: () -> Unit = {},
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    imageContent: @Composable (url: String, description: String, modifier: Modifier) -> Unit =
        { url, description, imageModifier -> DiscoverRemoteImage(url, description, imageModifier) },
) {
    val bottomBarHeight = LocalBottomBarHeight.current
    Scaffold(
        modifier = modifier.testTag("discover_root"),
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("发现", fontWeight = FontWeight.Bold)
                        state.city?.let {
                            Text(
                                text = "${it.name} · ${it.province}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    TextButton(
                        onClick = { onEvent(DiscoverEvent.Refresh) },
                        enabled = state.city != null && !state.isRefreshing,
                        modifier = Modifier.testTag("discover_refresh")
                    ) {
                        if (state.isRefreshing) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(if (state.isRefreshing) "刷新中" else "刷新")
                    }
                    IconButton(
                        onClick = { onEvent(DiscoverEvent.UseDeviceLocation) },
                        enabled = !state.isLocating && state.city?.id != null || state.feed is DiscoverFeedUiState.UnsupportedCity,
                        modifier = Modifier.testTag("discover_locate")
                    ) {
                        Icon(vectorResource(DsRes.drawable.ic_my_location), contentDescription = "使用我的位置")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { innerPadding ->
        val animationsEnabled = LocalAnimationEnabled.current
        val contentModifier = Modifier
            .fillMaxSize()
            .padding(
                start = innerPadding.calculateStartPadding(androidx.compose.ui.platform.LocalLayoutDirection.current),
                end = innerPadding.calculateEndPadding(androidx.compose.ui.platform.LocalLayoutDirection.current),
                top = innerPadding.calculateTopPadding(),
            )
        val contentStateModifier = Modifier
            .fillMaxSize()
            .padding(bottom = bottomBarHeight)
        // 加载 / 空态 / 错误 / 隐私门控 / 内容之间统一淡入并轻微上移；关闭动画时瞬时切换
        AnimatedContent(
            targetState = state.feed,
            contentKey = { it::class },
            transitionSpec = {
                if (animationsEnabled) {
                    (fadeIn(tween(220, easing = FastOutSlowInEasing)) +
                        slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it / 12 }) togetherWith
                        fadeOut(tween(140, easing = FastOutSlowInEasing))
                } else {
                    EnterTransition.None togetherWith ExitTransition.None
                }
            },
            modifier = contentModifier,
            label = "discover_feed_state"
        ) { feed ->
            when (feed) {
                DiscoverFeedUiState.Loading -> DiscoverLoading(
                    locating = state.isLocating,
                    modifier = contentStateModifier
                )

                is DiscoverFeedUiState.UnsupportedCity -> DiscoverUnsupported(
                    message = feed.message,
                    onPickCity = { onEvent(DiscoverEvent.OpenCityPicker) },
                    modifier = contentStateModifier
                )

                is DiscoverFeedUiState.NotConfigured -> DiscoverNotConfigured(
                    message = feed.message,
                    onOpenDataSource = onOpenDataSource,
                    modifier = contentStateModifier
                )

                DiscoverFeedUiState.Empty -> DiscoverEmpty(
                    onRetry = { onEvent(DiscoverEvent.Retry) },
                    modifier = contentStateModifier
                )

                is DiscoverFeedUiState.Error -> DiscoverError(
                    message = feed.message,
                    onRetry = { onEvent(DiscoverEvent.Retry) },
                    modifier = contentStateModifier
                )

                is DiscoverFeedUiState.Content -> PullToRefreshBox(
                    isRefreshing = state.isRefreshing,
                    onRefresh = { onEvent(DiscoverEvent.Refresh) },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    DiscoverFeedContent(
                        feed = feed.feed,
                        city = state.city,
                        selectedFilter = state.selectedFilter,
                        likedMemeIds = state.likedMemeIds,
                        onOpenWeather = onOpenWeather,
                        onOpenLink = onOpenLink,
                        onSelectFilter = { onEvent(DiscoverEvent.SelectFilter(it)) },
                        onCopyText = { text, label -> onEvent(DiscoverEvent.CopyText(text, label)) },
                        onToggleMemeLike = { key -> onEvent(DiscoverEvent.ToggleMemeLike(key)) },
                        imageContent = imageContent,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }

    if (state.isCityPickerOpen) {
        DiscoverCityPickerSheet(
            state = state,
            onEvent = onEvent,
        )
    }
}

@Composable
private fun DiscoverLoading(locating: Boolean, modifier: Modifier) {
    Box(modifier.fillMaxSize().testTag("discover_loading"), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(14.dp))
            Text(
                text = if (locating) "正在定位并匹配城市…" else "正在加载发现内容…",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DiscoverUnsupported(message: String, onPickCity: () -> Unit, modifier: Modifier) {
    Box(modifier.fillMaxSize().padding(24.dp).testTag("discover_unsupported"), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                Box(Modifier.size(80.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        vectorResource(DsRes.drawable.ic_location_on),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(38.dp)
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            Text("暂时找不到这座城市的发现内容", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(20.dp))
            Button(onClick = onPickCity, modifier = Modifier.testTag("discover_pick_city")) {
                Text("选择具体城市")
            }
        }
    }
}

@Composable
private fun DiscoverNotConfigured(message: String, onOpenDataSource: () -> Unit, modifier: Modifier) {
    Box(modifier.fillMaxSize().padding(24.dp).testTag("discover_not_configured"), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                Box(Modifier.size(80.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        vectorResource(DsRes.drawable.ic_download),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(38.dp)
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            Text("规则扩展功能", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(20.dp))
            Button(onClick = onOpenDataSource, modifier = Modifier.testTag("discover_open_data_source")) {
                Text("前往配置数据源")
            }
        }
    }
}

@Composable
private fun DiscoverEmpty(onRetry: () -> Unit, modifier: Modifier) {
    Box(modifier.fillMaxSize().padding(24.dp).testTag("discover_empty"), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
            ) {
                Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                    Icon(vectorResource(DsRes.drawable.ic_location_on), null, modifier = Modifier.size(34.dp))
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "暂时没有发现内容",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "稍后再来看看，或重新加载一次",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = onRetry, modifier = Modifier.testTag("discover_empty_retry")) { Text("重新加载") }
        }
    }
}

@Composable
private fun DiscoverError(message: String, onRetry: () -> Unit, modifier: Modifier) {
    Box(modifier.fillMaxSize().padding(24.dp).testTag("discover_error"), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("发现内容加载失败", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            Spacer(Modifier.height(18.dp))
            Button(onClick = onRetry, modifier = Modifier.testTag("discover_retry")) { Text("重试") }
        }
    }
}

@Composable
private fun DiscoverFeedContent(
    feed: DiscoverFeed,
    city: WeatherCity?,
    selectedFilter: DiscoverModuleFilter,
    likedMemeIds: Set<String>,
    onOpenWeather: (WeatherCity) -> Unit,
    onOpenLink: (String) -> Unit,
    onSelectFilter: (DiscoverModuleFilter) -> Unit,
    onCopyText: (text: String, label: String) -> Unit,
    onToggleMemeLike: (String) -> Unit,
    imageContent: @Composable (String, String, Modifier) -> Unit,
    modifier: Modifier,
) {
    val contentGroups = remember(feed.contents) { groupContentsByCategory(feed.contents) }
    val filters = remember(feed) { availableModuleFilters(feed) }
    val showHotspot = selectedFilter == DiscoverModuleFilter.ALL || selectedFilter == DiscoverModuleFilter.HOTSPOT
    val showShow = selectedFilter == DiscoverModuleFilter.ALL || selectedFilter == DiscoverModuleFilter.SHOW
    val showFlight = selectedFilter == DiscoverModuleFilter.ALL || selectedFilter == DiscoverModuleFilter.FLIGHT
    val showRecruit = selectedFilter == DiscoverModuleFilter.ALL || selectedFilter == DiscoverModuleFilter.RECRUIT
    val showStroll = selectedFilter == DiscoverModuleFilter.ALL || selectedFilter == DiscoverModuleFilter.STROLL
    val stateKey = feed.cityName.ifBlank { city?.name.orEmpty() } + "|" + feed.dt + "|" + feed.memes.firstOrNull()?.title.orEmpty()
    var hotsExpanded by rememberSaveable(stateKey) { mutableStateOf(false) }
    var contentsExpanded by rememberSaveable(stateKey) { mutableStateOf(false) }
    var selectedGroupIndex by rememberSaveable(stateKey) { mutableStateOf(0) }
    val activeGroupIndex = selectedGroupIndex.coerceIn(0, (contentGroups.size - 1).coerceAtLeast(0))
    val activeGroup = contentGroups.getOrNull(activeGroupIndex)
    val update = remember(feed.dt) { updateLabel(feed.dt) }
    val animationsEnabled = LocalAnimationEnabled.current

    LazyColumn(
        modifier = modifier.testTag("discover_content"),
        contentPadding = PaddingValues(top = 8.dp, bottom = LocalBottomBarHeight.current + 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 多模块城市才展示筛选胶囊：仅列出该城市实际下发的非空模块，缺模块不显示占位
        if (filters.isNotEmpty()) {
            item(key = "module_filters") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                        .testTag("discover_filter_bar"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    filters.forEach { filter ->
                        FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { onSelectFilter(filter) },
                            label = { Text(filter.label, style = MaterialTheme.typography.labelLarge) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                            modifier = Modifier.testTag("discover_filter_${filter.name}")
                        )
                    }
                }
            }
        }

        // 顶部 Hotspot 卡片：官方所有「本地热点」城市共用同一张背景图，只把 cityName 拼进文案。
        // 段子型城市（cityName 为空，如上海/杭州一类返回结构）没有这张卡片，只显示标题。
        if (showHotspot && feed.showsHotspotCard) {
            item(key = "hotspot") {
                DiscoverHotspotHeader(
                    cityName = feed.cityName.ifBlank { city?.name.orEmpty() },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
            }
        }
        if (showHotspot && !feed.showsHotspotCard && feed.title.isNotBlank()) {
            item(key = "headline") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).testTag("discover_headline")) {
                    Text(
                        text = memeHeadline(feed.title),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    if (feed.dt.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = feed.dt,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        if (showHotspot && feed.hasWeather) {
            item(key = "weather") {
                DiscoverWeatherCard(
                    weather = feed.weather,
                    onClick = { city?.let(onOpenWeather) },
                    enabled = city != null,
                    imageContent = imageContent,
                    modifier = Modifier.padding(horizontal = 16.dp).testTag("discover_weather_card")
                )
            }
        }

        // 「正在发生」：本地热点前 5 条 + 展开更多（官方 hots 超过 5 条才显示展开）
        if (showHotspot && feed.hots.isNotEmpty()) {
            item(key = "hots_header") {
                DiscoverSectionHeader(
                    title = "正在发生",
                    trailing = update,
                    newBadge = true,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            val visible = if (hotsExpanded) feed.hots else feed.hots.take(SECTION_PREVIEW_COUNT)
            itemsIndexed(visible, key = { index, item -> "hot_${index}_${item.title}" }) { index, item ->
                DiscoverHotRow(
                    item = item,
                    onOpenLink = onOpenLink,
                    modifier = Modifier
                        .then(if (animationsEnabled) Modifier.animateItem() else Modifier)
                        .padding(horizontal = 16.dp)
                        .testTag("discover_hot_item_$index")
                )
            }
            if (feed.hots.size > SECTION_PREVIEW_COUNT) {
                item(key = "hots_expand") {
                    DiscoverExpandToggle(
                        expanded = hotsExpanded,
                        onClick = { hotsExpanded = !hotsExpanded },
                        modifier = Modifier.testTag("discover_hots_expand")
                    )
                }
            }
        }

        // 「发现身边好玩」：各城市 contents 的 tag 取值不同（沉浸剧场 / 戏曲艺术 / 相声…），按官方规则归类
        if (showShow && activeGroup != null) {
            item(key = "contents_header") {
                DiscoverSectionHeader(
                    title = "发现身边好玩",
                    trailing = "共 ${feed.contents.size} 个",
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            if (contentGroups.size > 1) {
                item(key = "contents_tabs") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        contentGroups.forEachIndexed { index, group ->
                            val selected = index == activeGroupIndex
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    selectedGroupIndex = index
                                    contentsExpanded = false
                                },
                                label = {
                                    Text(
                                        text = "${group.category} ${group.items.size}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                                modifier = Modifier.testTag("discover_content_tab_${group.category}")
                            )
                        }
                    }
                }
            }
            val visibleContents = if (contentsExpanded) activeGroup.items else activeGroup.items.take(SECTION_PREVIEW_COUNT)
            itemsIndexed(
                visibleContents,
                key = { index, item -> "content_${activeGroup.category}_${index}_${item.title}" }
            ) { index, item ->
                DiscoverContentRow(
                    item = item,
                    onOpenLink = onOpenLink,
                    onCopyRoute = { onCopyText(it, "公交乘车指引") },
                    imageContent = imageContent,
                    modifier = Modifier
                        .then(if (animationsEnabled) Modifier.animateItem() else Modifier)
                        .padding(horizontal = 16.dp)
                        .testTag("discover_content_item_$index")
                )
            }
            if (activeGroup.items.size > SECTION_PREVIEW_COUNT) {
                item(key = "contents_expand") {
                    DiscoverExpandToggle(
                        expanded = contentsExpanded,
                        onClick = { contentsExpanded = !contentsExpanded },
                        modifier = Modifier.testTag("discover_contents_expand")
                    )
                }
            }
        }

        if (showRecruit && feed.recruits.isNotEmpty()) {
            item(key = "recruits_header") {
                DiscoverSectionHeader(
                    title = "本地招聘",
                    trailing = "${feed.recruits.size} 个岗位",
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            itemsIndexed(feed.recruits, key = { index, item -> "recruit_${index}_${item.unitName}" }) { index, item ->
                DiscoverRecruitRow(
                    item = item,
                    onOpenLink = onOpenLink,
                    modifier = Modifier.padding(horizontal = 16.dp).testTag("discover_recruit_item_$index")
                )
            }
        }

        if (showFlight && feed.airs.isNotEmpty()) {
            item(key = "airs_header") {
                DiscoverSectionHeader(
                    title = "特价机票",
                    trailing = "${feed.airs.size} 班",
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            itemsIndexed(feed.airs, key = { index, item -> "air_${index}_${item.departure}_${item.destination}" }) { index, item ->
                DiscoverAirRow(
                    item = item,
                    onOpenLink = onOpenLink,
                    modifier = Modifier.padding(horizontal = 16.dp).testTag("discover_air_item_$index")
                )
            }
        }

        if (showStroll && feed.memes.isNotEmpty()) {
            item(key = "memes_header") {
                DiscoverSectionHeader(
                    title = "快乐速递",
                    trailing = "${feed.memes.size} 条",
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            itemsIndexed(feed.memes, key = { index, item -> "meme_${index}_${item.title}" }) { index, item ->
                val memeKey = memeLikeKey(index, item)
                DiscoverMemeRow(
                    item = item,
                    liked = memeKey in likedMemeIds,
                    onToggleLike = { onToggleMemeLike(memeKey) },
                    onCopy = { onCopyText(item.memeContent, "段子内容") },
                    onOpenLink = onOpenLink,
                    imageContent = imageContent,
                    modifier = Modifier.padding(horizontal = 16.dp).testTag("discover_meme_item_$index")
                )
            }
        }

        if (showHotspot && feed.wbs.isNotEmpty()) {
            item(key = "weibo_header") {
                DiscoverSectionHeader(
                    title = "微博热搜",
                    trailing = "${feed.wbs.size} 条",
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            item(key = "weibo_card") {
                DiscoverWeiboBoard(items = feed.wbs, onOpenLink = onOpenLink, modifier = Modifier.padding(horizontal = 16.dp))
            }
        }

        item(key = "disclaimer") {
            Text(
                text = "免责声明：本内容整合自互联网媒体，不代表数据来源官方发布信息",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp).testTag("discover_disclaimer")
            )
        }
    }
}

/**
 * 顶部「Hotspot 今日XX」卡片。
 * 官方实现：`Home-e37cdc66.js` 里 `"今日"+cityName` 与 `一觉醒来「{cityName}」发生了啥`，
 * 背景固定是 `Home-f5757e75.css` 的 `.section{background-image:url(./bg-78e6defd.png)}`（全城市同一张图）。
 */
@Composable
private fun DiscoverHotspotHeader(cityName: String, modifier: Modifier = Modifier) {
    val titleStyle = if (cityName.length > 4) {
        MaterialTheme.typography.displaySmall
    } else {
        MaterialTheme.typography.displayMedium
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(160.dp)
            .clip(adaptiveImageShape())
            .testTag("discover_hotspot_card")
    ) {
        Image(
            painter = painterResource(DiscoverRes.drawable.discover_hotspot_bg),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize()
        )
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 18.dp, start = 12.dp, end = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("H", color = HotspotRed, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("otspot", color = HotspotInk, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                }
                Spacer(Modifier.width(12.dp))
                Box(Modifier.width(1.5.dp).height(14.dp).background(HotspotInk))
                Spacer(Modifier.width(12.dp))
                Surface(shape = RoundedCornerShape(4.dp), color = HotspotBlue) {
                    Text(
                        text = "本地热点",
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = "今日$cityName",
                color = HotspotInk,
                style = titleStyle,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("discover_hotspot_title")
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "一觉醒来",
                    color = HotspotInk,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                Text(
                    text = "「$cityName」",
                    color = HotspotBlue,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Text(
                    text = "发生了啥",
                    color = HotspotInk,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun DiscoverSectionHeader(
    title: String,
    trailing: String = "",
    modifier: Modifier = Modifier,
    newBadge: Boolean = false,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (newBadge) {
            Surface(shape = FeedInnerShape, color = MaterialTheme.colorScheme.primary) {
                Text(
                    text = "NEW",
                    color = MaterialTheme.colorScheme.onPrimary,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                )
            }
            Spacer(Modifier.width(8.dp))
        }
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (trailing.isNotBlank()) {
            Text(trailing, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DiscoverExpandToggle(expanded: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val animationsEnabled = LocalAnimationEnabled.current
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        TextButton(onClick = onClick) {
            AnimatedContent(
                targetState = expanded,
                transitionSpec = {
                    if (animationsEnabled) {
                        (fadeIn(tween(180, easing = FastOutSlowInEasing)) +
                            slideInVertically(tween(180, easing = FastOutSlowInEasing)) { it / 3 }) togetherWith
                            (fadeOut(tween(120, easing = FastOutSlowInEasing)) +
                                slideOutVertically(tween(120, easing = FastOutSlowInEasing)) { -it / 3 })
                    } else {
                        EnterTransition.None togetherWith ExitTransition.None
                    }
                },
                label = "discover_expand_label"
            ) { isExpanded ->
                Text(if (isExpanded) "收起" else "展开更多", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun DiscoverWeatherCard(
    weather: DiscoverWeather,
    onClick: () -> Unit,
    enabled: Boolean,
    imageContent: @Composable (String, String, Modifier) -> Unit,
    modifier: Modifier = Modifier
) {
    val range = if (weather.tempLow.isNotBlank() && weather.tempHigh.isNotBlank()) {
        "${weather.tempLow}°-${weather.tempHigh}°"
    } else {
        ""
    }
    val rise = clockOf(weather.sunRise)
    val set = clockOf(weather.sunSet)
    Card(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth(),
        shape = FeedCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    vectorResource(DsRes.drawable.ic_weather_sunny),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("今日气温", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                if (range.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Text(range, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.weight(1f))
                if (rise != "--:--" || set != "--:--") {
                    Icon(
                        vectorResource(DsRes.drawable.ic_sunrise),
                        contentDescription = "日出",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = rise,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        vectorResource(DsRes.drawable.ic_sunset),
                        contentDescription = "日落",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = set,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (weather.hourlyList.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    weather.hourlyList.take(12).forEach { hour ->
                        DiscoverHour(hour, imageContent)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "查看天气详情",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Icon(
                    vectorResource(DsRes.drawable.ic_chevron_right),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun DiscoverHour(hour: DiscoverWeatherHour, imageContent: @Composable (String, String, Modifier) -> Unit) {
    val time = hour.predictHour.takeIf { it.isNotBlank() }?.let { if (it.endsWith("点")) it else "${it}点" } ?: "--"
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(time, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        if (hour.conditionIcon.isNotBlank()) {
            imageContent(
                hour.conditionIcon,
                hour.condition.ifBlank { "天气图标" },
                Modifier.size(28.dp).clip(FeedInnerShape)
            )
            // 图标本身没有可读文案时仍保留天气状况的无障碍说明
            Text(
                text = hour.condition.take(2).ifBlank { "—" },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Text(hour.condition.take(2).ifBlank { "—" }, style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = "${hour.temp.takeIf { it.isNotBlank() }?.trimEnd('°') ?: "--"}°",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/** 「正在发生」条目：官方 H5 只展示纯文本 `【标题】 描述` */
@Composable
private fun DiscoverHotRow(
    item: DiscoverHotItem,
    onOpenLink: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val safe = DiscoverLinkPolicy.safeHttpUrl(item.link)
    Card(
        onClick = { safe?.let(onOpenLink) },
        enabled = safe != null,
        modifier = modifier.fillMaxWidth(),
        shape = FeedCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)) {
                    append("【")
                    append(item.title.ifBlank { "未命名热点" })
                    append("】")
                }
                if (item.desc.isNotBlank()) {
                    append(" ")
                    append(item.desc)
                }
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 5,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)
        )
    }
}

@Composable
private fun DiscoverContentRow(
    item: DiscoverContentItem,
    onOpenLink: (String) -> Unit,
    onCopyRoute: (String) -> Unit,
    imageContent: @Composable (String, String, Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    val safe = DiscoverLinkPolicy.safeHttpUrl(item.link)
    Card(
        onClick = { safe?.let(onOpenLink) },
        enabled = safe != null,
        modifier = modifier.fillMaxWidth(),
        shape = FeedCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = item.title.ifBlank { "未命名活动" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.showDesc.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = item.showDesc,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    DiscoverInfoLine(label = "时间", value = item.showDate)
                    DiscoverInfoLine(label = "地点", value = item.address)
                    DiscoverInfoLine(label = "票价", value = item.price)
                }
                if (item.img.isNotBlank()) {
                    Spacer(Modifier.width(12.dp))
                    imageContent(
                        item.img,
                        item.title.ifBlank { "活动配图" },
                        Modifier.size(92.dp).clip(FeedInnerShape).testTag("discover_content_image")
                    )
                }
            }
            if (item.routeDesc.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = FeedInnerShape,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(shape = RoundedCornerShape(4.dp), color = MaterialTheme.colorScheme.primary) {
                            Text(
                                text = "公交",
                                color = MaterialTheme.colorScheme.onPrimary,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = item.routeDesc,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        androidx.compose.material3.AssistChip(
                            onClick = { onCopyRoute(item.routeDesc) },
                            label = { Text("复制", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.testTag("discover_copy_route")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoverInfoLine(label: String, value: String) {
    if (value.isBlank()) return
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.Top) {
        Text(
            text = "$label：",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun DiscoverRecruitRow(
    item: DiscoverRecruitItem,
    onOpenLink: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val safe = DiscoverLinkPolicy.safeHttpUrl(item.link)
    Card(
        onClick = { safe?.let(onOpenLink) },
        enabled = safe != null,
        modifier = modifier.fillMaxWidth(),
        shape = FeedCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.unitName.ifBlank { "招聘单位" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (item.dealLine.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "截止 ${item.dealLine}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "招聘${item.job}${item.num}人",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (item.address.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = item.address,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun DiscoverAirRow(
    item: DiscoverAirItem,
    onOpenLink: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val safe = DiscoverLinkPolicy.safeHttpUrl(item.link)
    Card(
        onClick = { safe?.let(onOpenLink) },
        enabled = safe != null,
        modifier = modifier.fillMaxWidth(),
        shape = FeedCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(item.departure.ifBlank { "--" }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text("  →  ", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    Text(item.destination.ifBlank { "--" }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
                if (item.departureDate.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = prettyAirDate(item.departureDate),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = "¥ ${item.price.ifBlank { "--" }}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
private fun DiscoverMemeRow(
    item: DiscoverMemeItem,
    liked: Boolean,
    onToggleLike: () -> Unit,
    onCopy: () -> Unit,
    onOpenLink: (String) -> Unit,
    imageContent: @Composable (String, String, Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    val safe = DiscoverLinkPolicy.safeHttpUrl(item.link)
    val animationsEnabled = LocalAnimationEnabled.current
    val colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    val content: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = item.title.ifBlank { "段子" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (item.memeContent.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = item.memeContent,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 5,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (item.img.isNotBlank()) {
                    Spacer(Modifier.width(12.dp))
                    imageContent(
                        item.img,
                        item.title.ifBlank { "段子配图" },
                        Modifier.size(84.dp).clip(FeedInnerShape)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onCopy,
                    enabled = item.memeContent.isNotBlank(),
                    modifier = Modifier.testTag("discover_meme_copy")
                ) {
                    Text("复制", style = MaterialTheme.typography.labelMedium)
                }
                TextButton(
                    onClick = onToggleLike,
                    modifier = Modifier.testTag("discover_meme_like")
                ) {
                    AnimatedContent(
                        targetState = liked,
                        transitionSpec = {
                            if (animationsEnabled) {
                                (fadeIn(tween(180, easing = FastOutSlowInEasing)) +
                                    slideInVertically(tween(180, easing = FastOutSlowInEasing)) { it / 3 }) togetherWith
                                    (fadeOut(tween(120, easing = FastOutSlowInEasing)) +
                                        slideOutVertically(tween(120, easing = FastOutSlowInEasing)) { -it / 3 })
                            } else {
                                EnterTransition.None togetherWith ExitTransition.None
                            }
                        },
                        label = "discover_meme_like_label"
                    ) { isLiked ->
                        Text(
                            text = if (isLiked) "已赞" else "点赞",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isLiked) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isLiked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
    if (safe != null) {
        Card(
            onClick = { onOpenLink(safe) },
            modifier = modifier.fillMaxWidth(),
            shape = FeedCardShape,
            colors = colors
        ) { content() }
    } else {
        Card(
            modifier = modifier.fillMaxWidth(),
            shape = FeedCardShape,
            colors = colors
        ) { content() }
    }
}

@Composable
internal fun DiscoverRemoteImage(url: String, description: String, modifier: Modifier = Modifier) {
    SubcomposeAsyncImage(
        model = url,
        contentDescription = description,
        contentScale = ContentScale.Crop,
        modifier = modifier,
        loading = {
            Box(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            }
        },
        error = { DiscoverImagePlaceholder(description, Modifier.fillMaxSize()) }
    )
}

@Composable
private fun DiscoverImagePlaceholder(description: String, modifier: Modifier) {
    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            vectorResource(DsRes.drawable.ic_location_on),
            contentDescription = "$description 暂无图片",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(30.dp)
        )
    }
}

@Composable
private fun DiscoverTag(text: String, primary: Boolean = false) {
    Surface(
        shape = FeedInnerShape,
        color = if (primary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
        contentColor = if (primary) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
    }
}

@Composable
private fun DiscoverWeiboBoard(items: List<DiscoverWeiboItem>, onOpenLink: (String) -> Unit, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = FeedCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            items.forEachIndexed { index, item ->
                val safe = DiscoverLinkPolicy.safeHttpUrl(item.link)
                val rank = item.order.takeIf { it > 0 } ?: (index + 1)
                Row(
                    modifier = Modifier.fillMaxWidth().testTag("discover_weibo_item_$index"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { safe?.let(onOpenLink) },
                        enabled = safe != null,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = rank.toString(),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (rank <= 3) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(28.dp),
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = item.title.ifBlank { "未命名热搜" },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Start,
                            modifier = Modifier.weight(1f)
                        )
                        if (item.tag.isNotBlank()) {
                            Spacer(Modifier.width(8.dp))
                            DiscoverTag(item.tag.take(2))
                        }
                    }
                }
                if (index != items.lastIndex) {
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                }
            }
        }
    }
}

@Composable
private fun DiscoverCityPickerSheet(state: DiscoverUiState, onEvent: (DiscoverEvent) -> Unit) {
    val animationsEnabled = LocalAnimationEnabled.current
    val queryState = rememberTextFieldState(initialText = state.cityQuery)
    val latestQuery = rememberUpdatedState(state.cityQuery)
    LaunchedEffect(state.cityQuery) {
        if (queryState.text.toString() != state.cityQuery) {
            queryState.setTextAndPlaceCursorAtEnd(state.cityQuery)
        }
    }
    LaunchedEffect(queryState) {
        snapshotFlow { queryState.text.toString() }.collect { text ->
            if (text != latestQuery.value) {
                onEvent(DiscoverEvent.CityQueryChanged(text))
            }
        }
    }
    ModalBottomSheet(
        onDismissRequest = { onEvent(DiscoverEvent.DismissCityPicker) },
        modifier = Modifier.testTag("discover_city_picker")
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text("选择发现城市", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                state = queryState,
                modifier = Modifier.fillMaxWidth().testTag("discover_city_search"),
                placeholder = { Text("搜索城市名、省份或拼音") },
                leadingIcon = { Icon(vectorResource(DsRes.drawable.ic_search), contentDescription = null) },
                lineLimits = TextFieldLineLimits.SingleLine,
                shape = RoundedCornerShape(16.dp)
            )
            Spacer(Modifier.height(8.dp))
            AnimatedVisibility(
                visible = state.cityResults.isEmpty(),
                enter = if (animationsEnabled) fadeIn(tween(180, easing = FastOutSlowInEasing)) else EnterTransition.None,
                exit = if (animationsEnabled) fadeOut(tween(120, easing = FastOutSlowInEasing)) else ExitTransition.None
            ) {
                Text(
                    "没有找到匹配的城市",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 28.dp)
                )
            }
            if (state.cityResults.isNotEmpty()) {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                    items(state.cityResults, key = { it.id }) { city ->
                        Row(
                            modifier = Modifier.fillMaxWidth().testTag("discover_city_${city.id}")
                                .clip(RoundedCornerShape(14.dp))
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilledTonalButton(
                                onClick = { onEvent(DiscoverEvent.SelectCity(city.id)) },
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                                    Text(city.name, style = MaterialTheme.typography.bodyLarge, fontWeight = if (city.id == state.city?.id) FontWeight.Bold else FontWeight.Normal)
                                    Text(city.province, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.72f))
                                }
                                if (city.id == state.city?.id) {
                                    Text("当前", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 从 "2026-12-19 07:00:00" / "07:00" 取 HH:mm。 */
internal fun clockOf(raw: String): String {
    val text = raw.trim()
    if (text.isEmpty()) return "--:--"
    val time = text.substringAfterLast(' ', text).substringBefore(':').let { hour ->
        val minute = text.substringAfterLast(' ', text).substringAfter(':', "").take(2)
        if (minute.isNotBlank()) "${hour.padStart(2, '0')}:$minute" else text.take(5)
    }
    return time.takeIf { it.any(Char::isDigit) } ?: "--:--"
}

/** 完整时间只保留短日期 MM-dd HH:mm；已短格式原样返回。 */
internal fun String.prettyDateTime(): String {
    val text = trim()
    if (text.isEmpty()) return ""
    return text.substringAfter(' ', "").takeIf { it.isNotBlank() }?.let { time ->
        val date = text.substringBefore(' ').takeIf { it.length >= 10 }?.substring(5, 10) ?: text.substringBefore(' ')
        "$date ${
            time.take(5)
        }"
    } ?: text.take(16)
}
