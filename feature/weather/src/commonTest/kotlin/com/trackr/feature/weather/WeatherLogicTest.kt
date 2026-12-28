package com.trackr.feature.weather

import com.trackr.core.network.weather.AqiDescription
import com.trackr.core.network.weather.AqiPair
import com.trackr.core.network.weather.AqiTone
import com.trackr.core.network.weather.AstroTime
import com.trackr.core.network.weather.DailyAstro
import com.trackr.core.network.weather.AirQuality
import com.trackr.core.network.weather.CaiyunLifeIndexResponse
import com.trackr.core.network.weather.CaiyunVehicleLimitResponse
import com.trackr.core.network.weather.CaiyunWeatherResponse
import com.trackr.core.network.weather.CityCatalog
import com.trackr.core.network.weather.DailyRange
import com.trackr.core.network.weather.DailySkycon
import com.trackr.core.network.weather.DailyWeather
import com.trackr.core.network.weather.HourlyWeather
import com.trackr.core.network.weather.LifeIndexEntry
import com.trackr.core.network.weather.LifeIndexResult
import com.trackr.core.network.weather.MinutelyWeather
import com.trackr.core.network.weather.HourlyWind
import com.trackr.core.network.weather.RealtimeWeather
import com.trackr.core.network.weather.TimePoint
import com.trackr.core.network.weather.VehicleLimitDay
import com.trackr.core.network.weather.VehicleLimitRule
import com.trackr.core.network.weather.WeatherCity
import com.trackr.core.network.weather.WeatherAlert
import com.trackr.core.network.weather.WeatherAlertBlock
import com.trackr.core.network.weather.WeatherException
import com.trackr.core.network.weather.WeatherReport
import com.trackr.core.network.weather.WeatherResult
import com.trackr.core.network.weather.Wind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WeatherLogicTest {

    // 2024-12-16T06:00:00Z = 2024-12-16 14:00 +08:00
    private val serverTime = 1_734_328_800L
    private val tzshift = 28_800

    // ---------- 时间 ----------

    @Test
    fun dateAndTimeFollowApiTimezone() {
        assertEquals("2024-12-16", WeatherLogic.apiDateKey(serverTime, tzshift))
        assertEquals("2024-12-17", WeatherLogic.apiDateKey(1_734_364_800L, tzshift) /* 16:00Z = 次日 00:00 +08 */)
        assertEquals("2025-01-01", WeatherLogic.nextDateKey("2024-12-31"))
        assertEquals("12月16日 14:00", WeatherLogic.formatDateTime(serverTime, "Asia/Shanghai"))
        assertEquals("14:00", WeatherLogic.formatHour("2024-12-16T14:00:00+08:00", "Asia/Shanghai"))
        assertEquals("14:00", WeatherLogic.formatHour("2024-12-16T06:00:00Z", "Asia/Shanghai"))
        // 彩云逐小时实际返回不带秒的本地时间偏移
        assertEquals("14:00", WeatherLogic.formatHour("2024-12-16T14:00+08:00", "Asia/Shanghai"))
        assertEquals("14:00", WeatherLogic.formatHour("2024-12-16 14:00+0800", "Asia/Shanghai"))
        assertEquals("周一", WeatherLogic.formatWeekday("2024-12-16T14:00:00+08:00", "Asia/Shanghai"))
        assertEquals("--:00", WeatherLogic.formatHour("bad-value", "Asia/Shanghai"))
        // 未知时区名回退上海
        assertEquals("周四", WeatherLogic.formatWeekday("2024-12-19T02:00:00Z", "Not/AZone"))
    }

    @Test
    fun formatOneDecimalKeepsOneDigit() {
        assertEquals("24.0", WeatherLogic.formatOneDecimal(24.0))
        assertEquals("2.3", WeatherLogic.formatOneDecimal(2.34))
        assertEquals("0.0", WeatherLogic.formatOneDecimal(0.0))
        assertEquals("12.1", WeatherLogic.formatOneDecimal(12.06))
    }

    @Test
    fun todayKeyUsesServerTimePlusShift() {
        val weather = sampleWeather(serverTime = serverTime)
        assertEquals("2024-12-16", WeatherLogic.todayKeyOf(weather))
    }

    // ---------- 报告映射 ----------

    @Test
    fun mapReportMapsCurrentHourlyDailyAndLife() {
        val ui = WeatherLogic.mapReport(sampleReport())

        // 当前天气
        val current = ui.current
        assertEquals("CLEAR_DAY", current.skyconCode)
        assertEquals("晴", current.condition)
        assertEquals(5, current.temperature)
        assertEquals(3, current.feelsLike)
        assertEquals("今天晴，适合出行", current.keypoint)
        assertEquals("42%", current.humidity)
        assertEquals("2.3 m/s", current.windSpeed)
        assertEquals("东风", current.windDirection)
        assertEquals(42, current.aqi)
        assertEquals("优", current.aqiDescription)
        assertEquals(AqiTone.GOOD, current.aqiTone)
        assertEquals("15.0 km", current.visibility)
        assertEquals("12月16日 14:00", current.updatedAt)
        assertEquals("07:38", current.sunrise, "当天 daily.astro.sunrise.time")
        assertEquals("17:36", current.sunset, "当天 daily.astro.sunset.time")

        // 预警
        assertEquals(1, ui.alerts.size)
        assertEquals("寒潮蓝色预警", ui.alerts[0].title)
        assertEquals("西安市气象台 · 预警中", ui.alerts[0].sourceLine)
        assertEquals("蓝色", ui.alerts[0].colorLevel)

        // 逐小时：13:00（+08）在 serverTime 之前被过滤，14:00 为「现在」
        assertEquals("未来两小时不会下雨", ui.hourlyDescription)
        assertEquals(3, ui.hourly.size)
        val now = ui.hourly[0]
        assertTrue(now.isNow)
        assertEquals("", now.hourLabel)
        assertEquals("今天", now.dayLabel)
        assertEquals("CLEAR_DAY", now.skyconCode)
        assertEquals("5°", now.temperature)
        assertNull(now.rain)

        val next = ui.hourly[1]
        assertFalse(next.isNow)
        assertEquals("15:00", next.hourLabel)
        assertEquals("PARTLY_CLOUDY_DAY", next.skyconCode)
        assertEquals("7°", next.temperature)
        assertEquals("0.2mm", next.rain)

        assertNull(ui.hourly[2].rain)

        // 逐日：昨天（12-15）被过滤，剩 12-16 ~ 12-21 共 6 天，共用同一温标
        assertEquals(6, ui.daily.size)
        val first = ui.daily[0]
        assertEquals("今天", first.dayLabel)
        assertEquals("12/16", first.dateLabel)
        assertEquals("1°", first.low)
        assertEquals("8°", first.high)
        assertEquals(0f, first.rangeLeft)
        assertTrue(first.rangeWidth in 58f..59f, "width=${first.rangeWidth}")
        assertEquals("明天", ui.daily[1].dayLabel)
        assertEquals("周三", ui.daily[2].dayLabel)
        assertEquals("12/21", ui.daily.last().dateLabel)
        assertTrue(ui.daily.all { it.rangeLeft >= 0f && it.rangeLeft + it.rangeWidth <= 100f + 1e-3f })
        assertEquals("CLEAR_DAY", first.skyconCode)
        assertEquals("07:38", first.sunrise)
        assertEquals("17:36", first.sunset)
        assertEquals("07:39", ui.daily[1].sunrise)
        assertEquals("17:37", ui.daily[1].sunset)
        assertEquals("", ui.daily[2].sunrise, "没有 astro 的日期留空，由 UI 隐藏日出日落")
        assertEquals("", ui.daily[2].sunset)

        // 生活指数：只有 SportIndex 有数据，其余跳过
        assertEquals("2024-12-16", ui.life.dateLabel)
        assertEquals(1, ui.life.items.size)
        val sport = ui.life.items[0]
        assertEquals("SportIndex", sport.field)
        assertEquals("运动", sport.label)
        assertEquals(2, sport.level)
        assertEquals("适宜", sport.desc)
        assertEquals("天气不错", sport.detail)
    }

    @Test
    fun mapLifeDays_groupsFifteenDayIndicesByDate_andDailyRowsCarryDateKey() {
        val life = CaiyunLifeIndexResponse(
            status = "ok",
            result = LifeIndexResult(
                SportIndex = listOf(
                    LifeIndexEntry("2024-12-16T00:00:00+08:00", 2, "适宜", "天气不错"),
                    LifeIndexEntry("2024-12-17T00:00:00+08:00", 1, "不宜", "有雨雪"),
                ),
                DressingIndex = listOf(
                    LifeIndexEntry("2024-12-16T00:00:00+08:00", 4, "较冷", "建议穿薄外套"),
                ),
                CarWashingIndex = listOf(
                    LifeIndexEntry("2024-12-16T00:00:00+08:00", 3, "较适宜", "适合洗车"),
                    LifeIndexEntry("2024-12-17T00:00:00+08:00", 1, "不宜", "有降水"),
                ),
                // 非法日期与空字段忽略
                TravelIndex = listOf(LifeIndexEntry("", 1, "无效", "无日期")),
            ),
        )
        val ui = WeatherLogic.mapReport(WeatherReport(sampleWeather(), life))

        assertEquals(listOf("2024-12-16", "2024-12-17"), ui.lifeDays.map { it.dateKey })
        assertEquals(listOf("SportIndex", "DressingIndex", "CarWashingIndex"), ui.lifeDays[0].items.map { it.field })
        assertEquals(listOf("SportIndex", "CarWashingIndex"), ui.lifeDays[1].items.map { it.field })
        assertEquals("2024-12-16", ui.life.dateKey)
        assertEquals("2024-12-16", ui.life.dateLabel)

        val day2 = WeatherLogic.selectLifeDay(ui.lifeDays, "2024-12-17")
        assertEquals("2024-12-17", day2.dateKey)
        assertEquals("不宜", day2.items.first { it.field == "SportIndex" }.desc)
        assertEquals("有降水", day2.items.first { it.field == "CarWashingIndex" }.detail)
        assertEquals("2024-12-16", WeatherLogic.selectLifeDay(ui.lifeDays, "2099-01-01").dateKey, "未知日期回退首日")

        // 逐日预报每行携带 yyyy-MM-dd 日期键，供点击联动生活指数
        assertTrue(ui.daily.isNotEmpty())
        assertTrue(ui.daily.all { it.dateKey.length == 10 && it.dateKey[4] == '-' && it.dateKey[7] == '-' })
        assertEquals("2024-12-16", ui.daily[0].dateKey)
        assertEquals("2024-12-17", ui.daily[1].dateKey)
    }

    @Test
    fun mapReportFallsBackWhenOptionalBlocksAreEmpty() {
        val weather = CaiyunWeatherResponse(
            serverTime = serverTime,
            tzshift = tzshift,
            timezone = "Asia/Shanghai",
            result = WeatherResult(
                realtime = RealtimeWeather(temperature = 0.0, apparentTemperature = -0.4),
                hourly = HourlyWeather(description = ""),
                daily = DailyWeather(),
                forecastKeypoint = "",
            ),
        )
        val ui = WeatherLogic.mapReport(WeatherReport(weather, CaiyunLifeIndexResponse(result = LifeIndexResult())))
        assertEquals("未知天气", ui.current.condition)
        assertEquals(0, ui.current.temperature)
        assertEquals(0, ui.current.feelsLike, "-0.4 归零，不显示 -0°")
        assertEquals("", ui.current.keypoint)
        assertEquals("", ui.current.sunrise)
        assertEquals("", ui.current.sunset)
        assertTrue(ui.alerts.isEmpty())
        assertTrue(ui.hourly.isEmpty())
        assertTrue(ui.daily.isEmpty())
        assertTrue(ui.life.items.isEmpty())
    }

    @Test
    fun keypointFallsBackFromForecastKeypointToHourlyThenMinutely() {
        val life = CaiyunLifeIndexResponse(result = LifeIndexResult())
        fun keypointOf(forecast: String, hourly: String, minutely: String): String {
            val weather = CaiyunWeatherResponse(
                status = "ok",
                tzshift = tzshift,
                timezone = "Asia/Shanghai",
                serverTime = serverTime,
                result = WeatherResult(
                    realtime = RealtimeWeather(),
                    minutely = MinutelyWeather(description = minutely),
                    hourly = HourlyWeather(description = hourly),
                    daily = DailyWeather(),
                    forecastKeypoint = forecast,
                ),
            )
            return WeatherLogic.mapReport(WeatherReport(weather, life)).current.keypoint
        }

        assertEquals(
            "多云，明天上午9点钟后转小雪，其后多云",
            keypointOf("  多云，明天上午9点钟后转小雪，其后多云 \n", "小时描述", "分钟描述"),
            "优先顶层 forecast_keypoint 并裁剪首尾空白",
        )
        assertEquals(
            "昨夜至今晨有雾",
            keypointOf("   ", "  昨夜至今晨有雾 ", "分钟描述"),
            "顶层为空白时回退小时级描述",
        )
        assertEquals(
            "未来两小时不会下雨",
            keypointOf("", "", "未来两小时不会下雨"),
            "小时级也缺失时回退分钟级描述",
        )
        assertEquals(
            "",
            keypointOf("", "  ", "\n"),
            "全部为空白时返回空串，Hero 胶囊自动折叠",
        )
    }


    @Test
    fun mapReportKeeps120Hours16Days_andBuildsMinutelyAndThreeDayComparison() {
        // 120 个小时点：2024-12-16 14:00 (+08) 起逐小时
        val hourStrings = (0 until 120).map { i ->
            val total = 14 + i
            val day = 16 + total / 24
            val hour = total % 24
            "2024-12-${day.toString().padStart(2, '0')}T${hour.toString().padStart(2, '0')}:00+08:00"
        }
        // 16 天日预报：2024-12-15（昨天）~ 2024-12-30
        val dateKeys = (0 until 16).map { i -> "2024-12-${(15 + i).toString().padStart(2, '0')}" }
        val minutelySeries = List(120) { i -> if (i in 10..20) 1.5 else 0.0 }
        val weather = CaiyunWeatherResponse(
            status = "ok",
            tzshift = tzshift,
            timezone = "Asia/Shanghai",
            serverTime = serverTime,
            result = WeatherResult(
                realtime = RealtimeWeather(
                    temperature = 5.4,
                    apparentTemperature = 3.2,
                    humidity = 0.42,
                    skycon = "PARTLY_CLOUDY_NIGHT",
                    visibility = 15.0,
                    wind = Wind(speed = 2.3, direction = 90.0),
                ),
                minutely = MinutelyWeather(
                    datasource = "radar",
                    description = "未来两小时有小雨",
                    precipitation2h = minutelySeries,
                    interval = 1,
                ),
                hourly = HourlyWeather(
                    description = "未来两小时有小雨",
                    temperature = hourStrings.map { TimePoint(it, 5.0) },
                    precipitation = hourStrings.map { TimePoint(it, 0.0) },
                    skycon = hourStrings.map { TimePoint(it, "PARTLY_CLOUDY_NIGHT") },
                    probability = hourStrings.mapIndexed { index, it -> TimePoint(it, if (index == 1) 0.4 else 0.0) },
                    wind = hourStrings.map { HourlyWind(datetime = it, speed = 2.3, direction = 90.0) },
                ),
                daily = DailyWeather(
                    temperature = dateKeys.mapIndexed { index, key ->
                        DailyRange(key, max = 8.0 + index, min = 1.0 + index, avg = 4.0)
                    },
                    skycon = dateKeys.map { DailySkycon(it, "CLEAR_DAY") },
                ),
            ),
        )
        val ui = WeatherLogic.mapReport(WeatherReport(weather, CaiyunLifeIndexResponse(result = LifeIndexResult())))

        // 逐小时不再截断到 12 小时：保留 120 小时，并带温度数值 / 降水概率 / 风力
        assertEquals(120, ui.hourly.size)
        assertTrue(ui.hourly[0].isNow)
        assertEquals("15:00", ui.hourly[1].hourLabel)
        assertEquals(5.0, ui.hourly[0].temperatureValue)
        assertEquals(40, ui.hourly[1].rainChance)
        assertEquals(0, ui.hourly[0].rainChance)
        assertEquals("2.3 m/s", ui.hourly[0].windSpeed)
        assertEquals("东风", ui.hourly[0].windDirection)

        // 逐日从今天起 15 天（12-16 ~ 12-30），不再只有 7 天
        assertEquals(15, ui.daily.size)
        assertEquals("今天", ui.daily.first().dayLabel)
        assertEquals("12/16", ui.daily.first().dateLabel)
        assertEquals("12/30", ui.daily.last().dateLabel)
        assertEquals(9.0, ui.daily.first().highValue, "12-16 最高 9°，12-15 昨天已被排除出逐日列表")

        // 三日对比：昨天 / 今天 / 明天，今天与明天带相对昨日温差
        assertEquals(3, ui.threeDay.size)
        assertEquals(listOf(ThreeDayRole.YESTERDAY, ThreeDayRole.TODAY, ThreeDayRole.TOMORROW), ui.threeDay.map { it.role })
        assertEquals(listOf("昨天", "今天", "明天"), ui.threeDay.map { it.dayLabel })
        assertEquals("12/15", ui.threeDay[0].dateLabel)
        assertNull(ui.threeDay[0].highDelta)
        assertEquals("+1°", ui.threeDay[1].highDelta, "今天最高 9° 比昨天 8° 高 1°")
        assertEquals("+1°", ui.threeDay[1].lowDelta)
        assertEquals("+2°", ui.threeDay[2].highDelta)
        assertTrue(ui.threeDay.all { it.rangeLeft >= 0f && it.rangeLeft + it.rangeWidth <= 100f + 1e-3f })
        // 昨天温度区间最低 → 左端在 0
        assertEquals(0f, ui.threeDay[0].rangeLeft)

        // 分钟级降水：摘要 + 2 小时趋势条（24 个桶归一化到峰值 1.0）
        val minutely = ui.minutely
        assertTrue(minutely != null)
        assertEquals("未来两小时有小雨", minutely.description)
        assertTrue(minutely.hasPrecipitation)
        assertEquals(1.5, minutely.peakIntensity)
        assertEquals(24, minutely.bars.size)
        assertEquals(1f, minutely.bars.max())
        assertEquals(1f, minutely.bars[2], "第 10~20 分钟落在第 3 个桶")
        assertEquals(0f, minutely.bars[0])
    }

    @Test
    fun minutelyWithoutPrecipitation_andMissingDayDataDegradeGracefully() {
        val weather = sampleWeather().let { w ->
            w.copy(result = w.result.copy(minutely = MinutelyWeather(description = "未来两小时不会下雨")))
        }
        val ui = WeatherLogic.mapReport(WeatherReport(weather, CaiyunLifeIndexResponse(result = LifeIndexResult())))
        assertTrue(ui.minutely != null)
        assertFalse(ui.minutely.hasPrecipitation)
        assertTrue(ui.minutely.bars.isEmpty())

        // 上游完全没有 minutely 块：不生成卡片数据
        val noMinutely = WeatherLogic.mapReport(sampleReport())
        assertNull(noMinutely.minutely, "未返回 minutely 时卡片整体隐藏")

        // daily 没有昨天：三日对比只含今天与明天，且没有「较昨日」温差
        val withoutYesterday = sampleWeather().let { w ->
            w.copy(
                result = w.result.copy(
                    daily = w.result.daily.copy(
                        temperature = w.result.daily.temperature.filter { it.date.take(10) >= "2024-12-16" },
                        skycon = w.result.daily.skycon.filter { it.date.take(10) >= "2024-12-16" },
                    )
                )
            )
        }
        val three = WeatherLogic.mapReport(
            WeatherReport(withoutYesterday, CaiyunLifeIndexResponse(result = LifeIndexResult())),
        ).threeDay
        assertEquals(listOf("今天", "明天"), three.map { it.dayLabel })
        assertTrue(three.all { it.highDelta == null && it.lowDelta == null })
        assertEquals("+2°", WeatherLogic.formatDelta(1.6))
        assertEquals("-1°", WeatherLogic.formatDelta(-1.2))
        assertEquals("持平", WeatherLogic.formatDelta(0.2))
        assertNull(WeatherLogic.formatDelta(Double.NaN))
    }

    // ---------- 今日限行 ----------

    @Test
    fun vehicleLimitPicksTodayInApiTimezone() {
        val payload = sampleVehiclePayload()
        val ui = WeatherLogic.buildVehicleLimitUi(payload, fallbackCityName = "西安", todayKey = "2024-12-16")
        assertNull(ui.emptyReason)
        assertEquals("西安市", ui.cityName)
        assertEquals("2024-12-16", ui.date)
        assertEquals(1, ui.rules.size)
        val rule = ui.rules[0]
        assertEquals("3、8", rule.limitNumber)
        assertEquals("7:00-20:00", rule.limitTime)
        assertEquals("三环路以内", rule.limitArea)
        assertEquals("尾号限行", rule.limitRule)
    }

    @Test
    fun vehicleLimitWithoutTodayEntrySaysNoInfo() {
        val ui = WeatherLogic.buildVehicleLimitUi(sampleVehiclePayload(), "西安", todayKey = "2024-12-20")
        assertEquals(VehicleEmptyReason.NO_TODAY_INFO, ui.emptyReason)
        assertEquals("西安", ui.cityName)
        assertEquals("2024-12-20", ui.date)
        assertTrue(ui.rules.isEmpty())
    }

    @Test
    fun vehicleLimitEmptyRulesMeansFreeToday() {
        val payload = CaiyunVehicleLimitResponse(
            status = "ok",
            result = listOf(VehicleLimitDay(cityName = "", date = "2024-12-16", limits = emptyList())),
        )
        val ui = WeatherLogic.buildVehicleLimitUi(payload, "西安", todayKey = "2024-12-16")
        assertEquals(VehicleEmptyReason.FREE_TODAY, ui.emptyReason)
        assertEquals("西安", ui.cityName, "城市名为空时回退位置名")
    }

    // ---------- 初始位置 ----------

    @Test
    fun initialLocationPrefersCityIdThenCoordinatesThenDefault() {
        val catalog = sampleCatalog()

        assertEquals("027", WeatherLogic.resolveInitialLocation(catalog, WeatherArgs(cityId = "027")).id)

        // 城市 id 不认识时继续看坐标
        val named = WeatherLogic.resolveInitialLocation(
            catalog,
            WeatherArgs(cityId = "nope", lng = 121.47, lat = 31.23, name = "上海外滩"),
        )
        assertEquals("custom", named.id)
        assertEquals("上海外滩", named.name)
        assertEquals(121.47, named.longitude)
        assertFalse(named.needsLabel)

        // 坐标没名字：落在城市附近用城市名（不需要异步解析）
        val near = WeatherLogic.resolveInitialLocation(catalog, WeatherArgs(lng = 121.48, lat = 31.24))
        assertEquals("custom", near.id)
        assertEquals("上海", near.name)
        assertFalse(near.needsLabel)

        // 坐标不在任何城市附近：占位「自定义位置」并需要异步解析
        val far = WeatherLogic.resolveInitialLocation(catalog, WeatherArgs(lng = 100.0, lat = 25.0))
        assertEquals("custom", far.id)
        assertEquals(WeatherLogic.CUSTOM_LOCATION_NAME, far.name)
        assertTrue(far.needsLabel)

        // 坐标非法当没给：回退默认城市（西安 076）
        val invalid = WeatherLogic.resolveInitialLocation(catalog, WeatherArgs(lng = 200.0, lat = 31.0))
        assertEquals("076", invalid.id)
        assertEquals("西安", invalid.name)

        // 参数全空：默认西安
        val fallback = WeatherLogic.resolveInitialLocation(catalog, WeatherArgs())
        assertEquals("076", fallback.id)

        // 目录为空：内置兜底坐标
        val empty = WeatherLogic.resolveInitialLocation(CityCatalog.EMPTY, WeatherArgs())
        assertEquals(WeatherLogic.FALLBACK_XIAN_LOCATION, empty)
    }

    @Test
    fun sameLocationAndSelectedCityId() {
        val catalog = sampleCatalog()
        val location = WeatherLocation("027", "上海", longitude = 121.47, latitude = 31.23)
        assertTrue(WeatherLogic.isSameLocation(location.copy(name = "上海外滩"), location))
        assertFalse(WeatherLogic.isSameLocation(location.copy(id = "076"), location))
        assertFalse(WeatherLogic.isSameLocation(null, location))
        assertEquals("027", WeatherLogic.selectedCityId(catalog, location))
        assertNull(WeatherLogic.selectedCityId(catalog, WeatherLocation("custom", "x", 0.0, 0.0)))
    }

    // ---------- 错误文案 ----------

    @Test
    fun errorMessagesAreReadable() {
        assertEquals("请求失败（HTTP 502）", WeatherLogic.weatherErrorMessage(WeatherException.Http(502)))
        assertEquals("天气服务暂时不可用，请稍后重试", WeatherLogic.weatherErrorMessage(WeatherException.Api("error")))
        assertEquals("服务配置缺失", WeatherLogic.weatherErrorMessage(WeatherException.Configuration("服务配置缺失")))
        assertEquals("接口返回数据格式不正确", WeatherLogic.weatherErrorMessage(WeatherException.InvalidResponse()))
        assertEquals("网络异常，请检查网络后重试", WeatherLogic.weatherErrorMessage(WeatherException.Network(RuntimeException())))
        assertEquals("加载失败，请稍后重试", WeatherLogic.weatherErrorMessage(RuntimeException()))
    }

    // ---------- 夹具 ----------

    private fun sampleCatalog(): CityCatalog = CityCatalog(
        listOf(
            WeatherCity(id = "076", name = "西安", pinyin = "XiAn", province = "陕西", lat = 34.27, lng = 108.94),
            WeatherCity(id = "027", name = "北京", pinyin = "BeiJing", province = "北京", lat = 39.92, lng = 116.38),
            WeatherCity(id = "034", name = "上海", pinyin = "ShangHai", province = "上海", lat = 31.24, lng = 121.47),
        )
    )

    private fun sampleWeather(serverTime: Long = this.serverTime): CaiyunWeatherResponse {
        // 与真实彩云响应一致：不带秒的本地时间偏移（此前会被过滤掉导致逐小时整卡消失）
        val hours = listOf(
            "2024-12-16T13:00+08:00",
            "2024-12-16T14:00+08:00",
            "2024-12-16T15:00+08:00",
            "2024-12-16T16:00+08:00",
        )
        return CaiyunWeatherResponse(
            status = "ok",
            tzshift = tzshift,
            timezone = "Asia/Shanghai",
            serverTime = serverTime,
            result = WeatherResult(
                alert = WeatherAlertBlock(
                    status = "ok",
                    content = listOf(
                        WeatherAlert(
                            title = "寒潮蓝色预警",
                            description = "预计明日降温",
                            source = "西安市气象台",
                            status = "预警中",
                        ),
                    ),
                ),
                realtime = RealtimeWeather(
                    temperature = 5.4,
                    apparentTemperature = 3.2,
                    humidity = 0.42,
                    skycon = "CLEAR_DAY",
                    visibility = 15.0,
                    wind = Wind(speed = 2.3, direction = 90.0),
                    airQuality = AirQuality(
                        aqi = AqiPair(chn = 42, usa = 33),
                        description = AqiDescription(chn = "优", usa = "Good"),
                    ),
                ),
                hourly = HourlyWeather(
                    description = "未来两小时不会下雨",
                    temperature = hours.mapIndexed { index, hour -> TimePoint(hour, listOf(4.0, 5.4, 7.1, 8.6)[index]) },
                    precipitation = hours.mapIndexed { index, hour -> TimePoint(hour, listOf(0.0, 0.0, 0.2, 0.0)[index]) },
                    skycon = hours.mapIndexed { index, hour ->
                        TimePoint(hour, if (index == 2) "PARTLY_CLOUDY_DAY" else "CLEAR_DAY")
                    },
                ),
                daily = DailyWeather(
                    temperature = listOf(
                        DailyRange("2024-12-15", max = 6.0, min = 0.0, avg = 3.0),
                        DailyRange("2024-12-16", max = 8.0, min = 1.0, avg = 4.5),
                        DailyRange("2024-12-17", max = 9.0, min = 2.0, avg = 5.5),
                        DailyRange("2024-12-18", max = 10.0, min = 3.0, avg = 6.5),
                        DailyRange("2024-12-19", max = 11.0, min = 4.0, avg = 7.5),
                        DailyRange("2024-12-20", max = 12.0, min = 5.0, avg = 8.5),
                        DailyRange("2024-12-21", max = 13.0, min = 6.0, avg = 9.5),
                    ),
                    skycon = listOf(
                        DailySkycon("2024-12-15", "CLOUDY"),
                        DailySkycon("2024-12-16", "CLEAR_DAY"),
                        DailySkycon("2024-12-17", "PARTLY_CLOUDY_DAY"),
                        DailySkycon("2024-12-18", "CLOUDY"),
                        DailySkycon("2024-12-19", "CLEAR_DAY"),
                        DailySkycon("2024-12-20", "CLEAR_DAY"),
                        DailySkycon("2024-12-21", "LIGHT_RAIN"),
                    ),
                    astro = listOf(
                        DailyAstro(
                            date = "2024-12-16",
                            sunrise = AstroTime("07:38"),
                            sunset = AstroTime("17:36"),
                        ),
                        DailyAstro(
                            date = "2024-12-17",
                            sunrise = AstroTime("07:39"),
                            sunset = AstroTime("17:37"),
                        ),
                    ),
                ),
                forecastKeypoint = "今天晴，适合出行",
            ),
        )
    }

    private fun sampleReport(): WeatherReport = WeatherReport(
        weather = sampleWeather(),
        lifeIndices = CaiyunLifeIndexResponse(
            status = "ok",
            result = LifeIndexResult(
                SportIndex = listOf(
                    LifeIndexEntry(
                        datetime = "2024-12-16T00:00:00+08:00",
                        level = 2,
                        desc = "适宜",
                        detail = "天气不错",
                    ),
                ),
            ),
        ),
    )

    private fun sampleVehiclePayload(): CaiyunVehicleLimitResponse = CaiyunVehicleLimitResponse(
        status = "ok",
        result = listOf(
            VehicleLimitDay(
                cityName = "西安市",
                date = "2024-12-15",
                limits = listOf(
                    VehicleLimitRule(limitNumber = "1,6", limitTime = "7:00-20:00", limitArea = "三环路以内", limitRule = "尾号限行"),
                ),
            ),
            VehicleLimitDay(
                cityName = "西安市",
                date = "2024-12-16",
                limits = listOf(
                    VehicleLimitRule(limitNumber = "3,8", limitTime = "7:00-20:00", limitArea = "三环路以内", limitRule = "尾号限行"),
                ),
            ),
            VehicleLimitDay(
                cityName = "西安市",
                date = "2024-12-17",
                limits = listOf(
                    VehicleLimitRule(limitNumber = "4,9", limitTime = "7:00-20:00", limitArea = "三环路以内", limitRule = "尾号限行"),
                ),
            ),
        ),
    )
}
