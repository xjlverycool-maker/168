@file:OptIn(ExperimentalMaterial3Api::class)

package com.trackr.feature.metro

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.trackr.core.designsystem.icon.TrackrIcons
import com.trackr.core.navigation.ScreenKey

/** 同心圆角：外卡 24dp − 内边距 16dp = 内嵌卡 8dp。 */
private val MetroCardShape = RoundedCornerShape(24.dp)
private val MetroInnerShape = RoundedCornerShape(8.dp)
private val MetroTagShape = RoundedCornerShape(6.dp)

/** 地铁段逐站列表里的一站：携带上/下车站与区间内外标记，供页面突出本次乘车区间。 */
internal data class MetroSegmentStop(
    val name: String,
    val index: Int,
    val isBoard: Boolean,
    val isAlight: Boolean,
    val inRide: Boolean = true
)

/** `"0600"` → `"06:00"`；已是带冒号或空值原样返回。 */
internal fun formatMetroSegmentClock(raw: String): String {
    val value = raw.trim()
    if (value.length != 4 || !value.all { it.isDigit() }) return value
    return "${value.take(2)}:${value.takeLast(2)}"
}

/** 算路明文线路识别色 `"R,G,B"` → Compose Color；无效值返回 null，由主题色兜底。 */
internal fun parseMetroSegmentColor(raw: String): Color? {
    val parts = raw.split(",")
    if (parts.size != 3) return null
    val r = parts[0].trim().toIntOrNull() ?: return null
    val g = parts[1].trim().toIntOrNull() ?: return null
    val b = parts[2].trim().toIntOrNull() ?: return null
    if (listOf(r, g, b).any { it !in 0..255 }) return null
    return Color(r, g, b)
}

/** 线路色徽标上的文字按相对亮度选深/浅，保证黄绿等亮色线路也有足够对比度。 */
internal fun metroSegmentBadgeTextColor(accent: Color): Color {
    val luminance = 0.299 * accent.red + 0.587 * accent.green + 0.114 * accent.blue
    return if (luminance > 0.62f) Color(0xFF1B1B1F) else Color.White
}

/** `"13310"` → `"13.3 km"`；小于 1 km 用米；非正数返回空串。 */
internal fun formatMetroSegmentDistance(meters: Int): String {
    if (meters <= 0) return ""
    return if (meters < 1000) {
        "$meters 米"
    } else {
        val tenths = (meters + 50) / 100
        "${tenths / 10}.${tenths % 10} km"
    }
}

/** 在线网站表中定位站名，兼容算路明文里「XX 地铁站」这类后缀。 */
private fun metroStopIndex(stops: List<String>, rawName: String): Int {
    val core = rawName.trim()
        .substringBefore("(")
        .substringBefore("（")
        .removeSuffix(" 地铁站")
        .trim()
    if (core.isEmpty()) return -1
    val exact = stops.indexOf(core)
    return if (exact >= 0) exact else stops.indexOfFirst { it.contains(core) || core.contains(it) }
}

/**
 * 线路全程站表按本次乘车方向排列：
 * 上车站在线网中的序号大于下车站时倒序，否则保持线网原序（常宁宫 → 草滩）。
 */
internal fun metroSegmentFullLineStops(
    lineInfo: MetroSegmentLineInfo?,
    boardStopName: String,
    alightStopName: String
): List<String> {
    val stops = lineInfo?.stops.orEmpty()
    if (stops.size < 2) return emptyList()
    val boardIdx = metroStopIndex(stops, boardStopName)
    val alightIdx = metroStopIndex(stops, alightStopName)
    return if (boardIdx >= 0 && alightIdx >= 0 && boardIdx > alightIdx) stops.reversed() else stops
}

/**
 * 线路全程首末站：优先线网全站表；无线网数据时只在算路给出的值确实不是本次乘车区间才采用。
 * 绝不能把「本次乘车经过站点」的首末站当成线路全程首末站。
 */
internal fun metroSegmentFullEndpoints(
    key: ScreenKey.MetroSegment,
    lineInfo: MetroSegmentLineInfo?
): Pair<String, String> {
    val ordered = metroSegmentFullLineStops(lineInfo, key.boardStopName, key.alightStopName)
    if (ordered.size >= 2) return ordered.first() to ordered.last()
    val start = key.startStation.trim()
    val end = key.endStation.trim()
    val board = key.boardStopName.trim()
    val alight = key.alightStopName.trim()
    val startIsRide = start.isEmpty() || board.isNotEmpty() &&
        (start == board || board.contains(start) || start.contains(board))
    val endIsRide = end.isEmpty() || alight.isNotEmpty() &&
        (end == alight || alight.contains(end) || end.contains(alight))
    return if (!startIsRide && !endIsRide) start to end else "" to ""
}

/** 线路全程站表转成站点轴行，并标出本次乘车的上/下车站与区间外弱化站点。 */
internal fun metroFullLineStopRows(
    key: ScreenKey.MetroSegment,
    lineInfo: MetroSegmentLineInfo?
): List<MetroSegmentStop> {
    val ordered = metroSegmentFullLineStops(lineInfo, key.boardStopName, key.alightStopName)
    val boardIdx = metroStopIndex(ordered, key.boardStopName)
    val alightIdx = metroStopIndex(ordered, key.alightStopName)
    val range = if (boardIdx >= 0 && alightIdx >= 0) {
        minOf(boardIdx, alightIdx)..maxOf(boardIdx, alightIdx)
    } else {
        Int.MIN_VALUE..Int.MAX_VALUE
    }
    return ordered.mapIndexed { index, name ->
        MetroSegmentStop(
            name = name,
            index = index,
            isBoard = boardIdx == index,
            isAlight = alightIdx == index,
            inRide = index in range
        )
    }
}

/**
 * 清洗算路明文给出的本段经过站点，并标出上/下车站。
 * 相邻同名站点去重；上/下车站明文里已有则按原名匹配，避免站名含后缀时漏标。
 */
internal fun metroSegmentStops(key: ScreenKey.MetroSegment): List<MetroSegmentStop> {
    val cleaned = key.viaStopNames.map { it.trim() }.filter { it.isNotEmpty() }
    val distinct = buildList {
        cleaned.forEach { name -> if (lastOrNull() != name) add(name) }
    }
    val board = key.boardStopName.trim()
    val alight = key.alightStopName.trim()
    return distinct.mapIndexed { index, name ->
        MetroSegmentStop(
            name = name,
            index = index,
            isBoard = board.isNotEmpty() && (name == board || name.contains(board) || board.contains(name)),
            isAlight = alight.isNotEmpty() && (name == alight || name.contains(alight) || alight.contains(name))
        )
    }
}

/** 本次乘车区间的概要文案："共 N 站 · 约 M 分钟 · X.X km"。 */
internal fun metroSegmentSummary(key: ScreenKey.MetroSegment): String {
    val stops = metroSegmentStops(key)
    val parts = buildList {
        if (stops.size >= 2) add("共 ${stops.lastIndex} 站")
        if (key.rideDurationSeconds > 0) add("约 ${(key.rideDurationSeconds + 59) / 60} 分钟")
        val distance = formatMetroSegmentDistance(key.rideDistanceMeters)
        if (distance.isNotEmpty()) add(distance)
    }
    return parts.joinToString(" · ")
}

/**
 * 地铁段专属详情页（无状态纯 M3 页面）：以真实线路识别色渲染线路头卡、乘车概要与纵向站点轴，
 * 不出现公交实时到站、定时提醒、换向等公交控件，也不向公交实时接口发请求。
 */
@Composable
fun MetroSegmentScreen(
    key: ScreenKey.MetroSegment,
    onBack: () -> Unit,
    onOpenMetroNetwork: () -> Unit,
    modifier: Modifier = Modifier,
    lineInfo: MetroSegmentLineInfo? = null,
    lineColorRgb: String = "",
    fullLineExpanded: Boolean = false,
    onToggleFullLine: () -> Unit = {}
) {
    val accent = parseMetroSegmentColor(lineColorRgb) ?: parseMetroSegmentColor(key.lineColor)
    val lineTint = accent ?: MaterialTheme.colorScheme.primary
    val badgeText = if (accent != null) metroSegmentBadgeTextColor(accent) else MaterialTheme.colorScheme.onPrimary
    val stops = metroSegmentStops(key)
    val summary = metroSegmentSummary(key)
    val first = formatMetroSegmentClock(key.firstTime)
    val last = formatMetroSegmentClock(key.lastTime)
    val fullLineStops = metroSegmentFullLineStops(lineInfo, key.boardStopName, key.alightStopName)
    val (fullStart, fullEnd) = metroSegmentFullEndpoints(key, lineInfo)

    Scaffold(
        modifier = modifier.testTag("metro_segment_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "地铁线路详情",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(
                            TrackrIcons.Back,
                            contentDescription = "返回",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                },
                actions = {
                    FilledTonalButton(
                        onClick = onOpenMetroNetwork,
                        shape = MetroInnerShape,
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .heightIn(min = 40.dp)
                            .testTag("metro_segment_top_network")
                    ) {
                        Text("线网图", style = MaterialTheme.typography.labelMedium)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 顶部线路头卡：中性容器 + 0.5dp 细描边 + 左侧 4dp 线路识别色带 + 8dp 同心内嵌概要卡
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MetroCardShape,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                tonalElevation = 1.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(2.dp))
                            .background(lineTint)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(shape = MetroTagShape, color = lineTint) {
                                Text(
                                    text = key.lineName,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = badgeText,
                                    modifier = Modifier
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                        .testTag("metro_segment_line_name")
                                )
                            }
                            if (first.isNotEmpty() || last.isNotEmpty()) {
                                Surface(
                                    shape = MetroTagShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                                ) {
                                    Text(
                                        text = "运营 $first–$last",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                        if (fullStart.isNotEmpty() && fullEnd.isNotEmpty()) {
                            Text(
                                text = "全程首末站：$fullStart → $fullEnd",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            shape = MetroInnerShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (key.boardStopName.isNotEmpty() || key.alightStopName.isNotEmpty()) {
                                    Text(
                                        text = "本次乘车：${key.boardStopName} → ${key.alightStopName}",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (summary.isNotEmpty()) {
                                    Text(
                                        text = summary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                                    )
                                }
                            }
                        }
                        if (fullLineStops.size >= 2) {
                            FilledTonalButton(
                                onClick = onToggleFullLine,
                                shape = MetroInnerShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(40.dp)
                                    .testTag("metro_segment_full_line_toggle")
                            ) {
                                Text(
                                    if (fullLineExpanded) "收起线路全程 ${fullLineStops.size} 站"
                                    else "展开线路全程 ${fullLineStops.size} 站"
                                )
                            }
                        }
                    }
                }
            }

            if (stops.isNotEmpty()) {
                MetroSegmentStopCard(
                    title = "本次乘车经过站点",
                    stops = stops,
                    lineTint = lineTint,
                    listTag = "metro_segment_stop_list"
                )
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MetroCardShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "未获取到该地铁段的经过站点",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        FilledTonalButton(onClick = onOpenMetroNetwork, shape = MetroInnerShape) {
                            Text("查看地铁线网")
                        }
                    }
                }
            }

            if (fullLineExpanded && fullLineStops.size >= 2) {
                MetroSegmentStopCard(
                    title = "线路全程站点 · 共 ${fullLineStops.size} 站",
                    stops = metroFullLineStopRows(key, lineInfo),
                    lineTint = lineTint,
                    listTag = "metro_segment_full_line_list"
                )
            }

            FilledTonalButton(
                onClick = onOpenMetroNetwork,
                shape = MetroInnerShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .testTag("metro_segment_open_network")
            ) {
                Icon(TrackrIcons.ExploreFilled, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("查看地铁线网")
            }
        }
    }
}

/** 纵向空间地铁轴卡片：24dp 外圆角 + 16dp 水平内边距，内部为逐站 Canvas 轨迹。 */
@Composable
private fun MetroSegmentStopCard(
    title: String,
    stops: List<MetroSegmentStop>,
    lineTint: Color,
    listTag: String
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MetroCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            Column(modifier = Modifier.testTag(listTag)) {
                stops.forEach { stop ->
                    MetroSegmentStopRow(
                        stop = stop,
                        total = stops.size,
                        lineTint = lineTint
                    )
                }
            }
        }
    }
}

/** 地铁纵向站点轴的一行：Canvas 4dp 线路色轨迹 + 14dp 端点圆环 + 站名 + 语义胶囊。 */
@Composable
private fun MetroSegmentStopRow(
    stop: MetroSegmentStop,
    total: Int,
    lineTint: Color
) {
    val isFirst = stop.index == 0
    val isLast = stop.index == total - 1
    val isEndpoint = stop.isBoard || stop.isAlight
    val muted = !stop.inRide
    val trackColor = if (muted) MaterialTheme.colorScheme.outlineVariant else lineTint
    val ringColor = if (muted) MaterialTheme.colorScheme.outlineVariant else lineTint
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerLowest
    val tag = when {
        stop.isBoard && stop.isAlight -> "上/下车站"
        stop.isBoard -> "上车站"
        stop.isAlight -> "下车站"
        else -> ""
    }
    val tagContainer = when {
        stop.isBoard -> MaterialTheme.colorScheme.primaryContainer
        stop.isAlight -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val tagContent = when {
        stop.isBoard -> MaterialTheme.colorScheme.onPrimaryContainer
        stop.isAlight -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(MetroInnerShape)
            .testTag("metro_segment_stop_${stop.index}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Canvas(modifier = Modifier.width(28.dp).fillMaxHeight()) {
            val centerX = size.width / 2f
            val centerY = size.height / 2f
            val strokePx = 4.dp.toPx()
            if (!isFirst) {
                drawLine(
                    color = trackColor,
                    start = Offset(centerX, 0f),
                    end = Offset(centerX, centerY),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Butt
                )
            }
            if (!isLast) {
                drawLine(
                    color = trackColor,
                    start = Offset(centerX, centerY),
                    end = Offset(centerX, size.height),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Butt
                )
            }
            if (isEndpoint) {
                drawCircle(color = ringColor, radius = 7.dp.toPx(), center = Offset(centerX, centerY))
                drawCircle(color = surfaceColor, radius = 3.dp.toPx(), center = Offset(centerX, centerY))
            } else {
                drawCircle(color = ringColor, radius = 4.5.dp.toPx(), center = Offset(centerX, centerY))
                drawCircle(color = surfaceColor, radius = 2.2.dp.toPx(), center = Offset(centerX, centerY))
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = stop.name,
            style = if (isEndpoint) {
                MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            } else {
                MaterialTheme.typography.bodyLarge
            },
            color = if (muted) {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
            } else if (isEndpoint) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (tag.isNotEmpty()) {
            Spacer(modifier = Modifier.width(6.dp))
            Surface(shape = MetroTagShape, color = tagContainer) {
                Text(
                    text = tag,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = tagContent,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
    }
}
