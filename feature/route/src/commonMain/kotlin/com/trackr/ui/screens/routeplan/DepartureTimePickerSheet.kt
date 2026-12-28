package com.trackr.ui.screens.routeplan

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.trackr.core.designsystem.component.TrackrBottomSheet
import com.trackr.core.designsystem.icon.TrackrIcons
import com.trackr.core.domain.route.DepartureTimeFormat
import com.trackr.core.model.DepartureTimeOption
import com.trackr.ui.animation.LocalAnimationEnabled
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

/** 顶部日期快捷选项：现在出发 / 今天 / 明天 / 后天 / 指定日期 */
private sealed interface DepartureDateSelection {
    data object Now : DepartureDateSelection
    data class DayOffset(val offset: Int) : DepartureDateSelection
    data class Picked(val date: LocalDate) : DepartureDateSelection
}

/**
 * 出发时间选择弹层（Material 3 标准组件）：
 * - 顶部 FilterChip 快捷日期：现在出发 / 今天 / 明天 / 后天 / 选日期（M3 DatePickerDialog，限未来 7 天）；
 * - 选中「今天 / 明天 / 后天 / 指定日期」时用 [AnimatedVisibility] 展开原生 [TimePicker]（表盘），
 *   标题栏右侧可一键切换 [TimeInput]（键盘输入）；
 * - 选中「现在出发」时只显示简洁提示，保持弹窗紧凑；
 * - 底部为 M3 规范的「取消 / 确定」，确认后通过 [onConfirm] 回传 [DepartureTimeOption]，由 ViewModel 自动重新算路。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun DepartureTimePickerSheet(
    initialOption: DepartureTimeOption,
    onDismiss: () -> Unit,
    onConfirm: (DepartureTimeOption) -> Unit
) {
    val nowMillis = remember { Clock.System.now().toEpochMilliseconds() }
    val zone = DepartureTimeFormat.CHINA_TIME_ZONE
    val today = remember(nowMillis) { DepartureTimeFormat.localDate(nowMillis, zone) }
    val maxDate = remember(today) { today.plus(DepartureTimeFormat.MAX_FUTURE_DAYS, DateTimeUnit.DAY) }
    val initialScheduled = initialOption as? DepartureTimeOption.Scheduled
    val initialLocal = remember(initialScheduled) {
        initialScheduled?.let { Instant.fromEpochMilliseconds(it.epochMillis).toLocalDateTime(zone) }
    }

    // 默认时间：已有预约沿用原时刻；否则按当前时间顺延 15 分钟
    val defaultTime = remember(nowMillis, initialLocal) {
        if (initialLocal != null) {
            initialLocal.hour to initialLocal.minute
        } else {
            val nowLocal = Instant.fromEpochMilliseconds(nowMillis).toLocalDateTime(zone)
            val totalMinutes = nowLocal.hour * 60 + nowLocal.minute + 15
            (totalMinutes / 60) % 24 to (totalMinutes % 60)
        }
    }
    val timePickerState = rememberTimePickerState(
        initialHour = defaultTime.first,
        initialMinute = defaultTime.second,
        is24Hour = true
    )

    var selection by remember(initialOption) {
        mutableStateOf(initialSelection(initialScheduled, nowMillis, today, maxDate))
    }
    var useInputMode by remember(initialOption) { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }

    val selectedDate: LocalDate? = when (val current = selection) {
        DepartureDateSelection.Now -> null
        is DepartureDateSelection.DayOffset -> today.plus(current.offset, DateTimeUnit.DAY)
        is DepartureDateSelection.Picked -> current.date
    }
    val selectedEpochMillis = selectedDate?.let {
        DepartureTimeFormat.epochMillisFor(it, timePickerState.hour, timePickerState.minute, zone)
    }
    val isScheduled = selectedDate != null
    val scheduledLabel = selectedEpochMillis
        ?.let { DepartureTimeFormat.displayLabel(DepartureTimeOption.Scheduled(it), nowMillis, zone) }
        .orEmpty()
    val isPastToday = isScheduled && selectedDate == today && selectedEpochMillis != null && selectedEpochMillis <= nowMillis
    val animationsEnabled = LocalAnimationEnabled.current

    TrackrBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
                .testTag("departure_time_sheet")
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = TrackrIcons.Clock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = "出发时间",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(modifier = Modifier.height(12.dp))

            // 顶部日期快捷栏（M3 FilterChip 组）
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("departure_date_quick_row"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                DepartureDateChip(
                    label = "现在出发",
                    selected = selection is DepartureDateSelection.Now,
                    tag = "departure_quick_now",
                    onClick = { selection = DepartureDateSelection.Now }
                )
                listOf("今天", "明天", "后天").forEachIndexed { offset, label ->
                    DepartureDateChip(
                        label = label,
                        selected = (selection as? DepartureDateSelection.DayOffset)?.offset == offset,
                        tag = "departure_quick_${listOf("today", "tomorrow", "day_after")[offset]}",
                        onClick = {
                            // 从「现在出发」切到明天 / 后天时给一个常用通勤时刻 08:30；已手动设定的时刻保持不变
                            if (selection is DepartureDateSelection.Now && offset > 0) {
                                timePickerState.hour = 8
                                timePickerState.minute = 30
                            }
                            selection = DepartureDateSelection.DayOffset(offset)
                        }
                    )
                }
                val pickedLabel = (selection as? DepartureDateSelection.Picked)
                    ?.let { DepartureTimeFormat.dateLabel(it.date) }
                    ?: "选日期"
                DepartureDateChip(
                    label = pickedLabel,
                    selected = selection is DepartureDateSelection.Picked,
                    tag = "departure_quick_pick_date",
                    leadingIcon = {
                        Icon(
                            imageVector = TrackrIcons.Calendar,
                            contentDescription = null,
                            modifier = Modifier.size(FilterChipDefaults.IconSize)
                        )
                    },
                    onClick = { showDatePicker = true }
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // 现在出发：不展示冗余表盘，仅给出一句说明，保持弹层紧凑
            AnimatedVisibility(
                visible = !isScheduled,
                enter = if (animationsEnabled) fadeIn() else EnterTransition.None,
                exit = if (animationsEnabled) fadeOut() else ExitTransition.None
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("departure_now_hint")
                ) {
                    Text(
                        text = "将按当前实时路况与在途车辆规划最快路线",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                    )
                }
            }

            // 预约出发：展开 M3 原生表盘 / 键盘输入
            AnimatedVisibility(
                visible = isScheduled,
                enter = if (animationsEnabled) fadeIn() else EnterTransition.None,
                exit = if (animationsEnabled) fadeOut() else ExitTransition.None
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = scheduledLabel,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("departure_time_summary")
                        )
                        IconButton(
                            onClick = { useInputMode = !useInputMode },
                            modifier = Modifier.testTag("btn_toggle_time_input")
                        ) {
                            Icon(
                                imageVector = if (useInputMode) TrackrIcons.Clock else TrackrIcons.Edit,
                                contentDescription = if (useInputMode) "切换表盘选择" else "切换键盘输入",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    AnimatedContent(
                        targetState = useInputMode,
                        transitionSpec = {
                            if (animationsEnabled) {
                                fadeIn(androidx.compose.animation.core.tween(180)) togetherWith
                                    fadeOut(androidx.compose.animation.core.tween(120))
                            } else {
                                EnterTransition.None togetherWith ExitTransition.None
                            }
                        },
                        label = "departureTimeInputMode",
                        modifier = Modifier.fillMaxWidth()
                    ) { inputMode ->
                        if (inputMode) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("departure_time_input"),
                                contentAlignment = Alignment.Center
                            ) {
                                TimeInput(state = timePickerState)
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("departure_time_dial"),
                                contentAlignment = Alignment.Center
                            ) {
                                TimePicker(state = timePickerState)
                            }
                        }
                    }

                    AnimatedVisibility(visible = isPastToday) {
                        Text(
                            text = "所选时间早于当前时刻，确认后将按「现在出发」规划",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .testTag("departure_past_hint")
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // 底部操作栏：M3 规范「取消 / 确定」
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("btn_cancel_departure_time")
                ) {
                    Text("取消")
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(
                    onClick = {
                        val option = when {
                            !isScheduled -> DepartureTimeOption.Now
                            // 今天且时间已过：自动对齐到当前时刻（按现在出发规划）
                            isPastToday -> DepartureTimeOption.Now
                            else -> {
                                val epoch = selectedEpochMillis
                                if (epoch != null) {
                                    DepartureTimeOption.Scheduled(epoch)
                                } else {
                                    DepartureTimeOption.Now
                                }
                            }
                        }
                        onConfirm(option)
                    },
                    modifier = Modifier.testTag("btn_confirm_departure_time")
                ) {
                    Text("确定")
                }
            }
        }
    }

    if (showDatePicker) {
        val pickerInitialDate = selectedDate ?: today
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = DepartureTimeFormat.utcPickerMillisForDate(pickerInitialDate),
            yearRange = today.year..maxDate.year,
            selectableDates = remember(today, maxDate) { RangeSelectableDates(today, maxDate) }
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis
                            ?.let(DepartureTimeFormat::dateFromUtcPickerMillis)
                            ?.let { selection = DepartureDateSelection.Picked(it) }
                        showDatePicker = false
                    },
                    modifier = Modifier.testTag("btn_confirm_date_picker")
                ) {
                    Text("确定")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDatePicker = false },
                    modifier = Modifier.testTag("btn_cancel_date_picker")
                ) {
                    Text("取消")
                }
            }
        ) {
            DatePicker(
                state = datePickerState,
                modifier = Modifier.testTag("departure_date_picker")
            )
        }
    }
}

private fun initialSelection(
    initialScheduled: DepartureTimeOption.Scheduled?,
    nowMillis: Long,
    today: LocalDate,
    maxDate: LocalDate
): DepartureDateSelection {
    if (initialScheduled == null) return DepartureDateSelection.Now
    return when (val offset = DepartureTimeFormat.quickDayOffset(initialScheduled.epochMillis, nowMillis)) {
        0, 1, 2 -> DepartureDateSelection.DayOffset(offset)
        else -> {
            val date = DepartureTimeFormat.localDate(initialScheduled.epochMillis)
            if (date >= today && date <= maxDate) {
                DepartureDateSelection.Picked(date)
            } else {
                DepartureDateSelection.DayOffset(0)
            }
        }
    }
}

@Composable
private fun DepartureDateChip(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
    leadingIcon: (@Composable () -> Unit)? = null
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(text = label, style = MaterialTheme.typography.labelLarge) },
        leadingIcon = leadingIcon,
        modifier = Modifier.testTag(tag)
    )
}

/** M3 DatePicker 可选范围：今天起未来 7 天（含今天），按 UTC 零点毫秒判定 */
@Stable
private class RangeSelectableDates(
    private val minDate: LocalDate,
    private val maxDate: LocalDate
) : SelectableDates {
    override fun isSelectableDate(utcTimeMillis: Long): Boolean {
        val date = DepartureTimeFormat.dateFromUtcPickerMillis(utcTimeMillis)
        return date >= minDate && date <= maxDate
    }

    override fun isSelectableYear(year: Int): Boolean = year in minDate.year..maxDate.year
}
