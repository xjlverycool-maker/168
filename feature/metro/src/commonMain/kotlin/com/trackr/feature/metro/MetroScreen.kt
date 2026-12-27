@file:OptIn(ExperimentalMaterial3Api::class)

package com.trackr.feature.metro

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trackr.core.designsystem.resources.Res
import com.trackr.core.designsystem.resources.ic_back
import com.trackr.core.designsystem.resources.ic_my_location
import com.trackr.core.designsystem.resources.ic_plus
import com.trackr.core.designsystem.resources.ic_remove
import com.trackr.core.designsystem.resources.ic_search
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.model.MetroLine
import com.trackr.core.model.MetroNetwork
import com.trackr.core.model.MetroRoutePlan
import com.trackr.core.model.MetroStation
import com.trackr.core.model.NearbyStop
import com.trackr.core.model.TransitCity
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource
import kotlin.math.sqrt

@Composable
fun MetroScreen(
    state: MetroUiState,
    onEvent: (MetroEvent) -> Unit,
    onBack: () -> Unit,
    onOpenBusStop: (NearbyStop, TransitCity) -> Unit,
    modifier: Modifier = Modifier
) {
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("地铁线网", fontWeight = FontWeight.Bold)
                        state.selectedCity?.let {
                            Text(it.cityName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = vectorResource(Res.drawable.ic_back),
                            contentDescription = "返回"
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = { onEvent(MetroEvent.OpenCityPicker) },
                        modifier = Modifier.testTag("metro_city_picker")
                    ) {
                        Text(state.selectedCity?.cityName ?: "选择城市")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            val network = state.network
            when {
                state.isLoading && network == null -> MetroLoading()
                state.error != null && network == null -> MetroError(state.error, onEvent)
                network != null -> MetroContent(state, network, onEvent, onOpenBusStop)
                else -> MetroNoCity(onEvent)
            }
        }
    }

    if (state.isCityPickerOpen) {
        MetroCityPickerSheet(
            cities = state.cities,
            selectedCityCode = state.selectedCity?.cityCode,
            onSelect = { onEvent(MetroEvent.SelectCity(it)) },
            onDismiss = { onEvent(MetroEvent.DismissCityPicker) }
        )
    }

}

@Composable
private fun MetroNoCity(onEvent: (MetroEvent) -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("当前城市暂未开通地铁", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.size(8.dp))
        Text(
            "可以手动选择其他有地铁的城市查看线网",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(16.dp))
        FilledTonalButton(onClick = { onEvent(MetroEvent.OpenCityPicker) }) { Text("选择城市") }
    }
}

@Composable
private fun MetroLoading() {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.size(12.dp))
        Text("正在加载地铁线网…", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun MetroError(message: String, onEvent: (MetroEvent) -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(message, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.size(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = { onEvent(MetroEvent.Retry) }) { Text("重新加载") }
            TextButton(onClick = { onEvent(MetroEvent.OpenCityPicker) }) { Text("换城市") }
        }
    }
}

@Composable
private fun MetroContent(
    state: MetroUiState,
    network: MetroNetwork,
    onEvent: (MetroEvent) -> Unit,
    onOpenBusStop: (NearbyStop, TransitCity) -> Unit
) {
    var query by rememberSaveable(network.cityCode) { mutableStateOf("") }
    var mapResetKey by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        LazyRow(
            modifier = Modifier.fillMaxWidth().testTag("metro_line_chips"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "all") {
                FilterChip(
                    selected = state.selectedLineName == null,
                    onClick = { onEvent(MetroEvent.SelectLine(null)) },
                    label = { Text("全部") },
                    modifier = Modifier.testTag("metro_line_all")
                )
            }
            items(network.lines, key = { it.name }) { line ->
                FilterChip(
                    selected = state.selectedLineName == line.name,
                    onClick = { onEvent(MetroEvent.SelectLine(line.name)) },
                    label = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).background(metroColor(line.colorHex), CircleShape))
                            Spacer(Modifier.width(6.dp))
                            Text(line.name, maxLines = 1)
                        }
                    },
                    modifier = Modifier.testTag("metro_line_${line.name}")
                )
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag("metro_station_search"),
            placeholder = { Text("搜索地铁站") },
            leadingIcon = {
                Icon(
                    imageVector = vectorResource(Res.drawable.ic_search),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
            },
            singleLine = true,
            shape = RoundedCornerShape(16.dp)
        )
        var bottomCardHeightPx by remember { mutableIntStateOf(0) }
        val density = LocalDensity.current
        // 右下角地图控件随底部卡片（站点卡/换乘方案/错误条）高度平滑上移，避免遮挡
        val controlsBottomClearance by animateDpAsState(
            targetValue = with(density) { bottomCardHeightPx.toDp() } + 22.dp,
            label = "metro_map_controls_bottom_clearance"
        )
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            MetroMapCanvas(
                network = network,
                selectedLineName = state.selectedLineName,
                selectedStationName = state.selectedStationName,
                resetKey = mapResetKey,
                bottomClearance = controlsBottomClearance,
                onStationClick = { onEvent(MetroEvent.SelectStation(it)) },
                onLineClick = { onEvent(MetroEvent.SelectLine(it)) },
                onBlankTap = { onEvent(MetroEvent.CloseStation) },
                modifier = Modifier.fillMaxSize()
            )
            if (query.isNotBlank()) {
                StationSearchResults(
                    stations = network.stations,
                    query = query,
                    onSelect = {
                        query = ""
                        mapResetKey++
                        onEvent(MetroEvent.SelectStation(it))
                    },
                    modifier = Modifier.align(Alignment.TopCenter).padding(horizontal = 16.dp)
                )
            }
            if (state.isLoading) {
                Surface(
                    modifier = Modifier.align(Alignment.TopCenter).padding(8.dp),
                    shape = CircleShape,
                    tonalElevation = 3.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("正在刷新线网…", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            Column(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().onSizeChanged { bottomCardHeightPx = it.height },
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val routeError = state.routeError
                    val routePlan = state.routePlan
                    if (routePlan != null) {
                        MetroRouteCard(plan = routePlan, onSwap = { onEvent(MetroEvent.SwapEndpoints) }, onClose = { onEvent(MetroEvent.ClearRoute) })
                    } else if (routeError != null) {
                        MetroRouteErrorCard(routeError, onClose = { onEvent(MetroEvent.ClearRoute) })
                    } else {
                        state.selectedStation?.let { station ->
                            MetroStationCard(
                                station = station,
                                lines = network.lines,
                                origin = state.originStationName,
                                destination = state.destinationStationName,
                                nearbyStops = state.nearbyStops,
                                nearbyCity = state.nearbyCity,
                                isLoadingNearby = state.isLoadingNearby,
                                nearbyError = state.nearbyError,
                                onSetOrigin = { onEvent(MetroEvent.SetOrigin(station.name)) },
                                onSetDestination = { onEvent(MetroEvent.SetDestination(station.name)) },
                                onLoadNearby = { onEvent(MetroEvent.LoadNearbyStops) },
                                onOpenStop = onOpenBusStop,
                                onClose = { onEvent(MetroEvent.CloseStation) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StationSearchResults(
    stations: List<MetroStation>,
    query: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val matches = remember(stations, query) {
        val keyword = query.trim()
        if (keyword.isEmpty()) emptyList()
        else stations.filter { it.name.contains(keyword, ignoreCase = true) }.take(20)
    }
    Surface(
        modifier = modifier.fillMaxWidth().heightIn(max = 280.dp).testTag("metro_search_results"),
        shape = RoundedCornerShape(16.dp),
        tonalElevation = 4.dp,
        shadowElevation = 3.dp
    ) {
        if (matches.isEmpty()) {
            Text(
                "没有找到对应地铁站",
                modifier = Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            LazyColumn {
                items(matches, key = { it.name }) { station ->
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .clickable { onSelect(station.name) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(station.name, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                station.lines.joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (station.isTransfer) Text("换乘", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

@Composable
private fun MetroMapCanvas(
    network: MetroNetwork,
    selectedLineName: String?,
    selectedStationName: String?,
    resetKey: Int,
    bottomClearance: Dp,
    onStationClick: (String) -> Unit,
    onLineClick: (String) -> Unit,
    onBlankTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    // 使用过滤无效零点后的紧密包围盒，确保深圳/北京等全网严格居中铺满视口
    val displayBounds = remember(network.cityCode, selectedLineName) {
        computeTightMetroBounds(network, selectedLineName)
    }
    val mapPadding = with(density) { MetroMapPadding.toPx() }
    val fit = remember(displayBounds, canvasSize, mapPadding) {
        fitMetroBounds(
            bounds = displayBounds,
            width = canvasSize.width.toFloat(),
            height = canvasSize.height.toFloat(),
            padding = mapPadding,
        )
    }
    var zoom by remember(network.cityCode, selectedLineName) { mutableFloatStateOf(1f) }
    var pan by remember(network.cityCode, selectedLineName) { mutableStateOf(Offset.Zero) }
    LaunchedEffect(resetKey) {
        zoom = 1f
        pan = Offset.Zero
    }
    val lineColors = remember(network) { network.lines.associate { it.name to metroColor(it.colorHex) } }
    val visibleStations = remember(network, selectedLineName) {
        if (selectedLineName == null) network.stations
        else network.stations.filter { selectedLineName in it.lines }
    }
    val surface = MaterialTheme.colorScheme.surface
    val primary = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.outline
    val onSurface = MaterialTheme.colorScheme.onSurface
    val tapRadius = with(density) { 24.dp.toPx() }
    val badgePadH = with(density) { 4.dp.toPx() }
    val badgePadV = with(density) { 1.5f.dp.toPx() }
    val badgeGap = with(density) { 3.dp.toPx() }
    val labelGap = with(density) { 4.dp.toPx() }
    val edgeMargin = with(density) { 8.dp.toPx() }
    // 色块锚点可能落在包围盒外侧（如深圳 20 号线 `lp=0 460`、坪山云巴 `lp=3000 207`）：
    // 统一把色块夹在画布安全区内，绘制与点击热区共用同一几何，避免边缘标签被截断
    val badgeTopLeft: (Offset, Float, Float, Float, Float) -> Offset = { anchor, badgeW, badgeH, width, height ->
        Offset(
            x = anchor.x.coerceIn(edgeMargin, (width - badgeW - edgeMargin).coerceAtLeast(edgeMargin)),
            y = (anchor.y - badgeH - badgeGap).coerceIn(edgeMargin, (height - badgeH - edgeMargin).coerceAtLeast(edgeMargin)),
        )
    }
    val mapLabelStyle = remember(surface, onSurface) {
        TextStyle(
            color = onSurface,
            fontSize = 9.sp,
            fontWeight = FontWeight.Medium,
            shadow = Shadow(color = surface, offset = Offset.Zero, blurRadius = 3f),
        )
    }
    val routeNameStyle = remember { TextStyle(color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.SemiBold) }
    // 站名按高德 subway `station-name` 的规则：默认全部出标签，再按方位与碰撞避让（选中站/换乘站优先）
    val stationLabelLayouts = remember(network, selectedLineName, mapLabelStyle, textMeasurer) {
        visibleStations.associate { it.name to textMeasurer.measure(it.name, mapLabelStyle, maxLines = 1) }
    }
    // 线路名色块来自高德 `lp`；无 lp 的线路不画，与 subway 组件一致
    val lineNameLayouts = remember(network, routeNameStyle, textMeasurer) {
        buildMap {
            network.lines.forEach { line ->
                if (line.labelPositions.isNotEmpty()) {
                    put(line.name, textMeasurer.measure(line.name, routeNameStyle, maxLines = 1))
                }
            }
        }
    }
    val selectedStation = visibleStations.firstOrNull { it.name == selectedStationName }
    val zoomBy: (Float) -> Unit = { factor ->
        val next = (zoom * factor).coerceIn(1f, 6f)
        zoom = next
        val width = canvasSize.width.toFloat()
        val height = canvasSize.height.toFloat()
        pan = if (next <= 1f || width <= 0f || height <= 0f) {
            Offset.Zero
        } else {
            Offset(
                pan.x.coerceIn(-width * (next - 1f) / 2f, width * (next - 1f) / 2f),
                pan.y.coerceIn(-height * (next - 1f) / 2f, height * (next - 1f) / 2f),
            )
        }
    }
    val resetMap: () -> Unit = {
        zoom = 1f
        pan = Offset.Zero
    }
    val focusSelectedOrReset: () -> Unit = {
        val station = selectedStation
        val width = canvasSize.width.toFloat()
        val height = canvasSize.height.toFloat()
        if (station != null && width > 0f && height > 0f) {
            // 定位所选站点：保持当前/至少 2.2x 的缩放，把所选站平移到画布中心并限制在边界内
            val targetZoom = zoom.coerceAtLeast(2.2f)
            val center = Offset(width / 2f, height / 2f)
            val base = fit.toScreen(station.point, width, height, 1f, Offset.Zero)
            val proposed = Offset(-(base.x - center.x) * targetZoom, -(base.y - center.y) * targetZoom)
            val maxX = width * (targetZoom - 1f) / 2f
            val maxY = height * (targetZoom - 1f) / 2f
            zoom = targetZoom
            pan = Offset(proposed.x.coerceIn(-maxX, maxX), proposed.y.coerceIn(-maxY, maxY))
        } else {
            zoom = 1f
            pan = Offset.Zero
        }
    }
    // 线路名色块命中区（与 Canvas 绘制同一套几何）：选中线路时只保留该线色块
    val lineNameBadgeRects: (Float, Float) -> List<Pair<String, Rect>> = { width, height ->
        val rects = mutableListOf<Pair<String, Rect>>()
        if (width > 0f && height > 0f) {
            val currentFit = fitMetroBounds(displayBounds, width, height, mapPadding)
            for (line in network.lines) {
                if (selectedLineName != null && line.name != selectedLineName) continue
                val layout = lineNameLayouts[line.name] ?: continue
                for (anchorPoint in line.labelPositions) {
                    val anchor = currentFit.toScreen(anchorPoint, width, height, zoom, pan)
                    if (anchor.x < -80f || anchor.y < -40f || anchor.x > width + 20f || anchor.y > height + 40f) continue
                    val badgeW = layout.size.width + badgePadH * 2
                    val badgeH = layout.size.height + badgePadV * 2
                    val topLeft = badgeTopLeft(anchor, badgeW, badgeH, width, height)
                    rects += line.name to Rect(topLeft.x, topLeft.y, topLeft.x + badgeW, topLeft.y + badgeH)
                }
            }
        }
        rects
    }
    Box(
        modifier = modifier
            .clipToBounds()
            .testTag("metro_map")
            .onSizeChanged { canvasSize = it }
            .pointerInput(network.cityCode, selectedLineName) {
                detectTransformGestures { centroid, panChange, zoomChange, _ ->
                    val width = canvasSize.width.toFloat()
                    val height = canvasSize.height.toFloat()
                    if (width <= 0f || height <= 0f) return@detectTransformGestures
                    val oldZoom = zoom
                    val newZoom = (oldZoom * zoomChange).coerceIn(1f, 6f)
                    val center = Offset(width / 2f, height / 2f)
                    val proposed = centroid - center - (centroid - center - pan) * (newZoom / oldZoom) + panChange
                    val maxX = width * (newZoom - 1f) / 2f
                    val maxY = height * (newZoom - 1f) / 2f
                    zoom = newZoom
                    pan = Offset(proposed.x.coerceIn(-maxX, maxX), proposed.y.coerceIn(-maxY, maxY))
                }
            }
            .pointerInput(network.cityCode, selectedLineName, visibleStations) {
                detectTapGestures(
                    onDoubleTap = {
                        zoom = 1f
                        pan = Offset.Zero
                    },
                    onTap = { tap ->
                        val width = canvasSize.width.toFloat()
                        val height = canvasSize.height.toFloat()
                        if (width > 0f && height > 0f) {
                            // 用当前 canvasSize 现算 fit：pointerInput 只在城市/线路变化时重启，避免用到旧尺寸
                            val fitNow = fitMetroBounds(displayBounds, width, height, mapPadding)
                            // 命中顺序与绘制层序一致：线路名色块（最上层）→ 24dp 内最近站点 → 空白
                            val badge = lineNameBadgeRects(width, height).firstOrNull { it.second.contains(tap) }
                            if (badge != null) {
                                onLineClick(badge.first)
                                return@detectTapGestures
                            }
                            var best: MetroStation? = null
                            var bestDistance = Float.MAX_VALUE
                            for (station in visibleStations) {
                                val pos = fitNow.toScreen(station.point, width, height, zoom, pan)
                                val dx = pos.x - tap.x
                                val dy = pos.y - tap.y
                                val distance = sqrt(dx * dx + dy * dy)
                                if (distance <= tapRadius && distance < bestDistance) {
                                    bestDistance = distance
                                    best = station
                                }
                            }
                            val hitStation = best
                            if (hitStation != null) {
                                onStationClick(hitStation.name)
                            } else {
                                onBlankTap()
                            }
                        }
                    }
                )
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val width = size.width
            val height = size.height
            // 1) 线路：只画高德主折线 c（f 是分方向平行线，全画会重叠加粗）；选中线加粗，其余淡化
            network.lines.forEach { line ->
                val highlighted = selectedLineName == null || line.name == selectedLineName
                val color = lineColors.getValue(line.name).copy(alpha = if (highlighted) 1f else 0.16f)
                val stroke = Stroke(
                    width = (if (line.name == selectedLineName) 5.dp else 3.dp).toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
                line.tracks.forEach { track ->
                    if (track.size >= 2) {
                        val path = Path()
                        track.forEachIndexed { index, point ->
                            val pos = fit.toScreen(point, width, height, zoom, pan)
                            if (index == 0) path.moveTo(pos.x, pos.y) else path.lineTo(pos.x, pos.y)
                        }
                        drawPath(path, color, style = stroke)
                    }
                }
            }
            // 2) 站点：仿 subway colorful 主题——普通站白底圆 + 线路色描边，换乘站白底大圆 + 灰边
            visibleStations.forEach { station ->
                val pos = fit.toScreen(station.point, width, height, zoom, pan)
                if (pos.x < -40f || pos.y < -40f || pos.x > width + 40f || pos.y > height + 40f) return@forEach
                val selected = station.name == selectedStationName
                val radius = if (station.isTransfer) {
                    (if (selected) 6.dp else 4.5.dp).toPx()
                } else {
                    (if (selected) 5.dp else 3.dp).toPx()
                }
                if (station.isTransfer) {
                    drawCircle(surface, radius, pos)
                    drawCircle(if (selected) primary else outline, radius, pos, style = Stroke(1.6.dp.toPx()))
                } else {
                    val ring = if (selected) {
                        primary
                    } else {
                        station.lines.firstOrNull()?.let { lineColors[it] } ?: outline
                    }
                    drawCircle(surface, radius, pos)
                    drawCircle(ring, radius, pos, style = Stroke(1.6.dp.toPx()))
                }
                if (selected) {
                    drawCircle(primary, radius + 3.dp.toPx(), pos, style = Stroke(1.6.dp.toPx()))
                }
            }
            // 3) 线路名色块（高德 lp：圆角矩形底 + 白字）；选中某线时只留该线色块
            val badgeRects = mutableListOf<Rect>()
            for (line in network.lines) {
                if (selectedLineName != null && line.name != selectedLineName) continue
                val layout = lineNameLayouts[line.name] ?: continue
                val color = lineColors.getValue(line.name)
                for (anchorPoint in line.labelPositions) {
                    val anchor = fit.toScreen(anchorPoint, width, height, zoom, pan)
                    if (anchor.x < -80f || anchor.y < -40f || anchor.x > width + 20f || anchor.y > height + 40f) continue
                    val badgeW = layout.size.width + badgePadH * 2
                    val badgeH = layout.size.height + badgePadV * 2
                    val topLeft = badgeTopLeft(anchor, badgeW, badgeH, width, height)
                    drawRoundRect(
                        color = color,
                        topLeft = topLeft,
                        size = Size(badgeW, badgeH),
                        cornerRadius = CornerRadius(3.dp.toPx())
                    )
                    drawText(layout, topLeft = Offset(topLeft.x + badgePadH, topLeft.y + badgePadV))
                    badgeRects += Rect(topLeft.x, topLeft.y, topLeft.x + badgeW, topLeft.y + badgeH)
                }
            }
            // 4) 站名：默认全量标注并避让，选中站/换乘站优先；方位取高德 `lg`，t=2 的站不显示
            val labelStations = visibleStations
                .filter { station -> station.name == selectedStationName || station.showLabel }
                .sortedBy { station ->
                    when {
                        station.name == selectedStationName -> 0
                        station.isTransfer -> 1
                        else -> 2
                    }
                }
            val occupied = badgeRects.toMutableList()
            for (station in labelStations) {
                val layout = stationLabelLayouts[station.name] ?: continue
                val pos = fit.toScreen(station.point, width, height, zoom, pan)
                if (pos.x < -60f || pos.y < -20f || pos.x > width + 20f || pos.y > height + 20f) continue
                val rawLabelTopLeft = placeMetroStationLabel(
                    center = pos,
                    labelDirection = station.labelDirection,
                    textWidth = layout.size.width.toFloat(),
                    textHeight = layout.size.height.toFloat(),
                    gap = labelGap,
                )
                // 贴边站名同样夹入画布安全区，避免文字被屏幕边缘截断
                val topLeft = Offset(
                    rawLabelTopLeft.x.coerceIn(edgeMargin, (width - layout.size.width - edgeMargin).coerceAtLeast(edgeMargin)),
                    rawLabelTopLeft.y.coerceIn(edgeMargin, (height - layout.size.height - edgeMargin).coerceAtLeast(edgeMargin)),
                )
                val bounds = Rect(topLeft.x, topLeft.y, topLeft.x + layout.size.width, topLeft.y + layout.size.height)
                val collides = occupied.any { it.overlaps(bounds) }
                if (collides && station.name != selectedStationName) continue
                occupied += bounds
                drawText(layout, topLeft = topLeft)
            }
        }
        // M3 轻量化地图控制组：右下角 44dp 中性半透明控件，不抢线路色彩；底部卡片出现时整体上移避让
        val controlsShape = RoundedCornerShape(16.dp)
        val controlsColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f)
        val controlsBorder = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        val zoomButtonColors = IconButtonDefaults.iconButtonColors(
            contentColor = MaterialTheme.colorScheme.onSurface,
            disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.32f)
        )
        val hasSelectedStation = selectedStation != null
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = bottomClearance)
        ) {
            Column(
                modifier = Modifier.testTag("metro_toolbar_expanded"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 1) 紧凑缩放胶囊（+/- 聚合，极值自动置灰）
                Surface(
                    shape = controlsShape,
                    color = controlsColor,
                    tonalElevation = 2.dp,
                    shadowElevation = 3.dp,
                    border = controlsBorder
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        IconButton(
                            onClick = { zoomBy(1.4f) },
                            enabled = zoom < 6f,
                            modifier = Modifier.size(44.dp).testTag("metro_map_control_放大"),
                            colors = zoomButtonColors
                        ) {
                            Icon(
                                imageVector = vectorResource(Res.drawable.ic_plus),
                                contentDescription = "放大地图",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        HorizontalDivider(
                            modifier = Modifier.width(24.dp),
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                        )
                        IconButton(
                            onClick = { zoomBy(1f / 1.4f) },
                            enabled = zoom > 1f,
                            modifier = Modifier.size(44.dp).testTag("metro_map_control_缩小"),
                            colors = zoomButtonColors
                        ) {
                            Icon(
                                imageVector = vectorResource(Res.drawable.ic_remove),
                                contentDescription = "缩小地图",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
                // 2) 独立定位/复位圆角按钮：选中站点时高亮 secondaryContainer
                Surface(
                    onClick = focusSelectedOrReset,
                    modifier = Modifier.size(44.dp).testTag("metro_map_control_核心操作"),
                    shape = controlsShape,
                    color = if (hasSelectedStation) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        controlsColor
                    },
                    contentColor = if (hasSelectedStation) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    tonalElevation = 2.dp,
                    shadowElevation = 3.dp,
                    border = controlsBorder
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = vectorResource(Res.drawable.ic_my_location),
                            contentDescription = if (hasSelectedStation) "定位所选站点" else "复位地图",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetroStationCard(
    station: MetroStation,
    lines: List<MetroLine>,
    origin: String?,
    destination: String?,
    nearbyStops: List<NearbyStop>,
    nearbyCity: TransitCity?,
    isLoadingNearby: Boolean,
    nearbyError: String?,
    onSetOrigin: () -> Unit,
    onSetDestination: () -> Unit,
    onLoadNearby: () -> Unit,
    onOpenStop: (NearbyStop, TransitCity) -> Unit,
    onClose: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("metro_station_card"),
        shape = RoundedCornerShape(24.dp),
        tonalElevation = 4.dp,
        shadowElevation = 5.dp
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(station.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        if (station.isTransfer) "换乘站 · ${station.lines.size} 条线路" else "地铁站",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onClose, modifier = Modifier.testTag("metro_station_close")) { Text("关闭") }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(station.lines.size) { index ->
                    val name = station.lines[index]
                    val color = metroColor(station.colors.getOrElse(index) { lines.firstOrNull { it.name == name }?.colorHex.orEmpty() })
                    Surface(color = color, shape = RoundedCornerShape(8.dp)) {
                        Text(
                            name,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                FilledTonalButton(onClick = onSetOrigin, modifier = Modifier.weight(1f).testTag("metro_set_origin")) {
                    Text(if (origin == station.name) "已设为起点" else "从这出发")
                }
                FilledTonalButton(onClick = onSetDestination, modifier = Modifier.weight(1f).testTag("metro_set_destination")) {
                    Text(if (destination == station.name) "已设为终点" else "到这里去")
                }
            }
            TextButton(
                onClick = onLoadNearby,
                enabled = !isLoadingNearby,
                modifier = Modifier.testTag("metro_load_nearby")
            ) {
                Text(if (isLoadingNearby) "正在查附近公交站…" else "附近公交站")
            }
            if (nearbyError != null) {
                Text(nearbyError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            if (nearbyStops.isNotEmpty() && nearbyCity != null) {
                HorizontalDivider()
                nearbyStops.forEachIndexed { index, stop ->
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .clickable { onOpenStop(stop, nearbyCity) }
                            .testTag("metro_nearby_stop_$index")
                            .padding(vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stop.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val linesText = (stop.lines.joinToString("、") { it.line.name }.ifBlank { stop.subwayLineNames.joinToString("、") })
                            if (linesText.isNotBlank()) {
                                Text(linesText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            }
                        }
                        stop.distanceMeters?.let {
                            Text("${it}m", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetroRouteCard(plan: MetroRoutePlan, onSwap: () -> Unit, onClose: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("metro_route_card"),
        shape = RoundedCornerShape(24.dp),
        tonalElevation = 4.dp,
        shadowElevation = 5.dp
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${plan.origin} → ${plan.destination}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        if (plan.legs.isEmpty()) "已在目的地" else "共 ${plan.stopCount} 站 · ${if (plan.transferCount == 0) "直达" else "换乘 ${plan.transferCount} 次"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onSwap, modifier = Modifier.testTag("metro_route_swap")) { Text("⇄ 反向") }
                TextButton(onClick = onClose, modifier = Modifier.testTag("metro_route_close")) { Text("关闭") }
            }
            plan.legs.forEachIndexed { index, leg ->
                if (index > 0) {
                    Text("在 ${leg.fromStation} 站内换乘", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(color = metroColor(leg.colorHex), shape = RoundedCornerShape(8.dp)) {
                        Text(
                            leg.lineName,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text("${leg.fromStation} → ${leg.toStation}", style = MaterialTheme.typography.bodyMedium)
                        Text("乘 ${leg.stopCount} 站", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun MetroRouteErrorCard(message: String, onClose: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("metro_route_error"),
        shape = RoundedCornerShape(20.dp),
        tonalElevation = 4.dp,
        shadowElevation = 4.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(message, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = onClose) { Text("关闭") }
        }
    }
}

@Composable
private fun MetroCityPickerSheet(
    cities: List<com.trackr.core.model.MetroCity>,
    selectedCityCode: String?,
    onSelect: (com.trackr.core.model.MetroCity) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(cities, query) {
        val keyword = query.trim()
        if (keyword.isEmpty()) cities
        else cities.filter { it.cityName.contains(keyword, ignoreCase = true) || it.cityCode.contains(keyword) }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text("选择地铁城市", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.size(8.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().testTag("metro_city_search"),
                placeholder = { Text("搜索城市名或行政码") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp)
            )
            Spacer(Modifier.size(8.dp))
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                items(filtered, key = { it.cityCode }) { city ->
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .clickable { onSelect(city) }
                            .testTag("metro_city_${city.cityCode}")
                            .padding(vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(city.cityName, style = MaterialTheme.typography.bodyLarge)
                            Text("行政码 ${city.cityCode}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (city.cityCode == selectedCityCode) {
                            Text("当前", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

/** 把线路颜色字符串 `RRGGBB` 转成 Compose Color，坏值退回中性灰。 */
internal fun metroColor(hex: String): Color {
    val raw = hex.trim().removePrefix("#")
    return try {
        when (raw.length) {
            6 -> Color(0xFF000000L or raw.toLong(16))
            8 -> Color(raw.toLong(16))
            else -> Color(0xFF6B7280)
        }
    } catch (_: Exception) {
        Color(0xFF6B7280)
    }
}
