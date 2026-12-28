package com.trackr.feature.weather

import com.trackr.core.network.weather.CaiyunLifeIndexResponse
import com.trackr.core.network.weather.CaiyunVehicleLimitResponse
import com.trackr.core.network.weather.CaiyunWeatherResponse
import com.trackr.core.network.weather.CityCatalog
import com.trackr.core.network.weather.DailyAstro
import com.trackr.core.network.weather.LIFE_INDEX_FIELDS
import com.trackr.core.network.weather.WeatherCity
import com.trackr.core.network.weather.WeatherException
import com.trackr.core.network.weather.WeatherReport
import com.trackr.core.network.weather.WeatherTexts
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.number
import kotlin.math.abs
import kotlin.time.Instant
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 天气页的纯逻辑：时间换算、报告映射、今日限行、初始位置解析与错误文案。
 * 全部是纯函数（不依赖 Android / Compose），`WeatherLogicTest` 直接覆盖。
 *
 * 映射范围：
 * - 逐小时：保留上游全部有效小时（最多 120 小时），界面默认展示 24 小时再展开；
 * - 逐日：保留今天起最多 16 天；另用 `begin = now - 86400` 返回的昨日数据构造三日对比；
 * - 分钟级：`result.minutely` → 摘要 + 2 小时降水趋势条（无数据时为 null）。
 */
object WeatherLogic {
    const val DEFAULT_CITY_ID = "076"
    const val CUSTOM_LOCATION_NAME = "自定义位置"
    const val MY_LOCATION_NAME = "我的位置"
    const val MAX_HOURLY_POINTS = 120
    const val MAX_DAILY_POINTS = 16
    private const val MIN_RANGE_WIDTH = 6f
    private const val MAX_NAME_LENGTH = 30
    private const val MINUTELY_BUCKETS = 24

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

    fun previousDateKey(dateKey: String): String =
        runCatching { LocalDate.parse(dateKey).plus(-1, DateTimeUnit.DAY).toString() }
            .getOrElse { dateKey }

    fun todayKeyOf(weather: CaiyunWeatherResponse): String =
        apiDateKey(weather.serverTime, weather.tzshift)

    /** `12月16日 22:52`（按接口返回的时区）。 */
    fun formatDateTime(epochSeconds: Long, timezone: String): String {
        val local = Instant.fromEpochSeconds(epochSeconds).toLocalDateTime(timeZoneOf(timezone))
        return "${local.month.number}月${local.day}日 ${two(local.hour)}:${two(local.minute)}"
    }

    /** 缓存快照的「更新于」时间文案（墙钟毫秒，按接口返回的时区）。 */
    fun formatCacheTime(epochMillis: Long, timezone: String): String {
        if (epochMillis <= 0L) return ""
        return formatDateTime(epochMillis / 1000L, timezone)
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

    private fun parseInstantOrNull(datetime: String): Instant? {
        val raw = datetime.trim()
        if (raw.isEmpty()) return null
        runCatching { Instant.parse(raw) }.getOrNull()?.let { return it }
        // 彩云逐小时点实际形如 `2026-12-15T00:00+08:00`（无秒），少数响应还会用空格或 `+0800`，
        // 统一规范成 Instant.parse 可解析的 ISO 形式；带秒的 `+08:00` 上面已直接命中。
        return runCatching { Instant.parse(normalizeOffsetDateTime(raw)) }.getOrNull()
    }

    /** 把 `yyyy-MM-ddTHH:mm±HH[:mm]` 规范为带秒、带冒号偏移的 ISO-8601 字符串。 */
    private fun normalizeOffsetDateTime(input: String): String {
        val text = input.replace(' ', 'T')
        val tIndex = text.indexOf('T')
        if (tIndex < 0) return text
        val datePart = text.substring(0, tIndex)
        val rest = text.substring(tIndex + 1)
        val zoneIndex = rest.indexOfFirst { it == '+' || it == '-' || it == 'Z' }
        val timePart = if (zoneIndex >= 0) rest.substring(0, zoneIndex) else rest
        val zonePart = if (zoneIndex >= 0) rest.substring(zoneIndex) else ""
        val withSeconds = if (timePart.count { it == ':' } == 1) "$timePart:00" else timePart
        val normalizedZone = when {
            zonePart.isEmpty() || zonePart == "Z" -> zonePart
            zonePart.length == 5 -> "${zonePart.substring(0, 3)}:${zonePart.substring(3)}"
            zonePart.length == 3 -> "$zonePart:00"
            else -> zonePart
        }
        return "${datePart}T$withSeconds$normalizedZone"
    }

    private fun shortDateLabel(dateKey: String): String = dateKey.drop(5).replace('-', '/')

    private fun dayShortLabel(
        dateKey: String,
        todayKey: String,
        tomorrowKey: String,
        yesterdayKey: String,
    ): String = when (dateKey) {
        todayKey -> "今天"
        tomorrowKey -> "明天"
        yesterdayKey -> "昨天"
        else -> shortDateLabel(dateKey)
    }

    private fun dayLabelFor(
        date: String,
        dateKey: String,
        timezone: String,
        todayKey: String,
        tomorrowKey: String,
        yesterdayKey: String,
    ): String = when (dateKey) {
        todayKey -> "今天"
        tomorrowKey -> "明天"
        yesterdayKey -> "昨天"
        else -> formatWeekday(date, timezone).ifBlank { shortDateLabel(dateKey) }
    }

    // ---------- 报告映射 ----------

    fun mapReport(report: WeatherReport): WeatherReportUi {
        val weather = report.weather
        val astroByDate = weather.result.daily.astro.associateBy { it.date.take(10) }
        val allDays = buildDailyItems(weather)
        val todayKey = todayKeyOf(weather)
        val lifeDays = mapLifeDays(report.lifeIndices)
        return WeatherReportUi(
            current = mapCurrent(weather, astroByDate),
            alerts = weather.result.alert.content.map { alert ->
                AlertUi(
                    title = alert.title,
                    description = alert.description,
                    sourceLine = listOf(alert.source, alert.status)
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    colorLevel = WeatherTexts.alertColor(alert.title),
                )
            }.toImmutableList(),
            minutely = mapMinutely(weather),
            hourlyDescription = weather.result.hourly.description,
            threeDay = mapThreeDay(allDays, weather),
            hourly = mapHourly(weather),
            daily = mapDaily(allDays, weather, astroByDate),
            life = selectLifeDay(lifeDays, todayKey),
            lifeDays = lifeDays,
        )
    }

    private fun mapCurrent(
        weather: CaiyunWeatherResponse,
        astroByDate: Map<String, DailyAstro>,
    ): CurrentWeatherUi {
        val realtime = weather.result.realtime
        val meta = WeatherTexts.skycon(realtime.skycon)
        val quality = realtime.airQuality
        val keypoint = resolveKeypoint(weather)
        val todayAstro = astroByDate[todayKeyOf(weather)]
        return CurrentWeatherUi(
            skyconCode = realtime.skycon,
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
            sunrise = todayAstro?.sunrise?.time.orEmpty(),
            sunset = todayAstro?.sunset?.time.orEmpty(),
        )
    }

    /**
     * 关键天气提醒文案：顶层 `forecast_keypoint` → 小时级 `hourly.description` → 分钟级 `minutely.description` → 空串，
     * 首尾空白自动裁剪；全部缺失或为空白时返回空串，Hero 区胶囊自动折叠不留占位。
     */
    private fun resolveKeypoint(weather: CaiyunWeatherResponse): String = listOf(
        weather.result.forecastKeypoint,
        weather.result.hourly.description,
        weather.result.minutely.description,
    ).firstOrNull { it.isNotBlank() }?.trim().orEmpty()

    /** 分钟级降水：摘要 + 未来 2 小时趋势条；上游完全缺失时返回 null（卡片隐藏）。 */
    private fun mapMinutely(weather: CaiyunWeatherResponse): MinutelyRainUi? {
        val minutely = weather.result.minutely
        val series = minutely.precipitation2h.ifEmpty { minutely.precipitation }
            .filter { it.isFinite() && it >= 0.0 }
        val description = minutely.description.trim()
        if (description.isEmpty() && series.isEmpty()) return null
        val peak = series.maxOrNull() ?: 0.0
        val hasPrecipitation = series.any { it > 0.005 }
        val bars = if (series.isEmpty()) {
            emptyList()
        } else {
            val bucketSize = max(1, (series.size + MINUTELY_BUCKETS - 1) / MINUTELY_BUCKETS)
            series.chunked(bucketSize)
                .map { chunk -> chunk.maxOrNull() ?: 0.0 }
                .take(MINUTELY_BUCKETS)
                .map { value -> if (peak > 0.0) (value / peak).toFloat().coerceIn(0f, 1f) else 0f }
        }
        return MinutelyRainUi(
            description = description.ifEmpty {
                if (hasPrecipitation) "未来两小时有降水" else "未来两小时不会下雨"
            },
            hasPrecipitation = hasPrecipitation,
            peakIntensity = peak,
            bars = bars.toImmutableList(),
            intervalMinutes = minutely.interval,
        )
    }

    private fun mapHourly(weather: CaiyunWeatherResponse): kotlinx.collections.immutable.ImmutableList<HourlyPointUi> {
        val hourly = weather.result.hourly
        val timezone = weather.timezone
        val todayKey = todayKeyOf(weather)
        val tomorrowKey = nextDateKey(todayKey)
        val yesterdayKey = previousDateKey(todayKey)
        val tempByTime = hourly.temperature.associate { it.datetime to it.value }
        val skyByTime = hourly.skycon.associate { it.datetime to it.value }
        val rainByTime = hourly.precipitation.associate { it.datetime to it.value }
        val chanceByTime = hourly.probability.associate { it.datetime to it.value }
        val windByTime = hourly.wind.associateBy { it.datetime }

        return hourly.temperature
            .filter { point ->
                val instant = parseInstantOrNull(point.datetime) ?: return@filter false
                instant.epochSeconds + 3_600L > weather.serverTime
            }
            .take(MAX_HOURLY_POINTS)
            .mapIndexed { index, point ->
                val dateKey = point.datetime.take(10)
                val skyconCode = skyByTime[point.datetime].orEmpty()
                val rain = rainByTime[point.datetime]
                val wind = windByTime[point.datetime]
                val temperatureValue = point.value ?: tempByTime[point.datetime] ?: 0.0
                HourlyPointUi(
                    hourLabel = if (index == 0) "" else formatHour(point.datetime, timezone),
                    isNow = index == 0,
                    dayLabel = dayShortLabel(dateKey, todayKey, tomorrowKey, yesterdayKey),
                    skyconCode = skyconCode,
                    temperature = WeatherTexts.formatDegrees(temperatureValue),
                    temperatureValue = temperatureValue,
                    rain = rain?.takeIf { it > 0.005 }?.let { "${formatOneDecimal(it)}mm" },
                    rainChance = chanceByTime[point.datetime]?.let(::normalizePercent),
                    windSpeed = wind?.let { WeatherTexts.formatWindSpeed(it.speed) }.orEmpty(),
                    windDirection = wind?.let { WeatherTexts.windDirection(it.direction) }.orEmpty(),
                )
            }
            .toImmutableList()
    }

    private fun normalizePercent(value: Double): Int {
        if (!value.isFinite()) return 0
        val percent = if (value <= 1.0) value * 100.0 else value
        return percent.roundToInt().coerceIn(0, 100)
    }

    private fun buildDailyItems(weather: CaiyunWeatherResponse): List<DailyItem> {
        val daily = weather.result.daily
        val skyByDate = daily.skycon.associate { it.date.take(10) to it.value }
        return daily.temperature.map { item ->
            DailyItem(
                date = item.date,
                dateKey = item.date.take(10),
                min = min(item.min, item.max),
                max = max(item.min, item.max),
                skycon = skyByDate[item.date.take(10)].orEmpty(),
            )
        }
    }

    private fun tempRange(day: DailyItem, minAll: Double, span: Double): Pair<Float, Float> {
        val left = ((day.min - minAll) / span * 100.0).toFloat().coerceIn(0f, 100f)
        val rawWidth = max(((day.max - day.min) / span * 100.0).toFloat(), MIN_RANGE_WIDTH)
        val width = min(rawWidth, 100f - left)
        return left to width
    }

    /** 逐日预报：从今天起最多 16 天（含今天），温度区间条在全部展示日内共用同一温标。 */
    private fun mapDaily(
        allDays: List<DailyItem>,
        weather: CaiyunWeatherResponse,
        astroByDate: Map<String, DailyAstro>,
    ): kotlinx.collections.immutable.ImmutableList<DailyPointUi> {
        val timezone = weather.timezone
        val todayKey = todayKeyOf(weather)
        val tomorrowKey = nextDateKey(todayKey)
        val yesterdayKey = previousDateKey(todayKey)
        val upcoming = allDays.filter { it.dateKey >= todayKey }.sortedBy { it.dateKey }
        val days = (if (upcoming.isEmpty()) allDays else upcoming)
            .sortedBy { it.dateKey }
            .take(MAX_DAILY_POINTS)
        if (days.isEmpty()) return persistentListOf()

        val minAll = days.minOf { it.min }
        val maxAll = days.maxOf { it.max }
        val span = (maxAll - minAll).takeIf { it > 0.0 } ?: 1.0

        return days.map { day ->
            val meta = WeatherTexts.skycon(day.skycon)
            val label = dayLabelFor(day.date, day.dateKey, timezone, todayKey, tomorrowKey, yesterdayKey)
            val (left, width) = tempRange(day, minAll, span)
            val astro = astroByDate[day.dateKey]
            DailyPointUi(
                dayLabel = label,
                dateLabel = shortDateLabel(day.dateKey),
                skyconCode = day.skycon,
                condition = meta.label,
                low = WeatherTexts.formatDegrees(day.min),
                high = WeatherTexts.formatDegrees(day.max),
                lowValue = day.min,
                highValue = day.max,
                rangeLeft = left,
                rangeWidth = width,
                sunrise = astro?.sunrise?.time.orEmpty(),
                sunset = astro?.sunset?.time.orEmpty(),
                dateKey = day.dateKey,
            )
        }.toImmutableList()
    }

    /** 昨天 · 今天 · 明天三日对比：返回哪几天取决于上游是否带了对应日期。 */
    private fun mapThreeDay(
        allDays: List<DailyItem>,
        weather: CaiyunWeatherResponse,
    ): kotlinx.collections.immutable.ImmutableList<ThreeDayPointUi> {
        val timezone = weather.timezone
        val todayKey = todayKeyOf(weather)
        val tomorrowKey = nextDateKey(todayKey)
        val yesterdayKey = previousDateKey(todayKey)
        val byKey = allDays.associateBy { it.dateKey }
        val ordered = listOf(
            Triple(ThreeDayRole.YESTERDAY, "昨天", byKey[yesterdayKey]),
            Triple(ThreeDayRole.TODAY, "今天", byKey[todayKey]),
            Triple(ThreeDayRole.TOMORROW, "明天", byKey[tomorrowKey]),
        ).filter { it.third != null }
        if (ordered.isEmpty()) return persistentListOf()

        val minAll = ordered.minOf { it.third!!.min }
        val maxAll = ordered.maxOf { it.third!!.max }
        val span = (maxAll - minAll).takeIf { it > 0.0 } ?: 1.0
        val yesterday = byKey[yesterdayKey]

        return ordered.map { (role, fallbackLabel, maybeDay) ->
            val day = maybeDay ?: error("filtered")
            val meta = WeatherTexts.skycon(day.skycon)
            val (left, width) = tempRange(day, minAll, span)
            val deltaBase = if (role == ThreeDayRole.YESTERDAY) null else yesterday
            ThreeDayPointUi(
                role = role,
                dayLabel = fallbackLabel,
                dateLabel = shortDateLabel(day.dateKey),
                skyconCode = day.skycon,
                condition = meta.label,
                low = WeatherTexts.formatDegrees(day.min),
                high = WeatherTexts.formatDegrees(day.max),
                lowValue = day.min,
                highValue = day.max,
                highDelta = deltaBase?.let { formatDelta(day.max - it.max) },
                lowDelta = deltaBase?.let { formatDelta(day.min - it.min) },
                rangeLeft = left,
                rangeWidth = width,
            )
        }.toImmutableList()
    }

    /** 温差文案：`+2°` / `-1°` / `持平`。 */
    fun formatDelta(diff: Double): String? {
        if (!diff.isFinite()) return null
        val rounded = WeatherTexts.roundTemperature(diff)
        return when {
            rounded == 0 -> "持平"
            rounded > 0 -> "+${rounded}°"
            else -> "${rounded}°"
        }
    }

    /**
     * 15 天生活指数按 `yyyy-MM-dd` 分组：每个日期内按 [LIFE_INDEX_FIELDS] 顺序保留每类指数当天第一条，
     * 日期按升序排列；缺少日期或格式非法的条目忽略。上游 8 个字段任一缺失时该日少一项，不补空位。
     */
    fun mapLifeDays(payload: CaiyunLifeIndexResponse): kotlinx.collections.immutable.ImmutableList<LifeIndicesUi> {
        val result = payload.result
        val byDate = linkedMapOf<String, LinkedHashMap<String, LifeIndexUi>>()
        for (field in LIFE_INDEX_FIELDS) {
            result.entriesOf(field).forEach { entry ->
                val dateKey = entry.datetime.take(10)
                if (!DATE_KEY_REGEX.matches(dateKey)) return@forEach
                val day = byDate.getOrPut(dateKey) { linkedMapOf() }
                if (field in day) return@forEach
                day[field] = LifeIndexUi(
                    field = field,
                    label = WeatherTexts.lifeIndexLabel(field),
                    level = entry.level,
                    desc = entry.desc,
                    detail = entry.detail,
                )
            }
        }
        return byDate.entries
            .sortedBy { it.key }
            .map { (dateKey, fields) ->
                LifeIndicesUi(
                    dateLabel = dateKey,
                    items = fields.values.toImmutableList(),
                    dateKey = dateKey,
                )
            }
            .toImmutableList()
    }

    /** 从 15 天生活指数里取指定日期；没有该日期时回退到首日（今天），全空返回空项。 */
    fun selectLifeDay(
        days: kotlinx.collections.immutable.ImmutableList<LifeIndicesUi>,
        dateKey: String?,
    ): LifeIndicesUi {
        val key = dateKey?.takeIf { it.isNotBlank() }
        if (key != null) {
            days.firstOrNull { it.dateKey == key }?.let { return it }
        }
        return days.firstOrNull() ?: LifeIndicesUi()
    }

    private val DATE_KEY_REGEX = Regex("""\d{4}-\d{2}-\d{2}""")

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
        }.toImmutableList()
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

    /** 选中位置命中的离线城市目录条目（用于一键同步到公交查询），非本地城市返回 null。 */
    fun catalogCityOf(catalog: CityCatalog, location: WeatherLocation?): WeatherCity? {
        val id = location?.id ?: return null
        return catalog.byId(id)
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
