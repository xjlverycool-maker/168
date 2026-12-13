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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trackr.core.designsystem.component.TrackrBottomSheet
import com.trackr.core.designsystem.resources.Res
import com.trackr.core.designsystem.resources.action_close
import com.trackr.core.designsystem.resources.ic_clock
import com.trackr.core.designsystem.resources.ic_close
import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.LineTimetable
import com.trackr.core.model.TimetableSegment
import com.trackr.feature.line.resources.Res as LineRes
import com.trackr.feature.line.resources.line_timetable_interval_minutes
import com.trackr.feature.line.resources.line_timetable_intervals
import com.trackr.feature.line.resources.line_timetable_next
import com.trackr.feature.line.resources.line_timetable_no_departures
import com.trackr.feature.line.resources.line_timetable_other_period
import com.trackr.feature.line.resources.line_timetable_planned
import com.trackr.feature.line.resources.line_timetable_predicted
import com.trackr.feature.line.resources.line_timetable_segment_count
import com.trackr.feature.line.resources.line_timetable_summary
import com.trackr.feature.line.resources.line_timetable_terminals
import com.trackr.feature.line.resources.line_timetable_title
import com.trackr.feature.line.resources.line_timetable_today_count
import com.trackr.feature.line.resources.line_timetable_view_full
import com.trackr.feature.line.resources.line_timetable_view_segments
import com.trackr.feature.line.resources.line_timetable_yesterday
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource

/**
 * 发车时刻表 BottomSheet 弹窗（基于 TrackrBottomSheet 统一规范封装）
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

            Spacer(modifier = Modifier.height(14.dp))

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

            // 线路信息（票价、运营时间、里程等）
            if (timetable.summaries.isNotEmpty()) {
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

            // 发车分块间隔（如高峰 8 分钟，平峰 15 分钟）
            if (timetable.segments.isNotEmpty()) {
                Text(
                    text = stringResource(LineRes.string.line_timetable_intervals),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(6.dp))
                timetable.segments.forEach { seg ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("${seg.fromTime} – ${seg.toTime}", fontSize = 13.sp)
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

            // 今日计划班次
            if (timetable.todayDepartures.isNotEmpty()) {
                val groups = remember(timetable) { groupDeparturesBySegment(timetable) }
                val hasSegments = groups.isNotEmpty()
                var sectioned by rememberSaveable(timetable.lineId) { mutableStateOf(true) }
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
                            SectionedDepartures(groups)
                        } else {
                            DepartureGrid(timetable.todayDepartures, chipColor = MaterialTheme.colorScheme.surfaceVariant)
                        }
                    }
                } else {
                    DepartureGrid(timetable.todayDepartures, chipColor = MaterialTheme.colorScheme.surfaceVariant)
                }
                Spacer(modifier = Modifier.height(14.dp))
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

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

private const val DEPARTURE_COLUMNS = 6

internal data class DepartureGroup(
    val segment: TimetableSegment?, // null 表示不属于任何运营时段的班次
    val departures: List<String>
)

/**
 * 按运营时段切分今日班次；时段未覆盖到的班次并入「其他时段」，保证一班不丢。
 */
internal fun groupDeparturesBySegment(timetable: LineTimetable): List<DepartureGroup> {
    if (timetable.segments.isEmpty() || timetable.todayDepartures.isEmpty()) return emptyList()
    val remaining = timetable.todayDepartures.toMutableList()
    val groups = timetable.segments.map { segment ->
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
private fun SectionedDepartures(groups: List<DepartureGroup>) {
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
                        Text(
                            text = segment?.let { "${it.fromTime} – ${it.toTime}" } ?: stringResource(LineRes.string.line_timetable_other_period),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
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
                        DepartureGrid(group.departures, chipColor = MaterialTheme.colorScheme.surface)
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
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        times.chunked(DEPARTURE_COLUMNS).forEach { rowTimes ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowTimes.forEach { time ->
                    DepartureChip(
                        text = time,
                        color = chipColor,
                        modifier = Modifier.weight(1f)
                    )
                }
                repeat(DEPARTURE_COLUMNS - rowTimes.size) {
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
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = color,
        modifier = modifier
    ) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 5.dp)
        )
    }
}
