package com.trackr.feature.bus.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button

import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import com.trackr.ui.bottombar.LocalBottomBarHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.trackr.ui.components.message.HostMessage
import com.trackr.ui.components.message.UserMessageHost
import com.trackr.core.designsystem.component.TrackrBottomSheet
import com.trackr.core.designsystem.resources.Res
import com.trackr.core.designsystem.resources.ic_arrow_drop_down
import com.trackr.core.designsystem.resources.ic_bell
import com.trackr.core.designsystem.resources.ic_chevron_right
import com.trackr.core.designsystem.resources.ic_directions_bus
import com.trackr.core.designsystem.resources.ic_metro
import com.trackr.core.designsystem.resources.ic_my_location
import com.trackr.core.designsystem.resources.ic_search
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.model.CityWeather
import com.trackr.core.model.TransitNotice
import com.trackr.feature.bus.citypicker.CityPickerBottomSheet
import com.trackr.feature.bus.resources.Res as BusRes
import com.trackr.feature.bus.resources.bus_home_notice_more
import com.trackr.feature.bus.resources.bus_home_notices_entry
import com.trackr.feature.bus.resources.bus_home_search_hint
import com.trackr.feature.bus.resources.bus_home_switch_city
import com.trackr.feature.bus.resources.bus_home_weather
import com.trackr.feature.bus.resources.bus_notice_sheet_title
import com.trackr.ui.components.transitcode.TransitCodeChooserSheet
import com.trackr.ui.components.transitcode.TransitCodeFab
import com.trackr.ui.components.transitcode.isTransitCodeLabelCollapsed
import com.trackr.ui.bottombar.LocalBottomBarCollapseOffset
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource

/** 测试用的 tag */
internal object BusHomeTags {
    const val LIST = "bus_home_list"
    const val CITY_TITLE = "bus_home_city"
    const val SEARCH = "bus_home_search"
    const val METRO_ENTRY = "bus_home_metro_entry"
    const val TRACKING_CARD = "bus_home_tracking"
    const val STOP_TRACKING = "bus_home_stop_tracking"
    const val EDIT_FAVORITES = "bus_home_edit_favorites"
    const val FAVORITES_CITY_FILTER_TRIGGER = "bus_home_fav_city_filter"
    const val FAVORITES_CITY_FILTER_ALL = "bus_home_fav_city_all"
    const val FAVORITES_CITY_FILTER_CURRENT = "bus_home_fav_city_current"
    const val FAVORITES_EXPAND_TOGGLE = "bus_home_fav_expand_toggle"
    const val CITY_LINES_EXPAND_TOGGLE = "bus_home_city_lines_expand_toggle"
    const val CITY_LINES_CACHE_NOTE = "bus_home_city_lines_cache_note"
    const val FAVORITES_SHOW_ALL_CITIES = "bus_home_fav_show_all_cities"
    const val NEARBY_HEADER = "bus_home_nearby_header"
    const val NOTICE_BANNER = "bus_home_notice_banner"
    const val NOTICE_SHEET = "bus_home_notice_sheet"
    const val NOTICE_ENTRY = "bus_home_notice_entry"
    fun favoriteRow(key: String) = "bus_home_fav_$key"
    fun noticeRow(key: String) = "bus_home_notice_row_$key"
    fun groupChip(id: String?) = "bus_home_group_${id ?: "all"}"

    /** 分组 chip 前的色点（分组设了颜色才有） */
    fun groupChipDot(id: String) = "bus_home_group_dot_$id"

    /** 卡片左边的分组色条，[cardTag] 是那张卡的 testTag */
    fun accentStripe(cardTag: String) = "${cardTag}_accent"
    fun nearbyStop(key: String) = "bus_home_nearby_$key"
}

/**
 * v3 公交首页（无状态）：顶栏城市名、搜索、追踪卡、收藏（车和路线一个列表 + 分组 chips）、附近 6 个站、
 * 本城线路（数据源支持时才有，默认折叠成 3 条），
 * 右下角「乘车码」悬浮按钮（往下滑缩小、往上滑展开）。下拉刷新。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BusHomeScreen(
    state: BusHomeUiState,
    onEvent: (BusHomeEvent) -> Unit,
    modifier: Modifier = Modifier,
    /** 城市选择器里的城市图标；null 时只显示文字（测试、无图标数据源） */
    loadCityLogo: (suspend (String) -> ByteArray?)? = null,
    /** 一次性 UI 副作用（城市切换提示等），由 [BusHomeRoute] 传入 ViewModel 的 sideEffects */
    sideEffects: Flow<BusSideEffect> = emptyFlow()
) {
    // 列表状态同时服务于「乘车码」胶囊：滚动中 / 离开顶部时收起成 48dp 图标，回顶部再展开
    val listState = rememberLazyListState()
    val fabVisible = state.showTransitCodeButton && !state.isCityPickerOpen
    val fabCollapsed by remember(listState) {
        derivedStateOf { isTransitCodeLabelCollapsed(listState) }
    }
    // 「本城线路」展开没有：纯界面状态，换城市后回到折叠
    var cityLinesExpanded by rememberSaveable(state.currentCity.cityId) { mutableStateOf(false) }
    // 底栏（页签）收起时，「乘车码」跟着一起往下走；底栏是根布局画的，这里只读它滑下去的距离
    val bottomBarCollapseOffset = LocalBottomBarCollapseOffset.current
    // 标题栏和「我的」页一样，用 Material3 原生的滚动折叠：往上滑退出，往下拉回来。
    // 注意它的 nestedScrollConnection 不能挂在 Scaffold 上，见下方 LazyColumn 的说明。
    val topBarScrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            BusHomeTopBar(
                cityName = state.currentCity.cityName,
                weather = state.cityWeather,
                onCityClick = { onEvent(BusHomeEvent.OpenCityPicker) },
                onNoticesClick = { onEvent(BusHomeEvent.OpenNoticeList) },
                scrollBehavior = topBarScrollBehavior
            )
        },
        floatingActionButton = {
            // 「我的」里关掉了就不显示（用 NFC 刷卡的人嫌它挡住列表最后几条）；
            // 城市选择弹层盖上来时也收起，避免与底部弹层叠影
            if (fabVisible) {
                TransitCodeFab(
                    onClick = { onEvent(BusHomeEvent.TransitCodeClicked) },
                    // 底栏（页签）盖在页面上面，按钮要让开它；底栏收起时再把它挪到系统导航栏上方
                    modifier = Modifier
                        .padding(bottom = LocalBottomBarHeight.current)
                        .offset { IntOffset(0, bottomBarCollapseOffset().roundToInt()) },
                    listState = listState
                )
            }
        },
        // 一次性消息：一条一条显示，显示完回报；城市切换提示走独立的高对比度 SnackbarHost，压在底栏上方
        snackbarHost = {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.BottomCenter
            ) {
                UserMessageHost(
                    message = state.userMessages.firstOrNull()?.let { HostMessage(key = it.id, text = it.text) },
                    onResult = { key, _ -> onEvent(BusHomeEvent.MessageShown(key as Long)) },
                    modifier = Modifier.padding(bottom = LocalBottomBarHeight.current)
                )
                BusSideEffectSnackbarHost(
                    sideEffects = sideEffects,
                    modifier = Modifier.padding(bottom = LocalBottomBarHeight.current)
                )
            }
        }
    ) { innerPadding ->
        val pullState = rememberPullToRefreshState()
        val layoutDirection = LocalLayoutDirection.current
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = { onEvent(BusHomeEvent.Refresh) },
            state = pullState,
            modifier = Modifier.fillMaxSize(),
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = pullState,
                    isRefreshing = state.isRefreshing,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = innerPadding.calculateTopPadding())
                )
            }
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    // 嵌套滚动按「子 → 父」分发。顶栏连接必须挂在 PullToRefreshBox 内侧、
                    // 列表外侧：下拉时先由 ExitUntilCollapsedScrollBehavior 消费余量展开顶栏，
                    // 顶栏完全展开后的剩余行程才交给 PullToRefreshBox 触发刷新，一次手势连贯完成。
                    // 若挂在 Scaffold 上（PullToRefreshBox 外侧），下拉余量会被下拉刷新在
                    // onPostScroll 阶段先消费掉，顶栏停在半展开状态，形成「断层 / 要拉好几次」。
                    .nestedScroll(topBarScrollBehavior.nestedScrollConnection)
                    .testTag(BusHomeTags.LIST),
                state = listState,
                contentPadding = PaddingValues(
                    start = innerPadding.calculateStartPadding(layoutDirection),
                    end = innerPadding.calculateEndPadding(layoutDirection),
                    top = innerPadding.calculateTopPadding() + TrackrTheme.dimens.spaceM,
                    // 留出底栏和悬浮按钮的高度，最后一个站不被挡住（按钮关掉了就不用留）
                    bottom = innerPadding.calculateBottomPadding() + LocalBottomBarHeight.current +
                        if (fabVisible) FAB_CLEARANCE else 0.dp
                ),
                verticalArrangement = Arrangement.spacedBy(TrackrTheme.dimens.spaceS)
            ) {
                if (!state.isSourceConfigured) {
                    item(key = "source_not_configured", contentType = "source_guide") {
                        SourceNotConfiguredCard(onOpenDataSource = { onEvent(BusHomeEvent.OpenDataSource) })
                    }
                    return@LazyColumn
                }
                // 同时追多项时一项一张卡（一起等的每条线也各一张），各自点进自己的线路页
                state.trackingCards.forEach { card ->
                    item(key = card.key, contentType = "tracking") {
                        TrackingCard(
                            card = card,
                            onOpen = { onEvent(BusHomeEvent.OpenLine(card.open)) },
                            onStop = { onEvent(BusHomeEvent.StopTracking(card.sessionId, card.watchLineId)) }
                        )
                    }
                }

                item(key = "search", contentType = "search") {
                    SearchEntry(onClick = { onEvent(BusHomeEvent.OpenSearch) })
                }

                item(key = "metro", contentType = "metro_entry") {
                    MetroEntryCard(onClick = { onEvent(BusHomeEvent.OpenMetro) })
                }

                if (state.notices.isNotEmpty()) {
                    item(key = "notices", contentType = "notices") {
                        NoticeBanner(
                            notice = state.notices.first(),
                            total = state.notices.size,
                            onClick = { onEvent(BusHomeEvent.OpenNotices) }
                        )
                    }
                }

                state.locationIssue?.let { issue ->
                    item(key = "location_hint", contentType = "location_hint") {
                        LocationHint(issue = issue, onEvent = onEvent)
                    }
                }

                favoritesSection(state = state, onEvent = onEvent)

                nearbySection(
                    state = state,
                    onEvent = onEvent,
                    fabVisible = fabVisible,
                    fabLabelCollapsed = fabCollapsed
                )

                cityLinesSection(
                    state = state,
                    expanded = cityLinesExpanded,
                    onToggleExpanded = { cityLinesExpanded = !cityLinesExpanded },
                    onEvent = onEvent
                )
            }
        }
    }

    if (state.isCityPickerOpen) {
        CityPickerBottomSheet(
            currentCity = state.currentCity,
            locatedCity = state.locatedCity,
            selectedProvince = state.selectedProvince,
            cities = state.cities,
            searchQuery = state.citySearchQuery,
            onSearchQueryChange = { onEvent(BusHomeEvent.CitySearchChanged(it)) },
            onSelectProvince = { onEvent(BusHomeEvent.ProvinceSelected(it)) },
            onSelectCity = { onEvent(BusHomeEvent.CitySelected(it)) },
            onRelocate = { onEvent(BusHomeEvent.RelocateCity) },
            onDismiss = { onEvent(BusHomeEvent.CloseCityPicker) },
            unreachableCityNames = state.unreachableCityNames,
            loadCityLogo = loadCityLogo,
            cacheNote = offlineCacheNote(state.citiesFreshness)
        )
    }

    if (state.isTransitCodeSheetOpen) {
        TransitCodeChooserSheet(
            onDismiss = { onEvent(BusHomeEvent.TransitCodeSheetDismissed) },
            onSelect = { provider, save -> onEvent(BusHomeEvent.TransitCodeChosen(provider, save)) }
        )
    }

    if (state.isNoticeSheetOpen) {
        NoticeSheet(
            notices = state.notices,
            onDismiss = { onEvent(BusHomeEvent.CloseNotices) }
        )
    }
}

/** 顶栏：大标题是城市名（v3），点它换城市；右侧跟一行天气小字（数据源给了才有）；和「我的」页一样滚动收起 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BusHomeTopBar(
    cityName: String,
    weather: CityWeather?,
    onCityClick: () -> Unit,
    onNoticesClick: () -> Unit,
    scrollBehavior: TopAppBarScrollBehavior
) {
    TopAppBar(
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    onClick = onCityClick,
                    shape = CircleShape,
                    // 透明底：展开 / 收起时都让标题栏自己的底色透出来，只保留点击涟漪
                    color = Color.Transparent,
                    modifier = Modifier.testTag(BusHomeTags.CITY_TITLE)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(vertical = 4.dp)
                    ) {
                        Text(text = cityName, fontWeight = FontWeight.Bold)
                        Icon(
                            imageVector = vectorResource(Res.drawable.ic_arrow_drop_down),
                            contentDescription = stringResource(BusRes.string.bus_home_switch_city)
                        )
                    }
                }
                if (weather != null) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (weather.tempText.isBlank()) {
                            weather.condition
                        } else {
                            stringResource(BusRes.string.bus_home_weather, weather.condition, weather.tempText)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        },
        actions = {
            // 公告入口：图标必须带文字。只给一个铃铛的话，用户分不清这是「城市公告」还是「消息通知」，
            // 而这页的公告是运营发的线路调整，属于强信息，不该靠猜。
            TextButton(
                onClick = onNoticesClick,
                contentPadding = PaddingValues(horizontal = 10.dp),
                modifier = Modifier.testTag(BusHomeTags.NOTICE_ENTRY)
            ) {
                Icon(
                    imageVector = vectorResource(Res.drawable.ic_bell),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(BusRes.string.bus_home_notices_entry),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        },
        scrollBehavior = scrollBehavior,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    )
}

@Composable
private fun SearchEntry(onClick: () -> Unit) {
    val dimens = TrackrTheme.dimens
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = dimens.screenPadding)
            .testTag(BusHomeTags.SEARCH)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = dimens.spaceL, vertical = dimens.spaceM),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = vectorResource(Res.drawable.ic_search),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(dimens.spaceS))
            Text(
                text = stringResource(BusRes.string.bus_home_search_hint),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 地铁入口：线网图、站点换乘，不依赖高德 Key / 用户配置的公交数据源 */
@Composable
private fun MetroEntryCard(onClick: () -> Unit) {
    val dimens = TrackrTheme.dimens
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = dimens.screenPadding)
            .testTag(BusHomeTags.METRO_ENTRY)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = dimens.spaceL, vertical = dimens.spaceM),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = vectorResource(Res.drawable.ic_metro),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(dimens.spaceS))
            Column(modifier = Modifier.weight(1f)) {
                Text("地铁线网", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
                Text(
                    "线路图 · 站点详情 · 换乘查询",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.72f)
                )
            }
            Icon(
                imageVector = vectorResource(Res.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/** 公告横幅：只放最新一条，点开看全部（数据源没有公告端点时不显示） */
@Composable
private fun NoticeBanner(notice: TransitNotice, total: Int, onClick: () -> Unit) {
    val dimens = TrackrTheme.dimens
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = dimens.screenPadding)
            .testTag(BusHomeTags.NOTICE_BANNER)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = dimens.spaceM, vertical = dimens.spaceS + 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = vectorResource(Res.drawable.ic_bell),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(dimens.spaceS))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = notice.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val second = notice.summary.ifBlank { notice.timeText }
                if (second.isNotEmpty()) {
                    Text(
                        text = second,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (total > 1) {
                Spacer(modifier = Modifier.width(dimens.spaceS))
                Text(
                    text = stringResource(BusRes.string.bus_home_notice_more, total),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                imageVector = vectorResource(Res.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/** 公告弹层：一条一块，点有链接的进详情页（浏览器打开） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NoticeSheet(notices: List<TransitNotice>, onDismiss: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    /*
     * 高度不能传在 ModalBottomSheet 的 modifier 上：这个 modifier 作用在弹窗「顶部对齐的外层容器」，
     * 传 fillMaxHeight(0.85f) 会把整个弹层容器缩到屏幕上半部，底部 15% 直接露出首页的 TabBar、
     * 乘车码和线路。改为不传 modifier，把 0.85 高度加在弹层内容 Column 上：ModalBottomSheet
     * 本身自底向上贴到屏幕最底端，遮罩（scrim）仍是全屏窗口，能盖住底栏与悬浮按钮。
     * 列表用 weight(1f) 吃掉剩余高度，标题固定、列表独立滚动。
     */
    TrackrBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
        ) {
            Text(
                text = stringResource(BusRes.string.bus_notice_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 4.dp)
            )
            LazyColumn(
                contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(TrackrTheme.dimens.spaceS),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag(BusHomeTags.NOTICE_SHEET)
            ) {
                items(notices) { notice -> NoticeSheetRow(notice, uriHandler) }
            }
        }
    }
}

@Composable
private fun NoticeSheetRow(notice: TransitNotice, uriHandler: UriHandler) {
    val meta = listOf(notice.author, notice.timeText).filter { it.isNotEmpty() }.joinToString(" · ")
    val body: @Composable () -> Unit = {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                text = notice.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            if (notice.summary.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = notice.summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (meta.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    if (notice.link.isNotBlank()) {
        Surface(
            onClick = { runCatching { uriHandler.openUri(notice.link) }.let { } },
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.testTag(BusHomeTags.noticeRow(notice.id))
        ) { body() }
    } else {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.testTag(BusHomeTags.noticeRow(notice.id))
        ) { body() }
    }
}

/** 定位拿不到时的常驻提示（是状态，不是一次性消息）：文案和按钮跟着原因变，见 [LocationIssue] */@Composable
private fun LocationHint(issue: LocationIssue, onEvent: (BusHomeEvent) -> Unit) {
    val dimens = TrackrTheme.dimens
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = dimens.screenPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = vectorResource(Res.drawable.ic_my_location),
            contentDescription = null,
            tint = TrackrTheme.colors.warn,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(dimens.spaceS))
        Text(
            text = stringResource(issue.messageRes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = { onEvent(issue.actionEvent) }) { Text(stringResource(issue.actionRes)) }
    }
}

/** 区块标题（「收藏」「附近」），右边可以放一个文字按钮 */
@Composable
internal fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = TrackrTheme.dimens.screenPadding + 4.dp, end = TrackrTheme.dimens.spaceXs, top = TrackrTheme.dimens.spaceM),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(text = title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        if (trailing != null) {
            Box(modifier = Modifier.align(Alignment.CenterEnd)) { trailing() }
        }
    }
}

/** 悬浮按钮高度（48dp）+ 间距（16dp）：列表最后一项的底部避让距离 */
private val FAB_CLEARANCE = 64.dp


/** 未配置任何数据来源时的首页空状态引导卡片：点击前往「我的 → 数据来源」导入规则或配置自建服务。 */
@Composable
internal fun SourceNotConfiguredCard(
    onOpenDataSource: () -> Unit,
    modifier: Modifier = Modifier,
    actionTag: String = "bus_source_guide_action"
) {
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = TrackrTheme.dimens.spaceM, vertical = TrackrTheme.dimens.spaceL)
            .testTag("bus_source_guide"),
        shape = RoundedCornerShape(24.dp),
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = vectorResource(Res.drawable.ic_directions_bus),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp)
            )
            Text("尚未配置数据来源", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                "尚未配置数据来源，前往导入本地规则或配置自建服务",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Button(onClick = onOpenDataSource, modifier = Modifier.testTag(actionTag)) {
                Text("前往配置数据源")
            }
        }
    }
}
