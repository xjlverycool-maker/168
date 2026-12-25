package com.trackr.ui.components.timetable

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trackr.core.designsystem.component.TrackrBottomSheet
import com.trackr.core.designsystem.resources.Res
import com.trackr.core.designsystem.resources.action_close
import com.trackr.core.designsystem.resources.ic_chevron_right
import com.trackr.core.designsystem.resources.ic_directions_bus
import com.trackr.core.designsystem.resources.ic_clock
import com.trackr.core.designsystem.resources.ic_close
import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.LineTimetable
import com.trackr.core.model.TimetableDeparture
import com.trackr.core.model.TimetableDepartureStatus
import com.trackr.core.model.TimetableSegment
import com.trackr.feature.line.resources.Res as LineRes
import com.trackr.feature.line.resources.line_timetable_day_before_yesterday
import com.trackr.feature.line.resources.line_timetable_day_yesterday
import com.trackr.feature.line.resources.line_timetable_empty_forecast
import com.trackr.feature.line.resources.line_timetable_empty_history
import com.trackr.feature.line.resources.line_timetable_grouped_count
import com.trackr.feature.line.resources.line_timetable_grouped_estimated
import com.trackr.feature.line.resources.line_timetable_grouped_next
import com.trackr.feature.line.resources.line_timetable_grouped_planned
import com.trackr.feature.line.resources.line_timetable_interval_minutes
import com.trackr.feature.line.resources.line_timetable_intervals
import com.trackr.feature.line.resources.line_timetable_next
import com.trackr.feature.line.resources.line_timetable_no_departures
import com.trackr.feature.line.resources.line_timetable_note_title
import com.trackr.feature.line.resources.line_timetable_other_period
import com.trackr.feature.line.resources.line_timetable_planned
import com.trackr.feature.line.resources.line_timetable_predicted
import com.trackr.feature.line.resources.line_timetable_rush_evening
import com.trackr.feature.line.resources.line_timetable_rush_morning
import com.trackr.feature.line.resources.line_timetable_segment_count
import com.trackr.feature.line.resources.line_timetable_summary
import com.trackr.feature.line.resources.line_timetable_tab_history
import com.trackr.feature.line.resources.line_timetable_tab_today
import com.trackr.feature.line.resources.line_timetable_terminals
import com.trackr.feature.line.resources.line_timetable_title
import com.trackr.feature.line.resources.line_timetable_today_count
import com.trackr.feature.line.resources.line_timetable_view_full
import com.trackr.feature.line.resources.line_timetable_view_segments
import com.trackr.feature.line.resources.line_timetable_yesterday
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource

/**
 * 发车时刻表 BottomSheet 弹窗（基于 TrackrBottomSheet 统一规范封装）。
 *
 * 新版时刻表数据（[LineTimetable.hasForecastHistoryTabs]）按「发车时间」页组织：
 * 「今日预测 / 历史班次」双页签，历史班次下再分「昨天 / 前天」，时段可折叠展开、带早/晚高峰标签与空态文案；
 * 老数据源（本地规则等）保持原来的单页版式不变。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimetableBottomSheet(
    timetable: LineTimetable,
    line: BusLineDirection?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    TrackrBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState())
        ) {
            TimetableHeader(timetable = timetable, line = line, onDismiss = onDismiss)

            Spacer(modifier = Modifier.height(14.dp))

            if (timetable.hasGroupedSchedule) {
                GroupedTimetableBody(timetable)
            } else {
                // 下一班发车提示
                if (!timetable.nextDeparture.isNullOrEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = vectorResource(Res.drawable.ic_clock),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(LineRes.string.line_timetable_next, timetable.nextDeparture.toString(), timetable.nextDepartureSource ?: stringResource(LineRes.string.line_timetable_predicted)),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                }

                if (timetable.hasForecastHistoryTabs) {
                    var selectedTab by rememberSaveable(timetable.lineId) { mutableStateOf(0) }
                    TimetableTabRow(selectedTab = selectedTab, onSelect = { selectedTab = it })
                    Spacer(modifier = Modifier.height(12.dp))
                    if (selectedTab == 0) {
                        ForecastTabBody(timetable)
                    } else {
                        HistoryTabBody(timetable)
                    }
                } else {
                    LegacyTimetableBody(timetable)
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

/**
 * 规则分组时刻表：顶部摘要卡（下一班预计 + 计划/推算说明）+ 可折叠分组卡片。
 * 当前分组（isCurrentGroup）默认展开并高亮；高峰分组带 M3 SuggestionChip 徽章；
 * 停发班次删除线 + 徽标文案；带备注的班次点击弹出说明。
 */
@Composable
private fun GroupedTimetableBody(timetable: LineTimetable) {
    var noteDetail by remember { mutableStateOf<String?>(null) }
    if (timetable.nextDepartureTime != null || timetable.isPlannedSchedule) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("timetable_grouped_summary")
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                timetable.nextDepartureTime?.let { next ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = vectorResource(Res.drawable.ic_clock),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(LineRes.string.line_timetable_grouped_next, next),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                }
                Text(
                    text = stringResource(
                        if (timetable.isPlannedSchedule) LineRes.string.line_timetable_grouped_planned
                        else LineRes.string.line_timetable_grouped_estimated
                    ),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                )
            }
        }
        Spacer(modifier = Modifier.height(14.dp))
    }

    val expanded = remember(timetable.lineId, timetable.groups) { mutableStateMapOf<Int, Boolean>() }
    val hasCurrentGroup = timetable.groups.any { it.isCurrentGroup }
    timetable.groups.forEachIndexed { groupIndex, group ->
        val isExpanded = expanded[groupIndex] ?: (group.isCurrentGroup || (!hasCurrentGroup && groupIndex == 0))
        val toggle = { expanded[groupIndex] = !isExpanded }
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = if (group.isCurrentGroup) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            border = if (group.isCurrentGroup) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("timetable_group_$groupIndex")
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { toggle() },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = group.title,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        group.peakLabel?.let { peak ->
                            SuggestionChip(
                                onClick = { toggle() },
                                label = { Text(text = peak, fontSize = 11.sp) },
                                modifier = Modifier.testTag("timetable_peak_badge_$groupIndex")
                            )
                        }
                    }
                    Text(
                        text = stringResource(LineRes.string.line_timetable_grouped_count, group.departures.size),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (isExpanded) {
                    Spacer(modifier = Modifier.height(8.dp))
                    if (group.departures.isEmpty()) {
                        Text(
                            text = stringResource(LineRes.string.line_timetable_no_departures),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        GroupedDepartureGrid(
                            departures = group.departures,
                            groupIndex = groupIndex,
                            onShowNote = { noteDetail = it }
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
    }

    noteDetail?.let { note ->
        AlertDialog(
            onDismissRequest = { noteDetail = null },
            title = { Text(text = stringResource(LineRes.string.line_timetable_note_title)) },
            text = { Text(text = note) },
            confirmButton = {
                TextButton(onClick = { noteDetail = null }) {
                    Text(text = stringResource(Res.string.action_close))
                }
            },
            modifier = Modifier.testTag("timetable_note_dialog")
        )
    }
}

/** 分组时刻表的班次网格：4 列等宽，停发删除线 + 徽标，带备注的班次可点击查看详情 */
@Composable
private fun GroupedDepartureGrid(
    departures: List<TimetableDeparture>,
    groupIndex: Int,
    onShowNote: (String) -> Unit
) {
    val columns = 4
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        departures.withIndex().chunked(columns).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowItems.forEach { indexed ->
                    GroupedDepartureChip(
                        departure = indexed.value,
                        onShowNote = onShowNote,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("timetable_departure_${groupIndex}_${indexed.index}")
                    )
                }
                repeat(columns - rowItems.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun GroupedDepartureChip(
    departure: TimetableDeparture,
    onShowNote: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isCurrent = departure.status == TimetableDepartureStatus.CURRENT
    val isPast = departure.status == TimetableDepartureStatus.PAST
    val container = when {
        isCurrent -> MaterialTheme.colorScheme.primaryContainer
        isPast -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.surface
    }
    val timeColor = when {
        isCurrent -> MaterialTheme.colorScheme.primary
        isPast -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
        else -> MaterialTheme.colorScheme.onSurface
    }
    val note = departure.noteDetail
    val clickModifier = if (note != null) Modifier.clickable { onShowNote(note) } else Modifier
    Surface(
        shape = MaterialTheme.shapes.small,
        color = container,
        modifier = modifier.then(clickModifier)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 5.dp, horizontal = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = departure.time,
                fontSize = 12.sp,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                color = timeColor,
                textDecoration = if (departure.isCancelled) TextDecoration.LineThrough else null,
                textAlign = TextAlign.Center,
                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                maxLines = 1
            )
            departure.badgeText?.let { badge ->
                Text(
                    text = badge,
                    fontSize = 9.sp,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun TimetableHeader(
    timetable: LineTimetable,
    line: BusLineDirection?,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column {
            Text(
                text = stringResource(LineRes.string.line_timetable_title, line?.name ?: timetable.lineName),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = stringResource(LineRes.string.line_timetable_terminals, line?.startStop ?: "", line?.endStop ?: ""),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(onClick = onDismiss) {
            Icon(imageVector = vectorResource(Res.drawable.ic_close), contentDescription = stringResource(Res.string.action_close))
        }
    }
}

/** 主切换页签：今日预测 / 历史班次（H5 顶部灰底白块 + 蓝色下划线） */
@Composable
private fun TimetableTabRow(selectedTab: Int, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(3.dp)
    ) {
        listOf(
            stringResource(LineRes.string.line_timetable_tab_today),
            stringResource(LineRes.string.line_timetable_tab_history)
        ).forEachIndexed { index, label ->
            val selected = index == selectedTab
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) MaterialTheme.colorScheme.surface else Color.Transparent)
                    .clickable { onSelect(index) }
                    .padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = label,
                    fontSize = 15.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .width(28.dp)
                        .height(2.dp)
                        .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                )
            }
        }
    }
}

/** 历史班次下的日期切换：昨天 / 前天 */
@Composable
private fun HistoryDayRow(selectedDay: Int, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .padding(2.dp)
    ) {
        listOf(
            stringResource(LineRes.string.line_timetable_day_yesterday),
            stringResource(LineRes.string.line_timetable_day_before_yesterday)
        ).forEachIndexed { index, label ->
            val selected = index == selectedDay
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (selected) MaterialTheme.colorScheme.surface else Color.Transparent)
                    .clickable { onSelect(index) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ForecastTabBody(timetable: LineTimetable) {
    if (timetable.predictionTips.isNotEmpty()) {
        Text(
            text = timetable.predictionTips,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(10.dp))
    }
    if (timetable.scheduleTags.isNotEmpty()) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                timetable.scheduleTags.forEach { tag ->
                    val line = when {
                        tag.name.isNotBlank() && tag.tip.isNotBlank() -> "${tag.name}：${tag.tip}"
                        else -> tag.name.ifBlank { tag.tip }
                    }
                    Text(
                        text = line,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
    }

    if (!timetable.hasTodayForecast) {
        EmptyTimetableState(stringResource(LineRes.string.line_timetable_empty_forecast))
    } else {
        // 今日预测主内容（线路信息 / 运营时段间隔 / 今日班次表）
        TodayForecastContent(timetable)
    }

    if (timetable.depDesc.isNotEmpty()) {
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = timetable.depDesc,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun HistoryTabBody(timetable: LineTimetable) {
    var selectedDay by rememberSaveable(timetable.lineId) { mutableStateOf(0) }
    HistoryDayRow(selectedDay = selectedDay, onSelect = { selectedDay = it })
    Spacer(modifier = Modifier.height(10.dp))

    val departures = if (selectedDay == 0) timetable.yesterdayDepartures else timetable.beforeYesterdayDepartures
    val segments = if (selectedDay == 0) timetable.yesterdaySegments else timetable.beforeYesterdaySegments

    if (departures.isEmpty() && segments.none { it.departures.isNotEmpty() }) {
        EmptyTimetableState(stringResource(LineRes.string.line_timetable_empty_history))
    } else {
        val groups = remember(timetable, selectedDay) { groupDayDepartures(departures, segments) }
        val expanded = remember(timetable, selectedDay) { mutableStateMapOf<Int, Boolean>() }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            groups.forEachIndexed { index, group ->
                val segment = group.segment
                if (segment == null && groups.size == 1 && group.departures.isNotEmpty()) {
                    // 没有时段信息时直接展示完整网格
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(modifier = Modifier.padding(10.dp)) {
                            DepartureGrid(
                                times = group.departures,
                                chipColor = Color.Transparent,
                                columns = HISTORY_DEPARTURE_COLUMNS
                            )
                        }
                    }
                } else {
                    val isExpanded = expanded[index] == true
                    HistorySegmentItem(
                        segment = segment,
                        departures = group.departures,
                        expanded = isExpanded,
                        onToggle = { expanded[index] = !isExpanded }
                    )
                }
            }
        }
    }

    val historyDesc = timetable.historyDepDesc.ifBlank { timetable.depDesc }
    if (historyDesc.isNotEmpty()) {
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = historyDesc,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun HistorySegmentItem(
    segment: TimetableSegment?,
    departures: List<String>,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = vectorResource(Res.drawable.ic_clock),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = segment?.let { "${it.fromTime}~${it.toTime}" }
                    ?: stringResource(LineRes.string.line_timetable_other_period),
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (segment != null) {
                Spacer(modifier = Modifier.width(6.dp))
                RushBadge(segment.rushType)
            }
            Spacer(modifier = Modifier.weight(1f))
            Icon(
                imageVector = vectorResource(Res.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(18.dp)
                    .rotate(if (expanded) 90f else 0f)
            )
        }
        if (expanded) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            ) {
                Box(modifier = Modifier.padding(10.dp)) {
                    if (departures.isEmpty()) {
                        Text(
                            text = stringResource(LineRes.string.line_timetable_no_departures),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        DepartureGrid(
                            times = departures,
                            chipColor = Color.Transparent,
                            columns = HISTORY_DEPARTURE_COLUMNS
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyTimetableState(text: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 36.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = vectorResource(Res.drawable.ic_directions_bus),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier.size(52.dp)
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = text,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

/** 早/晚高峰小标签（H5：type 1 早高峰，2 晚高峰） */
@Composable
private fun RushBadge(rushType: Int) {
    val label = when (rushType) {
        1 -> stringResource(LineRes.string.line_timetable_rush_morning)
        2 -> stringResource(LineRes.string.line_timetable_rush_evening)
        else -> return
    }
    val color = Color(0xFF2E9D5B)
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, color)
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            color = color,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
        )
    }
}

// ---------------------------------------------------------------------------
// 老版式（无历史页签数据源）与今日预测共用内容
// ---------------------------------------------------------------------------

@Composable
private fun LegacyTimetableBody(timetable: LineTimetable) {
    if (timetable.summaries.isNotEmpty()) {
        SummariesSection(timetable)
    }
    if (timetable.segments.isNotEmpty()) {
        SegmentsIntervalSection(timetable.segments)
    }
    if (timetable.todayDepartures.isNotEmpty()) {
        TodayDeparturesSection(timetable)
    }
    // 昨日实际班次回落
    if (timetable.yesterdayDepartures.isNotEmpty() && timetable.todayDepartures.isEmpty()) {
        Text(
            text = stringResource(LineRes.string.line_timetable_yesterday),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.height(8.dp))
        DepartureGrid(timetable.yesterdayDepartures, chipColor = MaterialTheme.colorScheme.surfaceVariant)
        Spacer(modifier = Modifier.height(14.dp))
    }
    if (timetable.depDesc.isNotEmpty()) {
        Text(
            text = timetable.depDesc,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun TodayForecastContent(timetable: LineTimetable) {
    if (timetable.summaries.isNotEmpty()) {
        SummariesSection(timetable)
    }
    if (timetable.segments.isNotEmpty()) {
        SegmentsIntervalSection(timetable.segments)
    }
    if (timetable.todayDepartures.isNotEmpty()) {
        TodayDeparturesSection(timetable)
    }
}

@Composable
private fun SummariesSection(timetable: LineTimetable) {
    Text(
        text = stringResource(LineRes.string.line_timetable_summary),
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold
    )
    Spacer(modifier = Modifier.height(6.dp))
    timetable.summaries.forEach { item ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = item.title,
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = item.content,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f)
            )
        }
    }
    Spacer(modifier = Modifier.height(14.dp))
}

@Composable
private fun SegmentsIntervalSection(segments: List<TimetableSegment>) {
    Text(
        text = stringResource(LineRes.string.line_timetable_intervals),
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold
    )
    Spacer(modifier = Modifier.height(6.dp))
    segments.forEach { seg ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 3.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${seg.fromTime} – ${seg.toTime}", fontSize = 13.sp)
                RushBadge(seg.rushType)
            }
            Text(
                text = if (seg.intervalTips.isNotEmpty()) seg.intervalTips else if (seg.intervalMinutes > 0) stringResource(LineRes.string.line_timetable_interval_minutes, seg.intervalMinutes) else stringResource(LineRes.string.line_timetable_planned),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
    Spacer(modifier = Modifier.height(14.dp))
}

/** 今日班次高亮：优先上游 currX/currY 指定的当前班次，否则用下一班时刻 */
internal fun LineTimetable.highlightedTodayDeparture(): String? {
    if (currentSegmentIndex >= 0 && currentDepartureIndex >= 0) {
        segments.getOrNull(currentSegmentIndex)?.departures?.getOrNull(currentDepartureIndex)?.let { return it }
    }
    return nextDeparture
}

@Composable
private fun TodayDeparturesSection(timetable: LineTimetable) {
    val groups = remember(timetable) { groupDeparturesBySegment(timetable) }
    val hasSegments = groups.isNotEmpty()
    var sectioned by rememberSaveable(timetable.lineId) { mutableStateOf(true) }
    val highlight = remember(timetable) { timetable.highlightedTodayDeparture() }

    Text(
        text = stringResource(LineRes.string.line_timetable_today_count, timetable.todayDepartures.size),
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold
    )
    if (hasSegments) {
        Spacer(modifier = Modifier.height(8.dp))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = sectioned,
                onClick = { sectioned = true },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                icon = {},
                modifier = Modifier.weight(1f),
                label = {
                    Text(stringResource(LineRes.string.line_timetable_view_segments), fontSize = 12.sp, maxLines = 1)
                }
            )
            SegmentedButton(
                selected = !sectioned,
                onClick = { sectioned = false },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                icon = {},
                modifier = Modifier.weight(1f),
                label = {
                    Text(stringResource(LineRes.string.line_timetable_view_full), fontSize = 12.sp, maxLines = 1)
                }
            )
        }
    }
    Spacer(modifier = Modifier.height(8.dp))
    if (hasSegments) {
        AnimatedContent(
            targetState = sectioned,
            transitionSpec = {
                val direction = if (targetState) 1 else -1
                (slideInHorizontally(animationSpec = tween(durationMillis = 220)) { it / 8 * direction } +
                    fadeIn(animationSpec = tween(durationMillis = 180, delayMillis = 40))) togetherWith
                    (slideOutHorizontally(animationSpec = tween(durationMillis = 180)) { -it / 8 * direction } +
                        fadeOut(animationSpec = tween(durationMillis = 120))) using
                    SizeTransform(clip = false) { _, _ ->
                        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
                    }
            },
            label = "timetable_view_transition"
        ) { isSectioned ->
            if (isSectioned) {
                SectionedDepartures(groups, highlight = highlight)
            } else {
                DepartureGrid(
                    times = timetable.todayDepartures,
                    chipColor = MaterialTheme.colorScheme.surfaceVariant,
                    highlightTime = highlight
                )
            }
        }
    } else {
        DepartureGrid(
            times = timetable.todayDepartures,
            chipColor = MaterialTheme.colorScheme.surfaceVariant,
            highlightTime = highlight
        )
    }
    Spacer(modifier = Modifier.height(14.dp))
}

private const val DEPARTURE_COLUMNS = 6
private const val HISTORY_DEPARTURE_COLUMNS = 3

internal data class DepartureGroup(
    val segment: TimetableSegment?, // null 表示不属于任何运营时段的班次
    val departures: List<String>
)

/**
 * 按运营时段切分今日班次；时段未覆盖到的班次并入「其他时段」，保证一班不丢。
 */
internal fun groupDeparturesBySegment(timetable: LineTimetable): List<DepartureGroup> {
    if (timetable.segments.isEmpty() || timetable.todayDepartures.isEmpty()) return emptyList()
    return groupBySegments(timetable.todayDepartures, timetable.segments)
}

/**
 * 按运营时段切分某一天的班次（昨天 / 前天）；当日无时段信息但有班次时给一个无时段分组。
 */
internal fun groupDayDepartures(departures: List<String>, segments: List<TimetableSegment>): List<DepartureGroup> {
    if (departures.isEmpty() && segments.none { it.departures.isNotEmpty() }) return emptyList()
    if (segments.isEmpty()) {
        return if (departures.isEmpty()) emptyList() else listOf(DepartureGroup(segment = null, departures = departures))
    }
    return groupBySegments(departures, segments)
}

private fun groupBySegments(departures: List<String>, segments: List<TimetableSegment>): List<DepartureGroup> {
    val remaining = departures.toMutableList()
    val groups = segments.map { segment ->
        val picked = if (segment.departures.isNotEmpty()) {
            segment.departures.filter { it in remaining }
        } else {
            remaining.filter { timeInSegment(it, segment) }
        }
        remaining.removeAll(picked.toSet())
        DepartureGroup(segment = segment, departures = picked)
    }.toMutableList()
    if (remaining.isNotEmpty()) {
        groups.add(DepartureGroup(segment = null, departures = remaining.toList()))
    }
    return groups
}

private fun timeInSegment(time: String, segment: TimetableSegment): Boolean {
    val minutes = parseClock(time) ?: return false
    val from = parseClock(segment.fromTime)
    val to = parseClock(segment.toTime)
    return (from == null || minutes >= from) && (to == null || minutes <= to)
}

private fun parseClock(value: String): Int? {
    val parts = value.trim().split(':')
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    return hour * 60 + minute
}

/**
 * 按时段分块展示班次：每块一个运营时段，块内班次等宽网格排列。
 */
@Composable
private fun SectionedDepartures(groups: List<DepartureGroup>, highlight: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        groups.forEach { group ->
            val segment = group.segment
            val countText = stringResource(LineRes.string.line_timetable_segment_count, group.departures.size)
            val intervalText = segment?.let {
                when {
                    it.intervalTips.isNotEmpty() -> it.intervalTips
                    it.intervalMinutes > 0 -> stringResource(LineRes.string.line_timetable_interval_minutes, it.intervalMinutes)
                    else -> stringResource(LineRes.string.line_timetable_planned)
                }
            }
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = segment?.let { "${it.fromTime} – ${it.toTime}" } ?: stringResource(LineRes.string.line_timetable_other_period),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (segment != null) RushBadge(segment.rushType)
                        }
                        Text(
                            text = intervalText?.let { "$countText · $it" } ?: countText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    if (group.departures.isEmpty()) {
                        Text(
                            text = stringResource(LineRes.string.line_timetable_no_departures),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        DepartureGrid(
                            times = group.departures,
                            chipColor = MaterialTheme.colorScheme.surface,
                            highlightTime = highlight
                        )
                    }
                }
            }
        }
    }
}

/**
 * 等宽网格排班次：固定列数 + 行末补位，保证水平、垂直都对齐。
 */
@Composable
private fun DepartureGrid(
    times: List<String>,
    chipColor: Color,
    modifier: Modifier = Modifier,
    columns: Int = DEPARTURE_COLUMNS,
    highlightTime: String? = null
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        times.chunked(columns).forEach { rowTimes ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowTimes.forEach { time ->
                    DepartureChip(
                        text = time,
                        color = chipColor,
                        highlighted = highlightTime != null && time == highlightTime,
                        modifier = Modifier.weight(1f)
                    )
                }
                repeat(columns - rowTimes.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun DepartureChip(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false
) {
    val chipColor = if (highlighted) MaterialTheme.colorScheme.primaryContainer else color
    val textColor = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Surface(
        shape = MaterialTheme.shapes.small,
        color = chipColor,
        modifier = modifier
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
            textAlign = TextAlign.Center,
            color = textColor,
            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 5.dp)
        )
    }
}
