package com.trackr.feature.weather

import com.trackr.core.network.weather.CaiyunVehicleLimitResponse
import com.trackr.core.network.weather.CaiyunWeatherResponse
import com.trackr.core.network.weather.CityCatalog
import com.trackr.core.network.weather.LIFE_INDEX_FIELDS
import com.trackr.core.network.weather.WeatherCity
import com.trackr.core.network.weather.WeatherException
import com.trackr.core.network.weather.WeatherReport
import com.trackr.core.network.weather.WeatherTexts
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 天气页的纯逻辑：时间换算、报告映射、今日限行、初始位置解析与错误文案。
 * 全部是纯函数（不依赖 Android / Compose），`WeatherLogicTest` 直接覆盖。
 */
object WeatherLogic {
    const val DEFAULT_CITY_ID = "076"
    const val CUSTOM_LOCATION_NAME = "自定义位置"
    const val MY_LOCATION_NAME = "我的位置"
    private const val MIN_RANGE_WIDTH = 6f
    private const val MAX_NAME_LENGTH = 30

    val FALLBACK_XIAN_LOCATION = WeatherLocation(
        id = "fallback-xian",
        name = "西安",
        longitude = 108.96799,
        latitude = 34.073274,
    )

    // ---------- 时间 ----------

    private val WEEKDAY_LABELS = listOf(
        DayOfWeek.MONDAY to "周一",
        DayOfWeek.TUESDAY to "周二",
        DayOfWeek.WEDNESDAY to "周三",
        DayOfWeek.THURSDAY to "周四",
        DayOfWeek.FRIDAY to "周五",
        DayOfWeek.SATURDAY to "周六",
        DayOfWeek.SUNDAY to "周日",
    )

    fun timeZoneOf(name: String): TimeZone =
        runCatching { TimeZone.of(name) }.getOrElse { TimeZone.of("Asia/Shanghai") }

    /** 天气接口时区的「今天」（`server_time + tzshift` 按 UTC 取日期），与参考项目 `apiDateKey` 一致。 */
    fun apiDateKey(serverTime: Long, tzshift: Int): String =
        Instant.fromEpochSeconds(serverTime + tzshift).toLocalDateTime(TimeZone.UTC).date.toString()

    fun nextDateKey(dateKey: String): String =
        runCatching { LocalDate.parse(dateKey).plus(1, DateTimeUnit.DAY).toString() }
            .getOrElse { dateKey }

    fun todayKeyOf(weather: CaiyunWeatherResponse): String =
        apiDateKey(weather.serverTime, weather.tzshift)

    /** `12月16日 22:52`（按接口返回的时区）。 */
    fun formatDateTime(epochSeconds: Long, timezone: String): String {
        val local = Instant.fromEpochSeconds(epochSeconds).toLocalDateTime(timeZoneOf(timezone))
        return "${local.monthNumber}月${local.dayOfMonth}日 ${two(local.hour)}:${two(local.minute)}"
    }

    /** 逐小时点的 `HH:00`（ISO 时间带偏移，按接口时区显示）。 */
    fun formatHour(datetime: String, timezone: String): String {
        val instant = parseInstantOrNull(datetime) ?: return fallbackHour(datetime)
        val local = instant.toLocalDateTime(timeZoneOf(timezone))
        return "${two(local.hour)}:00"
    }

    fun formatWeekday(datetime: String, timezone: String): String {
        val dayOfWeek = parseInstantOrNull(datetime)
            ?.toLocalDateTime(timeZoneOf(timezone))
            ?.dayOfWeek
            ?: runCatching { LocalDate.parse(datetime.take(10)).dayOfWeek }.getOrNull()
            ?: return ""
        return WEEKDAY_LABELS.firstOrNull { it.first == dayOfWeek }?.second.orEmpty()
    }

    private fun fallbackHour(datetime: String): String {
        val hour = datetime.substringAfter('T', "").take(2)
        return if (hour.length == 2 && hour.all { it.isDigit() }) "$hour:00" else "--:00"
    }

    private fun two(value: Int): String = value.toString().padStart(2, '0')

    private fun parseInstantOrNull(datetime: String): Instant? =
        runCatching { Instant.parse(datetime) }.getOrNull()

    private fun dayShortLabel(dateKey: String, todayKey: String, tomorrowKey: String): String = when (dateKey) {
        todayKey -> "今天"
        tomorrowKey -> "明天"
        else -> dateKey.drop(5).replace('-', '/')
    }

    // ---------- 报告映射 ----------

    fun mapReport(report: WeatherReport): WeatherReportUi {
        val weather = report.weather
        return WeatherReportUi(
            current = mapCurrent(weather),
            alerts = weather.result.alert.content.map { alert ->
                AlertUi(
                    title = alert.title,
                    description = alert.description,
                    sourceLine = listOf(alert.source, alert.status)
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                )
            },
            hourlyDescription = weather.result.hourly.description,
            hourly = mapHourly(weather),
            daily = mapDaily(weather),
            life = mapLifeIndices(report),
        )
    }

    private fun mapCurrent(weather: CaiyunWeatherResponse): CurrentWeatherUi {
        val realtime = weather.result.realtime
        val meta = WeatherTexts.skycon(realtime.skycon)
        val quality = realtime.airQuality
        val keypoint = weather.result.forecastKeypoint.ifBlank { weather.result.hourly.description }
        return CurrentWeatherUi(
            icon = meta.icon,
            condition = meta.label,
            temperature = WeatherTexts.roundTemperature(realtime.temperature),
            feelsLike = WeatherTexts.roundTemperature(realtime.apparentTemperature),
            keypoint = keypoint,
            humidity = WeatherTexts.formatHumidity(realtime.humidity),
            windSpeed = WeatherTexts.formatWindSpeed(realtime.wind.speed),
            windDirection = WeatherTexts.windDirection(realtime.wind.direction),
            aqi = quality.aqi.chn,
            aqiDescription = quality.description.chn.ifBlank { "—" },
            aqiTone = WeatherTexts.aqiTone(quality.aqi.chn),
            visibility = WeatherTexts.formatVisibility(realtime.visibility),
            updatedAt = formatDateTime(weather.serverTime, weather.timezone),
        )
    }

    private fun mapHourly(weather: CaiyunWeatherResponse): List<HourlyPointUi> {
        val hourly = weather.result.hourly
        val timezone = weather.timezone
        val todayKey = todayKeyOf(weather)
        val tomorrowKey = nextDateKey(todayKey)
        val tempByTime = hourly.temperature.associate { it.datetime to it.value }
        val skyByTime = hourly.skycon.associate { it.datetime to it.value }
        val rainByTime = hourly.precipitation.associate { it.datetime to it.value }

        return hourly.temperature
            .filter { point ->
                val instant = parseInstantOrNull(point.datetime) ?: return@filter false
                instant.epochSeconds + 3_600L > weather.serverTime
            }
            .take(12)
            .mapIndexed { index, point ->
                val dateKey = point.datetime.take(10)
                val meta = WeatherTexts.skycon(skyByTime[point.datetime])
                val rain = rainByTime[point.datetime]
                HourlyPointUi(
                    hourLabel = if (index == 0) "" else formatHour(point.datetime, timezone),
                    isNow = index == 0,
                    dayLabel = dayShortLabel(dateKey, todayKey, tomorrowKey),
                    icon = meta.icon,
                    temperature = WeatherTexts.formatDegrees(point.value ?: tempByTime[point.datetime] ?: 0.0),
                    rain = rain?.takeIf { it > 0.005 }?.let { "💧${formatOneDecimal(it)}mm" },
                )
            }
    }

    private fun mapDaily(weather: CaiyunWeatherResponse): List<DailyPointUi> {
        val daily = weather.result.daily
        val timezone = weather.timezone
        val todayKey = todayKeyOf(weather)
        val tomorrowKey = nextDateKey(todayKey)
        val skyByDate = daily.skycon.associate { it.date.take(10) to it.value }
        val allDays = daily.temperature.map { item ->
            DailyItem(
                date = item.date,
                dateKey = item.date.take(10),
                min = min(item.min, item.max),
                max = max(item.min, item.max),
                skycon = skyByDate[item.date.take(10)].orEmpty(),
            )
        }
        val upcoming = allDays.filter { it.dateKey >= todayKey }
        val days = (if (upcoming.isEmpty()) allDays else upcoming).take(7)
        if (days.isEmpty()) return emptyList()

        val minAll = days.minOf { it.min }
        val maxAll = days.maxOf { it.max }
        val span = (maxAll - minAll).takeIf { it > 0.0 } ?: 1.0

        return days.map { day ->
            val meta = WeatherTexts.skycon(day.skycon)
            val label = when (day.dateKey) {
                todayKey -> "今天"
                tomorrowKey -> "明天"
                else -> formatWeekday(day.date, timezone).ifBlank { day.dateKey.drop(5).replace('-', '/') }
            }
            val left = ((day.min - minAll) / span * 100.0).toFloat().coerceIn(0f, 100f)
            val rawWidth = max(((day.max - day.min) / span * 100.0).toFloat(), MIN_RANGE_WIDTH)
            val width = min(rawWidth, 100f - left)
            DailyPointUi(
                dayLabel = label,
                dateLabel = day.dateKey.drop(5).replace('-', '/'),
                icon = meta.icon,
                condition = meta.label,
                low = WeatherTexts.formatDegrees(day.min),
                high = WeatherTexts.formatDegrees(day.max),
                rangeLeft = left,
                rangeWidth = width,
            )
        }
    }

    private fun mapLifeIndices(report: WeatherReport): LifeIndicesUi {
        val result = report.lifeIndices.result
        val items = mutableListOf<LifeIndexUi>()
        var dateLabel = ""
        for (field in LIFE_INDEX_FIELDS) {
            val entry = result.entriesOf(field).firstOrNull() ?: continue
            if (dateLabel.isEmpty()) dateLabel = entry.datetime.take(10)
            items += LifeIndexUi(
                field = field,
                label = WeatherTexts.lifeIndexLabel(field),
                icon = WeatherTexts.lifeIndexIcon(field),
                level = entry.level,
                desc = entry.desc,
                detail = entry.detail,
            )
        }
        return LifeIndicesUi(dateLabel = dateLabel, items = items)
    }

    // ---------- 今日限行 ----------

    /**
     * 按天气接口时区的「今天」从限行数组里取当天条目（与参考项目 `renderVehicleLimit` 一致）：
     * 没有当天条目 → 当地暂无今日限行信息；有条目但 limits 为空 → 今日不限行。
     */
    fun buildVehicleLimitUi(
        payload: CaiyunVehicleLimitResponse,
        fallbackCityName: String,
        todayKey: String,
    ): VehicleLimitUi {
        val day = payload.result.firstOrNull { it.date == todayKey }
            ?: return VehicleLimitUi(
                cityName = fallbackCityName,
                date = todayKey,
                emptyReason = VehicleEmptyReason.NO_TODAY_INFO,
            )
        val rules = day.limits.map { rule ->
            VehicleLimitRuleUi(
                limitNumber = WeatherTexts.formatLimitNumber(rule.limitNumber),
                limitTime = rule.limitTime,
                limitArea = rule.limitArea,
                limitRule = rule.limitRule,
            )
        }
        return VehicleLimitUi(
            cityName = day.cityName.ifBlank { fallbackCityName },
            date = day.date,
            rules = rules,
            emptyReason = if (rules.isEmpty()) VehicleEmptyReason.FREE_TODAY else null,
        )
    }

    // ---------- 初始位置 ----------

    fun WeatherCity.toLocation(): WeatherLocation = WeatherLocation(
        id = id,
        name = name,
        longitude = lng,
        latitude = lat,
    )

    /**
     * 对应参考项目 `getInitialLocation`：
     * 1. `cityId` 能命中本地城市 → 用本地坐标；
     * 2. `lng`/`lat` 合法 → 有 `name` 用 `name`，否则匹配附近城市，再否则「自定义位置」并异步解析名称；
     * 3. 都没有 → 默认西安（`076`）。
     */
    fun resolveInitialLocation(catalog: CityCatalog, args: WeatherArgs): WeatherLocation {
        val cityId = args.cityId.trim()
        if (cityId.isNotEmpty()) {
            catalog.byId(cityId)?.let { return it.toLocation() }
        }
        val lng = args.lng
        val lat = args.lat
        if (lng != null && lat != null && lng.isFinite() && lat.isFinite() && lng in -180.0..180.0 && lat in -90.0..90.0) {
            val name = args.name.trim().take(MAX_NAME_LENGTH)
            if (name.isNotEmpty()) {
                return WeatherLocation(id = "custom", name = name, longitude = lng, latitude = lat)
            }
            val matching = catalog.nearest(lng, lat)
            if (matching != null) {
                return WeatherLocation(id = "custom", name = matching.name, longitude = lng, latitude = lat)
            }
            return WeatherLocation(
                id = "custom",
                name = CUSTOM_LOCATION_NAME,
                longitude = lng,
                latitude = lat,
                needsLabel = true,
            )
        }
        return catalog.byId(DEFAULT_CITY_ID)?.toLocation()
            ?: catalog.cities.firstOrNull { it.name == "西安" }?.toLocation()
            ?: catalog.cities.firstOrNull()?.toLocation()
            ?: FALLBACK_XIAN_LOCATION
    }

    /** 定位结果回来时确认用户还没切到别的位置（避免旧请求覆盖新选择）。 */
    fun isSameLocation(current: WeatherLocation?, location: WeatherLocation): Boolean =
        current != null &&
            current.id == location.id &&
            abs(current.longitude - location.longitude) < 1e-9 &&
            abs(current.latitude - location.latitude) < 1e-9

    /** 选中城市对应的本地城市 id（不在城市表里返回 null），用于城市列表高亮。 */
    fun selectedCityId(catalog: CityCatalog, location: WeatherLocation?): String? {
        val id = location?.id ?: return null
        return catalog.byId(id)?.id
    }

    // ---------- 文案与数值 ----------

    /** 等价 JS `Number.prototype.toFixed(1)`：始终保留一位小数。 */
    fun formatOneDecimal(value: Double): String {
        val scaled = (value * 10.0).roundToInt()
        val whole = scaled / 10
        val decimal = abs(scaled % 10)
        return "$whole.$decimal"
    }

    fun weatherErrorMessage(error: Throwable): String = when (error) {
        is WeatherException.Http -> "请求失败（HTTP ${error.status}）"
        is WeatherException.Api -> "天气服务暂时不可用，请稍后重试"
        is WeatherException.Configuration -> error.message?.takeIf { it.isNotBlank() } ?: "服务配置缺失"
        is WeatherException.InvalidResponse -> "接口返回数据格式不正确"
        is WeatherException.Network -> "网络异常，请检查网络后重试"
        else -> error.message?.takeIf { it.isNotBlank() } ?: "加载失败，请稍后重试"
    }

    private data class DailyItem(
        val date: String,
        val dateKey: String,
        val min: Double,
        val max: Double,
        val skycon: String,
    )
}
