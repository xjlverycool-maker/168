package com.trackr.feature.weather

import android.provider.Settings
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.domain.privacy.NearbyLocateMode
import com.trackr.core.model.ThemeMode
import com.trackr.core.model.UiMode
import com.trackr.core.network.weather.AqiTone
import com.trackr.core.network.weather.GeoPlace
import com.trackr.core.network.weather.WeatherCity
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 天气页 M3 Expressive UI 测试（Robolectric + Compose UI Test）。
 *
 * 夹具使用西安冬日抓包数据的形态：长安区道路结冰黄色预警、-1° 轻度雾霾、日出日落、
 * 西安今日限行 3、8 与 4 项生活指数（路况/运动/穿衣/感冒）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WeatherScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private val xian = WeatherCity(
        id = "076", name = "西安", pinyin = "XiAn", province = "陕西",
        lat = 34.2658, lng = 108.9541, hot = true,
    )
    private val beijing = WeatherCity(
        id = "027", name = "北京", pinyin = "BeiJing", province = "北京",
        lat = 39.9042, lng = 116.4074, hot = true,
    )
    private val shanghai = WeatherCity(
        id = "034", name = "上海", pinyin = "ShangHai", province = "上海",
        lat = 31.2304, lng = 121.4737,
    )

    private fun xianState(
        expandedAlerts: Set<Int> = emptySet(),
        expandedLife: Set<String> = emptySet(),
        selectedLifeDate: String? = "2026-12-16",
    ): WeatherUiState = WeatherUiState(
        location = WeatherLocation(
            id = "076",
            name = "西安 · 长安区",
            longitude = 108.96799,
            latitude = 34.073274,
        ),
        isLoading = false,
        report = WeatherReportUi(
            current = CurrentWeatherUi(
                skyconCode = "LIGHT_HAZE",
                condition = "轻度雾霾",
                temperature = -1,
                feelsLike = -3,
                keypoint = "空气不太好，在室内休息休息吧",
                humidity = "83%",
                windSpeed = "3.8 m/s",
                windDirection = "西北风",
                aqi = 102,
                aqiDescription = "轻度污染",
                aqiTone = AqiTone.WARN,
                visibility = "9.5 km",
                updatedAt = "12月16日 00:11",
                sunrise = "07:38",
                sunset = "17:36",
            ),
            alerts = persistentListOf(
                AlertUi(
                    title = "长安区气象台发布道路结冰黄色预警[Ⅲ级/较重]",
                    description = "预计未来24小时内长安区可能出现对交通有影响的道路结冰，请注意防范。",
                    sourceLine = "国家预警信息发布中心 · 预警中",
                    colorLevel = "黄色",
                ),
            ),
            minutely = MinutelyRainUi(
                description = "未来两小时不会下雨",
                hasPrecipitation = false,
            ),
            threeDay = persistentListOf(
                ThreeDayPointUi(
                    role = ThreeDayRole.YESTERDAY,
                    dayLabel = "昨天",
                    dateLabel = "12/15",
                    skyconCode = "CLOUDY",
                    condition = "阴",
                    low = "-5°",
                    high = "1°",
                    lowValue = -5.0,
                    highValue = 1.0,
                    rangeLeft = 0f,
                    rangeWidth = 55f,
                ),
                ThreeDayPointUi(
                    role = ThreeDayRole.TODAY,
                    dayLabel = "今天",
                    dateLabel = "12/16",
                    skyconCode = "CLEAR_DAY",
                    condition = "晴",
                    low = "-3°",
                    high = "4°",
                    lowValue = -3.0,
                    highValue = 4.0,
                    highDelta = "+3°",
                    lowDelta = "+2°",
                    rangeLeft = 20f,
                    rangeWidth = 65f,
                ),
                ThreeDayPointUi(
                    role = ThreeDayRole.TOMORROW,
                    dayLabel = "明天",
                    dateLabel = "12/17",
                    skyconCode = "CLOUDY",
                    condition = "多云",
                    low = "-2°",
                    high = "6°",
                    lowValue = -2.0,
                    highValue = 6.0,
                    highDelta = "+5°",
                    lowDelta = "+3°",
                    rangeLeft = 30f,
                    rangeWidth = 60f,
                ),
            ),
            hourlyDescription = "未来两小时不会下雨",
            hourly = persistentListOf(
                HourlyPointUi(
                    hourLabel = "",
                    isNow = true,
                    dayLabel = "今天",
                    skyconCode = "LIGHT_HAZE",
                    temperature = "-1°",
                    rain = null,
                ),
                HourlyPointUi(
                    hourLabel = "01:00",
                    isNow = false,
                    dayLabel = "明天",
                    skyconCode = "CLEAR_NIGHT",
                    temperature = "-2°",
                    rain = null,
                ),
                HourlyPointUi(
                    hourLabel = "02:00",
                    isNow = false,
                    dayLabel = "明天",
                    skyconCode = "LIGHT_SNOW",
                    temperature = "-3°",
                    rain = "0.4mm",
                ),
            ),
            daily = persistentListOf(
                DailyPointUi(
                    dayLabel = "今天",
                    dateLabel = "12/16",
                    skyconCode = "HAZE",
                    condition = "雾霾",
                    low = "-3°",
                    high = "4°",
                    rangeLeft = 0f,
                    rangeWidth = 50f,
                    sunrise = "07:38",
                    sunset = "17:36",
                    dateKey = "2026-12-16",
                ),
                DailyPointUi(
                    dayLabel = "明天",
                    dateLabel = "12/17",
                    skyconCode = "CLOUDY",
                    condition = "多云",
                    low = "-2°",
                    high = "6°",
                    rangeLeft = 20f,
                    rangeWidth = 35f,
                    sunrise = "07:39",
                    sunset = "17:37",
                    dateKey = "2026-12-17",
                ),
                DailyPointUi(
                    dayLabel = "周四",
                    dateLabel = "12/18",
                    skyconCode = "CLEAR_DAY",
                    condition = "晴",
                    low = "0°",
                    high = "8°",
                    rangeLeft = 40f,
                    rangeWidth = 40f,
                    dateKey = "2026-12-18",
                ),
            ),
            life = LifeIndicesUi(
                dateLabel = "12月16日",
                dateKey = "2026-12-16",
                items = persistentListOf(
                    LifeIndexUi(
                        field = "RoadConditionIndex",
                        label = "路况",
                        level = 3,
                        desc = "较不宜",
                        detail = "路面结冰，驾车请减速慢行并保持车距",
                    ),
                    LifeIndexUi(
                        field = "SportIndex",
                        label = "运动",
                        level = 2,
                        desc = "较适宜",
                        detail = "天气寒冷，建议室内运动",
                    ),
                    LifeIndexUi(
                        field = "DressingIndex",
                        label = "穿衣",
                        level = 5,
                        desc = "寒冷",
                        detail = "建议穿羽绒服、厚毛衣等冬季服装",
                    ),
                    LifeIndexUi(
                        field = "ColdIndex",
                        label = "感冒",
                        level = 4,
                        desc = "易发",
                        detail = "昼夜温差大，注意保暖",
                    ),
                ),
            ),
            lifeDays = persistentListOf(
                LifeIndicesUi(
                    dateLabel = "2026-12-16",
                    dateKey = "2026-12-16",
                    items = persistentListOf(
                        LifeIndexUi(
                            field = "DressingIndex",
                            label = "穿衣",
                            level = 5,
                            desc = "寒冷",
                            detail = "建议穿羽绒服、厚毛衣等冬季服装",
                        ),
                    ),
                ),
                LifeIndicesUi(
                    dateLabel = "2026-12-17",
                    dateKey = "2026-12-17",
                    items = persistentListOf(
                        LifeIndexUi(
                            field = "DressingIndex",
                            label = "穿衣",
                            level = 4,
                            desc = "较冷",
                            detail = "建议穿棉服或厚外套",
                        ),
                    ),
                ),
            ),
        ),
        vehicleLimitState = VehicleLimitUiState.Loaded(
            VehicleLimitUi(
                cityName = "西安",
                date = "2026-12-16",
                rules = persistentListOf(
                    VehicleLimitRuleUi(
                        limitNumber = "3、8",
                        limitTime = "工作日7:00—20:00",
                        limitArea = "行政区域内，以西安绕城高速以内区域为中心",
                        limitRule = "外埠及本地燃油机动车按尾号限行",
                    ),
                ),
            ),
        ),
        expandedAlertIndices = expandedAlerts,
        expandedLifeFields = expandedLife,
        selectedCityId = "076",
        syncableCity = xian,
        selectedLifeDate = selectedLifeDate,
    )

    private fun render(
        state: WeatherUiState,
        events: MutableList<WeatherEvent> = mutableListOf(),
        onBack: MutableList<Unit> = mutableListOf(),
        elder: Boolean = false,
        heroAnimation: Boolean = false,
    ) {
        rule.setContent {
            TrackrTheme(
                uiMode = if (elder) UiMode.Elder else UiMode.Standard,
                themeMode = ThemeMode.Light,
            ) {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    // 测试默认关闭顶部头图 Lottie：无限循环动画会阻塞 composeTestRule.waitForIdle
                    LocalWeatherHeroAnimationEnabled provides heroAnimation,
                    LocalDensity provides Density(
                        density = density.density,
                        fontScale = if (elder) 1.3f else 1f,
                    )
                ) {
                    WeatherScreen(
                        state = state,
                        onEvent = { events += it },
                        onNavigateBack = { onBack += Unit },
                    )
                }
            }
        }
    }

    private fun scrollToText(text: String) {
        rule.onNodeWithTag("weather_content").performScrollToNode(hasText(text, substring = true))
    }

    private fun scrollToTag(tag: String) {
        rule.onNodeWithTag("weather_content").performScrollToNode(hasTestTag(tag))
    }

    // ---------- 主流程：西安冬日实况 ----------

    @Test
    fun xianWinterReport_rendersWarningHeroVehicleLimitAndLifeSections() {
        render(xianState())

        rule.onNodeWithTag("weather_root").assertIsDisplayed()
        rule.onNodeWithText("西安 · 长安区").assertIsDisplayed()

        // 黄色道路结冰预警
        rule.onNodeWithText("长安区气象台发布道路结冰黄色预警[Ⅲ级/较重]").assertIsDisplayed()
        rule.onNodeWithText("展开").assertIsDisplayed()

        // Hero 主卡：-1° 轻度雾霾、体感、AQI 徽章、出行要点、实况指标、日出日落
        rule.onNodeWithText("-1").assertIsDisplayed()
        rule.onNodeWithText("轻度雾霾").assertIsDisplayed()
        rule.onNodeWithText("体感 -3°C").assertIsDisplayed()
        rule.onNodeWithTag("weather_forecast_keypoint_pill").assertIsDisplayed()
        rule.onNodeWithText("空气不太好，在室内休息休息吧").assertIsDisplayed()
        rule.onNodeWithText("AQI 102 · 轻度污染").assertIsDisplayed()
        scrollToText("日出 07:38")
        rule.onNodeWithText("日出 07:38").assertIsDisplayed()
        rule.onNodeWithText("日落 17:36").assertIsDisplayed()
        rule.onNodeWithText("西北风").assertIsDisplayed()
        rule.onNodeWithText("3.8 m/s").assertIsDisplayed()

        // 同步公交城市按钮
        scrollToTag("weather_sync_city")
        rule.onNodeWithText("设为公交查询城市 · 西安").assertIsDisplayed()

        // 限行卡片：城市、日期、尾号 3、8 与时段区域
        scrollToTag("weather_vehicle_card")
        rule.onNodeWithText("今日尾号限行").assertIsDisplayed()
        rule.onNodeWithText("3、8").assertIsDisplayed()
        rule.onNodeWithText("工作日7:00—20:00").assertIsDisplayed()
        rule.onNodeWithText("2026-12-16").assertIsDisplayed()

        // 逐小时：现在高亮 + 降水毫米提示
        scrollToTag("weather_hourly_card")
        rule.onNodeWithText("逐小时预报").assertIsDisplayed()
        rule.onNodeWithText("现在").assertIsDisplayed()
        rule.onNodeWithText("0.4mm").assertIsDisplayed()

        // 分钟级降水 + 三日对比（昨天 · 今天 · 明天）
        scrollToText("分钟级降水")
        rule.onNodeWithText("分钟级降水").assertIsDisplayed()
        rule.onNodeWithText("未来两小时不会下雨").assertIsDisplayed()
        scrollToText("三日温度对比")
        rule.onNodeWithText("三日温度对比").assertIsDisplayed()
        scrollToText("较昨日 最高 +3°")
        rule.onNodeWithText("较昨日 最高 +3° · 最低 +2°").assertIsDisplayed()
        rule.onNodeWithTag("weather_three_day_yesterday").assertIsDisplayed()

        // 逐日趋势
        scrollToTag("weather_daily_card")
        rule.onNodeWithText("3 日天气趋势").assertIsDisplayed()
        // 12/17 同时出现在三日对比的“明天”与逐日列表，断言逐日列表末项 12/18 以唯一命中
        rule.onNodeWithText("12/18").assertIsDisplayed()

        // 生活与出行指数
        scrollToText("生活与出行指数")
        rule.onNodeWithText("生活与出行指数").assertIsDisplayed()
        rule.onNodeWithText("路况").assertIsDisplayed()
        rule.onNodeWithText("较不宜").assertIsDisplayed()
        rule.onNodeWithText("运动").assertIsDisplayed()

        // 页脚缓存说明
        scrollToText("数据来自彩云天气")
        rule.onNodeWithText("数据来自彩云天气 · 已做 30 分钟本地缓存").assertIsDisplayed()
    }

    @Test
    fun blankKeypoint_hidesForecastKeypointPillWithoutPlaceholder() {
        val base = xianState()
        val report = base.report ?: error("夹具缺少 report")
        render(
            base.copy(
                report = report.copy(current = report.current.copy(keypoint = "   ")),
            )
        )

        rule.onNodeWithText("西安 · 长安区").assertIsDisplayed()
        rule.onNodeWithTag("weather_forecast_keypoint_pill").assertDoesNotExist()
    }

    // ---------- 交互事件 ----------

    @Test
    fun alertClick_emitsToggleAlertExpand() {
        val events = mutableListOf<WeatherEvent>()
        render(xianState(), events = events)

        rule.onNodeWithTag("weather_alert_item_0").performClick()
        assertEquals(listOf<WeatherEvent>(WeatherEvent.ToggleAlertExpand(0)), events)
    }

    @Test
    fun expandedAlertAndLifeIndex_showDetails_andCollapseAffordance() {
        render(xianState(expandedAlerts = setOf(0), expandedLife = setOf("RoadConditionIndex")))

        // 预警展开：防御指南与来源行可见，按钮变为「收起」
        rule.onNodeWithText("收起").assertIsDisplayed()
        rule.onNodeWithText("预计未来24小时内长安区可能出现对交通有影响的道路结冰，请注意防范。")
            .assertIsDisplayed()
        rule.onNodeWithText("国家预警信息发布中心 · 预警中").assertIsDisplayed()

        // 生活指数展开：路况详情可见，未展开的运动指数详情不可见
        scrollToText("生活与出行指数")
        rule.onNodeWithText("路面结冰，驾车请减速慢行并保持车距").assertIsDisplayed()
        rule.onNodeWithText("天气寒冷，建议室内运动").assertDoesNotExist()
    }

    @Test
    fun lifeIndexClick_emitsToggleLifeIndexExpand() {
        val events = mutableListOf<WeatherEvent>()
        render(xianState(), events = events)

        scrollToText("生活与出行指数")
        rule.onNodeWithTag("weather_life_item_RoadConditionIndex").performClick()
        rule.onNodeWithTag("weather_life_item_SportIndex").performClick()

        assertEquals(
            listOf<WeatherEvent>(
                WeatherEvent.ToggleLifeIndexExpand("RoadConditionIndex"),
                WeatherEvent.ToggleLifeIndexExpand("SportIndex"),
            ),
            events,
        )
    }

    @Test
    fun vehicleLimitError_showsRetryInsideCard_andClickEmitsRetry() {
        val events = mutableListOf<WeatherEvent>()
        render(
            xianState().copy(
                vehicleLimitState = VehicleLimitUiState.Error("网络异常，请检查网络后重试"),
            ),
            events = events,
        )

        // 主天气仍正常展示，限行卡片局部降级
        rule.onNodeWithText("轻度雾霾").assertIsDisplayed()
        scrollToTag("weather_vehicle_card")
        rule.onNodeWithText("限行信息暂不可用").assertIsDisplayed()
        rule.onNodeWithText("重试").performClick()

        assertEquals(listOf<WeatherEvent>(WeatherEvent.RetryVehicleLimit), events)
    }

    @Test
    fun vehicleLimitFreeToday_showsNoRestrictionBadge() {
        render(
            xianState().copy(
                vehicleLimitState = VehicleLimitUiState.Loaded(
                    VehicleLimitUi(
                        cityName = "西安",
                        date = "2026-12-16",
                        rules = persistentListOf(),
                        emptyReason = VehicleEmptyReason.FREE_TODAY,
                    ),
                ),
            )
        )

        scrollToTag("weather_vehicle_card")
        rule.onNodeWithText("西安 · 今日不限行").assertIsDisplayed()
    }

    @Test
    fun vehicleLimitLoading_showsInlineProgressText() {
        render(xianState().copy(vehicleLimitState = VehicleLimitUiState.Loading))

        scrollToTag("weather_vehicle_card")
        rule.onNodeWithText("正在查询当地今日限行政策…").assertIsDisplayed()
    }

    @Test
    fun topBarActions_emitRefreshLocateOpenCitySheetAndBack() {
        val events = mutableListOf<WeatherEvent>()
        val back = mutableListOf<Unit>()
        render(xianState(), events = events, onBack = back)

        rule.onNodeWithContentDescription("返回").performClick()
        assertEquals(1, back.size)

        rule.onNodeWithContentDescription("刷新天气数据").performClick()
        rule.onNodeWithTag("weather_locate").performClick()
        rule.onNodeWithTag("weather_city_trigger").performClick()

        assertEquals(
            listOf<WeatherEvent>(
                WeatherEvent.Refresh,
                WeatherEvent.RequestCurrentLocation,
                WeatherEvent.OpenCitySheet,
            ),
            events,
        )
    }

    @Test
    fun syncCityButton_emitsSyncCityToBus() {
        val events = mutableListOf<WeatherEvent>()
        render(xianState(), events = events)

        scrollToTag("weather_sync_city")
        rule.onNodeWithTag("weather_sync_city").performClick()

        assertEquals(listOf<WeatherEvent>(WeatherEvent.SyncCityToBus(xian)), events)
    }

    // ---------- 定位标签与展开折叠 ----------

    @Test
    fun locateModeChip_showsCurrentMode_andClickEmitsCycleLocateMode() {
        val events = mutableListOf<WeatherEvent>()
        render(
            xianState().copy(locateMode = NearbyLocateMode.OFF, isLocationEnabled = false),
            events = events,
        )

        rule.onNodeWithText("定位关闭").assertIsDisplayed()
        rule.onNodeWithTag("weather_location_mode_chip").performClick()
        assertEquals(listOf<WeatherEvent>(WeatherEvent.CycleLocateMode), events)
    }

    @Test
    fun expandedHourlyAndDaily_showCollapseLabel_andClickEmitsToggleEvents() {
        // 夹具扩展为 30 小时逐小时 + 10 天逐日，才能出现展开 / 收起入口
        val base = xianState()
        val baseReport = base.report!!
        val manyHourly = (0 until 30).map { index ->
                HourlyPointUi(
                    hourLabel = "${(index % 24).toString().padStart(2, '0')}:00",
                    isNow = index == 0,
                    dayLabel = if (index < 12) "今天" else "明天",
                    skyconCode = "CLEAR_DAY",
                    temperature = "${index % 10}°",
                    temperatureValue = (index % 10).toDouble(),
                    rainChance = index * 3,
                    windSpeed = "2.0 m/s",
                )
        }.toPersistentList()
        val manyDaily = (0 until 10).map { index ->
                DailyPointUi(
                    dayLabel = "第${index + 1}天",
                    dateLabel = "12/${(16 + index).toString().padStart(2, '0')}",
                    skyconCode = "CLEAR_DAY",
                    condition = "晴",
                    low = "0°",
                    high = "8°",
                    lowValue = 0.0,
                    highValue = 8.0,
                    rangeLeft = 10f * index,
                    rangeWidth = 30f,
                )
        }.toPersistentList()
        val events = mutableListOf<WeatherEvent>()
        render(
            base.copy(
                report = baseReport.copy(hourly = manyHourly, daily = manyDaily),
                isHourlyExpanded = true,
                isDailyExpanded = false,
            ),
            events = events,
        )

        scrollToTag("weather_hourly_card")
        rule.onNodeWithText("收起至 24 小时").assertIsDisplayed()
        rule.onNodeWithTag("weather_hourly_toggle").performClick()

        scrollToTag("weather_daily_card")
        rule.onNodeWithText("展开全部 10 天").assertIsDisplayed()
        rule.onNodeWithTag("weather_daily_toggle").performClick()

        assertEquals(
            listOf<WeatherEvent>(WeatherEvent.ToggleHourlyExpand, WeatherEvent.ToggleDailyExpand),
            events,
        )
    }

    @Test
    fun minutelyRainWithPrecipitation_showsTrendBars() {
        val base = xianState()
        render(
            base.copy(
                report = base.report!!.copy(
                    minutely = MinutelyRainUi(
                        description = "未来两小时有小雨",
                        hasPrecipitation = true,
                        peakIntensity = 1.2,
                        bars = persistentListOf(0.2f, 0.5f, 1f, 0.6f, 0.3f, 0.1f),
                        intervalMinutes = 1,
                    ),
                ),
            )
        )

        scrollToText("分钟级降水")
        rule.onNodeWithText("未来两小时有小雨").assertIsDisplayed()
        rule.onNodeWithText("峰值 1.2mm/h").assertIsDisplayed()
        rule.onNodeWithTag("weather_minutely_bars").assertIsDisplayed()
    }

    // ---------- 加载 / 错误态 ----------

    @Test
    fun loadingState_showsWavyIndicatorAndText() {
        render(WeatherUiState(isLoading = true, report = null))

        rule.onNodeWithTag("weather_loading").assertIsDisplayed()
        rule.onNodeWithText("正在连接天气服务…").assertIsDisplayed()
    }

    @Test
    fun errorState_showsFallbackAndRetryEmitsRefresh() {
        val events = mutableListOf<WeatherEvent>()
        render(
            WeatherUiState(
                isLoading = false,
                report = null,
                errorMessage = "请求失败（HTTP 502）",
                vehicleLimitState = VehicleLimitUiState.Loading,
            ),
            events = events,
        )

        rule.onNodeWithTag("weather_error").assertIsDisplayed()
        rule.onNodeWithText("天气数据加载失败").assertIsDisplayed()
        rule.onNodeWithText("请求失败（HTTP 502）").assertIsDisplayed()
        rule.onNodeWithTag("weather_retry").performClick()

        assertEquals(listOf<WeatherEvent>(WeatherEvent.Refresh), events)
    }

    // ---------- 城市切换面板 ----------

    @Test
    fun citySheet_showsHotCities_searchAndList_emitEvents() {
        val events = mutableListOf<WeatherEvent>()
        render(
            xianState().copy(
                isCitySheetOpen = true,
                filteredCities = persistentListOf(xian, beijing, shanghai),
                hotCities = persistentListOf(xian, beijing),
            ),
            events = events,
        )
        rule.waitForIdle()

        rule.onNodeWithTag("weather_city_sheet").assertIsDisplayed()
        rule.onNodeWithText("热门城市").assertIsDisplayed()
        rule.onNodeWithTag("weather_hot_city_076").assertIsDisplayed().assertIsSelected()
        rule.onNodeWithTag("weather_hot_city_076").performClick()

        rule.onNodeWithTag("weather_city_search").performTextInput("北京")
        rule.waitForIdle()
        rule.onNodeWithTag("weather_city_row_027").performClick()
        rule.onNodeWithTag("weather_city_use_location").performClick()

        assertTrue(events.contains(WeatherEvent.SelectCity(xian)))
        assertTrue(events.contains(WeatherEvent.UpdateCityQuery("北京")))
        assertTrue(events.contains(WeatherEvent.SelectCity(beijing)))
        assertTrue(events.contains(WeatherEvent.RequestCurrentLocation))
    }

    @Test
    fun citySheetEmptyResults_showsEmptyHint() {
        render(
            xianState().copy(
                isCitySheetOpen = true,
                citySearchQuery = "zzz",
                filteredCities = persistentListOf(),
                hotCities = persistentListOf(),
            )
        )
        rule.waitForIdle()

        rule.onNodeWithTag("weather_city_sheet").assertIsDisplayed()
        rule.onNodeWithText("没有找到匹配的城市").assertIsDisplayed()
    }

    @Test
    fun citySheetGeoSearching_showsOnlineSearchHint() {
        render(
            xianState().copy(
                isCitySheetOpen = true,
                citySearchQuery = "滴道",
                filteredCities = persistentListOf(),
                hotCities = persistentListOf(),
                isGeoSearching = true,
            )
        )
        rule.waitForIdle()

        rule.onNodeWithTag("weather_geo_searching").assertIsDisplayed()
        rule.onNodeWithText("正在搜索候选区县…").assertIsDisplayed()
        rule.onNodeWithText("没有找到匹配的城市").assertDoesNotExist()
    }

    @Test
    fun citySheetGeoResults_showCandidates_andClickEmitsSelectGeoPlace() {
        val place = GeoPlace(
            name = "滴道区",
            address = "黑龙江省 鸡西市 滴道区",
            latitude = 45.349068,
            longitude = 130.844193,
        )
        val events = mutableListOf<WeatherEvent>()
        render(
            xianState().copy(
                isCitySheetOpen = true,
                citySearchQuery = "滴道",
                filteredCities = persistentListOf(),
                hotCities = persistentListOf(),
                geoSearchResults = persistentListOf(place),
            ),
            events = events,
        )
        rule.waitForIdle()

        rule.onNodeWithText("候选区县（在线）").assertIsDisplayed()
        rule.onNodeWithTag("weather_geo_results").assertIsDisplayed()
        rule.onNodeWithText("滴道区").assertIsDisplayed()
        rule.onNodeWithText("黑龙江省 鸡西市 滴道区").assertIsDisplayed()
        rule.onNodeWithTag("weather_geo_row_0").performClick()

        assertEquals(listOf<WeatherEvent>(WeatherEvent.SelectGeoPlace(place)), events)
    }

    // ---------- 生活指数与逐日日期联动 ----------

    @Test
    fun dailyRowClick_emitsSelectLifeDate_andSelectedRowIsHighlighted() {
        val events = mutableListOf<WeatherEvent>()
        render(xianState(selectedLifeDate = "2026-12-17"), events = events)

        scrollToTag("weather_daily_row_2026-12-17")
        rule.onNodeWithTag("weather_daily_row_2026-12-17").performClick()

        assertEquals(listOf<WeatherEvent>(WeatherEvent.SelectLifeDate("2026-12-17")), events)
        rule.onNodeWithTag("weather_daily_row_2026-12-17").assertIsDisplayed()
    }

    @Test
    fun lifeDayWithoutItems_showsEmptyHintInsteadOfGrid() {
        val base = xianState(selectedLifeDate = "2026-12-30")
        render(
            base.copy(
                report = base.report!!.copy(
                    life = LifeIndicesUi(dateLabel = "2026-12-30", dateKey = "2026-12-30"),
                ),
            )
        )

        scrollToTag("weather_life_card")
        rule.onNodeWithText("2026-12-30").assertIsDisplayed()
        rule.onNodeWithText("当日暂无生活指数").assertIsDisplayed()
        rule.onNodeWithTag("weather_life_item_RoadConditionIndex").assertDoesNotExist()
    }

    @Test
    fun selectedLifeDay_rendersThatDaysAdviceInGrid() {
        val base = xianState(selectedLifeDate = "2026-12-17")
        val report = base.report ?: error("夹具缺少 report")
        val day17 = report.lifeDays[1]
        render(
            base.copy(
                report = report.copy(life = day17),
            )
        )

        scrollToTag("weather_life_card")
        rule.onNodeWithText("2026-12-17").assertIsDisplayed()
        rule.onNodeWithTag("weather_life_item_DressingIndex").assertIsDisplayed()
        rule.onNodeWithText("较冷").assertIsDisplayed()
        rule.onNodeWithText("建议穿棉服或厚外套").assertDoesNotExist()
    }

    @Test
    fun lifeCardHidden_whenNoLifeDaysAndNoItems() {
        val base = xianState()
        render(
            base.copy(
                report = base.report!!.copy(
                    life = LifeIndicesUi(),
                    lifeDays = persistentListOf(),
                ),
            )
        )

        scrollToTag("weather_vehicle_card")
        rule.onNodeWithTag("weather_life_card").assertDoesNotExist()
        rule.onNodeWithTag("weather_vehicle_card").assertIsDisplayed()
    }

    // ---------- 头图 Lottie 动效与降级 ----------

    @Test
    fun heroAnimationDisabled_defaultsToStaticGlyph() {
        render(xianState())

        rule.onNodeWithTag("weather_hero_static_icon").assertIsDisplayed()
        rule.onNodeWithTag("weather_hero_lottie").assertDoesNotExist()
    }

    @Test
    fun reducedMotion_disablesHeroLottieAndFallsBackToStaticGlyph() {
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        val previous = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        try {
            render(xianState(), heroAnimation = true)

            rule.onNodeWithTag("weather_hero_static_icon").assertIsDisplayed()
            rule.onNodeWithTag("weather_hero_lottie").assertDoesNotExist()
        } finally {
            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, previous)
        }
    }

    @Test
    fun heroAnimationEnabled_rendersLottieAndAdvancesFrames_withoutBlockingIdle() {
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        rule.mainClock.autoAdvance = false
        render(xianState(), heroAnimation = true)

        // 资源读取 + 组合解析在 IO 线程异步完成；手动推进帧直到动态图标出现（不等待空闲）
        val deadline = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < deadline &&
            rule.onAllNodesWithTag("weather_hero_lottie").fetchSemanticsNodes().isEmpty()
        ) {
            rule.mainClock.advanceTimeByFrame()
            Thread.sleep(10)
        }
        rule.onNodeWithTag("weather_hero_lottie").assertExists()
        rule.onNodeWithTag("weather_hero_static_icon").assertDoesNotExist()

        // 无限循环动画连续推进 30 帧仍可响应，不会被测试时钟判定为永远不空闲
        repeat(30) { rule.mainClock.advanceTimeByFrame() }
        rule.onNodeWithTag("weather_hero_lottie").assertExists()
    }

    @Test
    fun bundledWeatherLottieAssets_arePackagedAndWithinBudget() {
        val context = RuntimeEnvironment.getApplication()
        val assets = listOf(
            "clear-day.json",
            "clear-night.json",
            "partly-cloudy-day.json",
            "partly-cloudy-night.json",
            "overcast.json",
            "haze-day.json",
            "rain.json",
            "thunderstorms-rain.json",
            "fog.json",
            "snow.json",
            "wind.json",
            "not-available.json",
        )
        var totalBytes = 0
        assets.forEach { name ->
            val bytes = context.assets
                .open("composeResources/com.trackr.feature.weather.resources/files/weather_lottie/$name")
                .use { it.readBytes() }
            totalBytes += bytes.size
            val text = bytes.decodeToString()
            assertTrue("$name 应为有效 Lottie JSON", text.contains("\"v\"") && text.contains("\"layers\""))
        }
        assertTrue(
            "12 个 Lottie 资源总体积应 ≤ 300KB，实际 ${totalBytes / 1024}KB",
            totalBytes in 1..(300 * 1024),
        )
    }

    // ---------- 长辈模式大字号 ----------

    @Test
    fun elderModeLargeFont_rendersCoreSectionsWithoutOverlap() {
        render(xianState(), elder = true)

        // 顶部城市与预警仍可见
        rule.onNodeWithText("西安 · 长安区").assertIsDisplayed()
        rule.onNodeWithText("长安区气象台发布道路结冰黄色预警[Ⅲ级/较重]").assertIsDisplayed()

        // 温度与天空状态在 Hero 行内左右分列，不应互相重叠
        val temperature = rule.onNodeWithText("-1").fetchSemanticsNode().boundsInRoot
        val condition = rule.onNodeWithText("轻度雾霾").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "长辈模式下温度与天空状态重叠：$temperature vs $condition",
            temperature.right <= condition.left + 1f || temperature.bottom <= condition.top + 1f,
        )
        rule.onNodeWithText("轻度雾霾").assertIsDisplayed()

        // 限行尾号与时段分列展示，密集文本不应叠在一起
        scrollToTag("weather_vehicle_card")
        rule.onNodeWithText("3、8").assertIsDisplayed()
        rule.onNodeWithText("工作日7:00—20:00").assertIsDisplayed()
        val numberBounds = rule.onNodeWithText("3、8").fetchSemanticsNode().boundsInRoot
        val timeBounds = rule.onNodeWithText("工作日7:00—20:00").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "长辈模式下尾号徽章与限行时段重叠：$numberBounds vs $timeBounds",
            numberBounds.right <= timeBounds.left + 1f || numberBounds.bottom <= timeBounds.top + 1f,
        )

        // 生活指数网格大字号下仍可滚动到达
        scrollToText("生活与出行指数")
        rule.onNodeWithText("路况").assertIsDisplayed()
        rule.onNodeWithText("较不宜").assertIsDisplayed()
    }
}
