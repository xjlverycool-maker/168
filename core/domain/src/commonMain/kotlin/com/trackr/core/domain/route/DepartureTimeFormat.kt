package com.trackr.core.domain.route

import com.trackr.core.model.DepartureTimeOption
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.number
import kotlin.time.Instant

/** 预约出发时间拆出的本地日期 / 时刻（目标城市时区） */
data class ScheduledDateParts(
    val date: String,
    val time: String,
    val hour: Int,
    val minute: Int
)

/**
 * 预约出发时间格式化（纯函数，commonMain）：
 * - 高德公交算路要求 `date = yyyy-MM-dd`、`time = HH:mm`，按目标城市本地时间（默认中国标准时间 `Asia/Shanghai`）计算；
 * - 界面胶囊 / 弹层用 [displayLabel] 与 [quickDayOffset]，支持今天 / 明天 / 后天与未来 7 天。
 */
object DepartureTimeFormat {

    /** 目标城市本地时区（高德算路时间参数按此转换，不依赖设备时区） */
    val CHINA_TIME_ZONE: TimeZone = TimeZone.of("Asia/Shanghai")

    /** 预约最多支持未来多少天（含今天共 7 天） */
    const val MAX_FUTURE_DAYS: Int = 6

    private fun localDateTime(epochMillis: Long, zone: TimeZone): LocalDateTime =
        Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(zone)

    private fun twoDigits(value: Int): String = if (value < 10) "0$value" else value.toString()

    /** `yyyy-MM-dd` */
    fun formatDate(epochMillis: Long, zone: TimeZone = CHINA_TIME_ZONE): String {
        val local = localDateTime(epochMillis, zone)
        return "${local.year}-${twoDigits(local.month.number)}-${twoDigits(local.day)}"
    }

    /** `HH:mm` */
    fun formatTime(epochMillis: Long, zone: TimeZone = CHINA_TIME_ZONE): String {
        val local = localDateTime(epochMillis, zone)
        return "${twoDigits(local.hour)}:${twoDigits(local.minute)}"
    }

    /** 拆成高德 Web / SDK 需要的 `date`、`time` 与小时（供 nightflag 用） */
    fun toDateParts(epochMillis: Long, zone: TimeZone = CHINA_TIME_ZONE): ScheduledDateParts {
        val local = localDateTime(epochMillis, zone)
        return ScheduledDateParts(
            date = "${local.year}-${twoDigits(local.month.number)}-${twoDigits(local.day)}",
            time = "${twoDigits(local.hour)}:${twoDigits(local.minute)}",
            hour = local.hour,
            minute = local.minute
        )
    }

    /** 指定时刻所在的目标时区本地日期 */
    fun localDate(epochMillis: Long, zone: TimeZone = CHINA_TIME_ZONE): LocalDate =
        localDateTime(epochMillis, zone).date

    /** 相对今天偏移 [dayOffset] 天（0..6）的本地日期 */
    fun dateForDayOffset(
        nowMillis: Long,
        dayOffset: Int,
        zone: TimeZone = CHINA_TIME_ZONE
    ): LocalDate = localDate(nowMillis, zone)
        .plus(dayOffset.coerceIn(0, MAX_FUTURE_DAYS), DateTimeUnit.DAY)

    /** 把「今天 + [dayOffset] 天」的 [hour]:[minute] 合成为 UTC epoch 毫秒 */
    fun epochMillisFor(
        nowMillis: Long,
        dayOffset: Int,
        hour: Int,
        minute: Int,
        zone: TimeZone = CHINA_TIME_ZONE
    ): Long = epochMillisFor(dateForDayOffset(nowMillis, dayOffset, zone), hour, minute, zone)

    /** 把具体本地日期 [date] 的 [hour]:[minute] 合成为 UTC epoch 毫秒 */
    fun epochMillisFor(
        date: LocalDate,
        hour: Int,
        minute: Int,
        zone: TimeZone = CHINA_TIME_ZONE
    ): Long {
        val time = LocalTime(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
        return LocalDateTime(date, time).toInstant(zone).toEpochMilliseconds()
    }

    /** 日期短标签：`12月28日`（「选日期」胶囊选中后展示） */
    fun dateLabel(date: LocalDate): String = "${date.month.number}月${date.day}日"

    /**
     * Material 3 `DatePicker` 约定：`selectedDateMillis` 为所选日期在 UTC 的零点毫秒。
     * 本地日期 → DatePicker 的 UTC 毫秒。
     */
    fun utcPickerMillisForDate(date: LocalDate): Long =
        LocalDateTime(date, LocalTime(0, 0)).toInstant(TimeZone.UTC).toEpochMilliseconds()

    /** Material 3 `DatePicker` 的 UTC 零点毫秒 → 本地日期 */
    fun dateFromUtcPickerMillis(utcMillis: Long): LocalDate =
        Instant.fromEpochMilliseconds(utcMillis).toLocalDateTime(TimeZone.UTC).date

    /** 预约时间相对今天的天数差：0 = 今天，1 = 明天，2 = 后天；其它返回 null */
    fun quickDayOffset(epochMillis: Long, nowMillis: Long, zone: TimeZone = CHINA_TIME_ZONE): Int? {
        val today = localDateTime(nowMillis, zone).date
        val targetDate = localDateTime(epochMillis, zone).date
        for (offset in 0..MAX_FUTURE_DAYS) {
            if (today.plus(offset, DateTimeUnit.DAY) == targetDate) return offset
        }
        return null
    }

    /** 胶囊标签：`现在出发` / `今天 08:30 出发` / `明天 08:30 出发` / `12月26日 08:30 出发` */
    fun displayLabel(
        option: DepartureTimeOption,
        nowMillis: Long,
        zone: TimeZone = CHINA_TIME_ZONE
    ): String = when (option) {
        DepartureTimeOption.Now -> "现在出发"
        is DepartureTimeOption.Scheduled -> {
            val local = localDateTime(option.epochMillis, zone)
            val today = localDateTime(nowMillis, zone).date
            val dayLabel = when {
                local.date == today -> "今天"
                local.date == today.plus(1, DateTimeUnit.DAY) -> "明天"
                local.date == today.plus(2, DateTimeUnit.DAY) -> "后天"
                else -> "${local.month.number}月${local.day}日"
            }
            "$dayLabel ${twoDigits(local.hour)}:${twoDigits(local.minute)} 出发"
        }
    }
}
