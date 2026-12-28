package com.trackr.feature.weather

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.trackr.core.network.weather.AqiTone
import com.trackr.core.network.weather.WeatherCity
import kotlinx.collections.immutable.persistentListOf

/**
 * 西安冬日真实抓包数据预览：
 * 长安区道路结冰黄色预警、-1° 轻度雾霾、分钟级降水、昨天/今天/明天三日对比、日出日落、
 * 西安 3、8 尾号限行与 8 项生活指数（全矢量图标）。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Preview(name = "西安冬日预警与限行实况", showBackground = true)
@Composable
private fun PreviewXianWinterWeatherScreen() {
    MaterialExpressiveTheme {
        WeatherScreen(
            state = WeatherUiState(
                location = WeatherLocation(
                    id = "076",
                    name = "西安 · 长安区",
                    longitude = 108.96799,
                    latitude = 34.073274,
                ),
                isLoading = false,
                expandedAlertIndices = setOf(0),
                expandedLifeFields = setOf("RoadConditionIndex"),
                selectedCityId = "076",
                syncableCity = WeatherCity(
                    id = "076",
                    name = "西安",
                    pinyin = "XiAn",
                    province = "陕西",
                    lat = 34.34157,
                    lng = 108.93977,
                    hot = true,
                ),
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
                            description = "受降雪和低温天气影响，预计未来24小时长安区可能出现对交通有影响的道路结冰，请注意防范。",
                            sourceLine = "国家预警信息发布中心 · 预警中",
                            colorLevel = "黄色",
                        ),
                    ),
                    minutely = MinutelyRainUi(
                        description = "未来两小时有小雪，随后转晴",
                        hasPrecipitation = true,
                        peakIntensity = 0.6,
                        bars = persistentListOf(
                            0.2f, 0.4f, 0.6f, 1f, 0.8f, 0.6f, 0.5f, 0.4f,
                            0.3f, 0.2f, 0.15f, 0.1f, 0.08f, 0.05f, 0.04f, 0.03f,
                            0.02f, 0.02f, 0.01f, 0.01f, 0f, 0f, 0f, 0f,
                        ),
                        intervalMinutes = 1,
                    ),
                    hourlyDescription = "阴，今天凌晨5点钟后转小雪，其后晴",
                    threeDay = persistentListOf(
                        ThreeDayPointUi(
                            role = ThreeDayRole.YESTERDAY,
                            dayLabel = "昨天",
                            dateLabel = "12/15",
                            skyconCode = "CLOUDY",
                            condition = "阴",
                            low = "-2°",
                            high = "3°",
                            lowValue = -2.0,
                            highValue = 3.0,
                            rangeLeft = 20f,
                            rangeWidth = 50f,
                        ),
                        ThreeDayPointUi(
                            role = ThreeDayRole.TODAY,
                            dayLabel = "今天",
                            dateLabel = "12/16",
                            skyconCode = "LIGHT_HAZE",
                            condition = "轻度雾霾",
                            low = "-4°",
                            high = "2°",
                            lowValue = -4.0,
                            highValue = 2.0,
                            highDelta = "-1°",
                            lowDelta = "-2°",
                            rangeLeft = 0f,
                            rangeWidth = 60f,
                        ),
                        ThreeDayPointUi(
                            role = ThreeDayRole.TOMORROW,
                            dayLabel = "明天",
                            dateLabel = "12/17",
                            skyconCode = "MODERATE_SNOW",
                            condition = "中雪",
                            low = "-2°",
                            high = "0°",
                            lowValue = -2.0,
                            highValue = 0.0,
                            highDelta = "-3°",
                            lowDelta = "持平",
                            rangeLeft = 20f,
                            rangeWidth = 35f,
                        ),
                    ),
                    hourly = persistentListOf(
                        HourlyPointUi("", true, "今天", "LIGHT_HAZE", "-1°", -1.0, null, 10, "3.8 m/s", "西北风"),
                        HourlyPointUi("01:00", false, "今天", "LIGHT_HAZE", "-1°", -1.0, null, 15, "3.6 m/s", "西北风"),
                        HourlyPointUi("05:00", false, "今天", "LIGHT_SNOW", "-2°", -2.0, "0.1mm", 60, "3.1 m/s", "北风"),
                        HourlyPointUi("06:00", false, "今天", "LIGHT_SNOW", "-3°", -3.0, "0.1mm", 65, "3.0 m/s", "北风"),
                        HourlyPointUi("12:00", false, "今天", "LIGHT_HAZE", "0°", 0.0, null, 10, "2.4 m/s", "东北风"),
                        HourlyPointUi("15:00", false, "今天", "LIGHT_HAZE", "2°", 2.0, null, 5, "2.0 m/s", "东风"),
                    ),
                    daily = persistentListOf(
                        DailyPointUi("今天", "12/16", "LIGHT_HAZE", "轻度雾霾", "-4°", "2°", -4.0, 2.0, 25f, 45f, "07:38", "17:36"),
                        DailyPointUi("明天", "12/17", "LIGHT_HAZE", "轻度雾霾", "-4°", "2°", -4.0, 2.0, 25f, 45f, "07:39", "17:37"),
                        DailyPointUi("周五", "12/18", "MODERATE_SNOW", "中雪", "-2°", "0°", -2.0, 0.0, 40f, 20f, "07:39", "17:37"),
                        DailyPointUi("周六", "12/19", "LIGHT_HAZE", "轻度雾霾", "-5°", "-1°", -5.0, -1.0, 15f, 35f, "07:40", "17:38"),
                    ),
                    life = LifeIndicesUi(
                        dateLabel = "2026-12-16",
                        items = persistentListOf(
                            LifeIndexUi("RoadConditionIndex", "路况", 8, "气温偏低", "低温可能导致路面结冰，建议减速行驶，注意候车防滑。"),
                            LifeIndexUi("DressingIndex", "穿衣", 8, "寒冷", "穿上毛衣、羽绒背心以及一件防风的外套。"),
                            LifeIndexUi("ColdRiskIndex", "感冒", 3, "易发", "综合天气季节考虑，易发感冒。"),
                            LifeIndexUi("TravelIndex", "旅游", 6, "不建议", "空气轻度污染，外出注意防护。"),
                            LifeIndexUi("SportIndex", "运动", 4, "较不宜", "空气质量较差，建议减少户外剧烈运动。"),
                            LifeIndexUi("UltravioletIndex", "紫外线", 2, "弱", "紫外线强度较弱，外出可涂抹低倍防晒。"),
                            LifeIndexUi("AnglingIndex", "钓鱼", 3, "较不宜", "气温偏低，水面可能结冰，注意安全。"),
                            LifeIndexUi("CarWashingIndex", "洗车", 2, "不宜", "有降雪可能，洗车后易再次弄脏。"),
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
                                limitRule = "灞桥区同西安市限行政策",
                            ),
                        ),
                    ),
                ),
            ),
            onEvent = {},
            onNavigateBack = {},
        )
    }
}
