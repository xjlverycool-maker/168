package com.trackr.feature.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.model.DiscoverAirItem
import com.trackr.core.model.DiscoverContentItem
import com.trackr.core.model.DiscoverFeed
import com.trackr.core.model.DiscoverHotItem
import com.trackr.core.model.DiscoverMemeItem
import com.trackr.core.model.DiscoverRecruitItem
import com.trackr.core.model.DiscoverWeather
import com.trackr.core.model.DiscoverWeatherHour
import com.trackr.core.model.DiscoverWeiboItem
import com.trackr.core.network.weather.WeatherCity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DiscoverScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val city = WeatherCity("076", "西安", "XiAn", "陕西", 34.2658, 108.9541)
    private val shanghai = WeatherCity("034", "上海", "ShangHai", "上海", 31.2304, 121.4737)
    private val beijing = WeatherCity("027", "北京", "BeiJing", "北京", 39.9042, 116.4074)

    private fun feed() = DiscoverFeed(
        title = "一觉醒来「西安」发生了什么？",
        cityName = "西安",
        dt = "2026-12-19 08:00",
        weather = DiscoverWeather(
            hourlyList = listOf(DiscoverWeatherHour(condition = "晴", predictHour = "8", temp = "3")),
            sunRise = "2026-12-19 07:35:00",
            sunSet = "2026-12-19 17:38:00",
            tempHigh = "9",
            tempLow = "-1",
        ),
        hots = listOf(
            DiscoverHotItem(
                title = "热点一",
                desc = "热点一摘要",
                img = "https://img.example.com/1.jpg",
                link = "https://example.com/news/1",
                publishDate = "2026-12-19 07:30:00",
            ),
            DiscoverHotItem(
                title = "热点二",
                desc = "热点二摘要",
                img = "",
                link = "https://example.com/news/2",
                publishDate = "2026-12-19 07:00:00",
            ),
        ),
        contents = listOf(
            DiscoverContentItem(
                title = "城市影像展",
                tag = "展览",
                showDesc = "展览说明",
                showDate = "2026.12.01-2026.12.31",
                address = "西安美术馆",
                price = "19-36",
                img = "https://img.example.com/show.jpg",
                link = "https://example.com/show",
                poiName = "西安美术馆",
                coordinate = "108.9541,34.2658",
                routeDesc = "乘坐1路到达美术馆下车",
            ),
        ),
        recruits = listOf(
            DiscoverRecruitItem(
                unitName = "西安公交集团",
                job = "站务员",
                num = "若干",
                address = "西安-雁塔区",
                dealLine = "2027.01.01",
                link = "https://example.com/job",
            ),
        ),
        airs = listOf(
            DiscoverAirItem(
                departure = "西安",
                destination = "北京",
                price = "219",
                departureDate = "2026-12-23",
                link = "https://example.com/air",
            ),
        ),
        wbs = listOf(
            DiscoverWeiboItem(title = "热搜一", link = "https://example.com/weibo/1", tag = "热", order = 1),
            DiscoverWeiboItem(title = "热搜二", link = "https://example.com/weibo/2", tag = "新", order = 2),
        ),
    )

    private fun render(
        state: DiscoverUiState,
        events: MutableList<DiscoverEvent> = mutableListOf(),
        openedWeather: MutableList<WeatherCity> = mutableListOf(),
        openedLinks: MutableList<String> = mutableListOf(),
    ) {
        rule.setContent {
            TrackrTheme {
                DiscoverScreen(
                    state = state,
                    onEvent = { events += it },
                    onOpenWeather = { openedWeather += it },
                    onOpenLink = { openedLinks += it },
                    imageContent = { _, _, modifier ->
                        Box(
                            modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        )
                    },
                )
            }
        }
    }

    private fun contentState(feed: DiscoverFeed = feed(), activeCity: WeatherCity = city) =
        DiscoverUiState(city = activeCity, feed = DiscoverFeedUiState.Content(feed))

    private fun scrollTo(text: String) {
        rule.onNodeWithTag("discover_content").performScrollToNode(hasText(text, substring = true))
    }

    private fun scrollToTag(tag: String) {
        rule.onNodeWithTag("discover_content").performScrollToNode(hasTestTag(tag))
    }

    @Test
    fun content_rendersOfficialModules_hotspotWeatherHotsContentsRecruitsAirsWeibo() {
        render(contentState())

        rule.onNodeWithTag("discover_content").assertIsDisplayed()
        // 顶部 Hotspot 卡片：同一张背景图 + 城市名（「今日西安」「一觉醒来「西安」发生了啥」）
        rule.onNodeWithTag("discover_hotspot_card").assertIsDisplayed()
        rule.onNodeWithText("今日西安").assertIsDisplayed()
        rule.onNodeWithText("本地热点").assertIsDisplayed()
        rule.onNodeWithText("「西安」").assertIsDisplayed()

        // 今日气温卡：气温区间 + 日出日落 + 逐小时预报
        rule.onNodeWithTag("discover_weather_card").assertIsDisplayed()
        rule.onNodeWithText("今日气温").assertIsDisplayed()
        rule.onNodeWithText("-1°-9°").assertIsDisplayed()
        rule.onNodeWithText("07:35").assertIsDisplayed()
        rule.onNodeWithText("17:38").assertIsDisplayed()
        rule.onNodeWithContentDescription("日出", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithContentDescription("日落", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("8点").assertIsDisplayed()
        rule.onNodeWithText("3°").assertIsDisplayed()
        rule.onNodeWithText("查看天气详情").assertIsDisplayed()

        // 正在发生（本地热点）：官方纯文本「【标题】 摘要」+ 右上「MM/DD更新」
        scrollTo("正在发生")
        rule.onNodeWithText("正在发生").assertIsDisplayed()
        rule.onNodeWithText("12/19更新").assertIsDisplayed()
        rule.onNodeWithText("【热点一】 热点一摘要").assertExists()
        rule.onNodeWithText("【热点二】 热点二摘要").assertExists()

        // 发现身边好玩（contents）
        scrollTo("发现身边好玩")
        rule.onNodeWithText("发现身边好玩").assertIsDisplayed()
        scrollTo("城市影像展")
        rule.onNodeWithText("城市影像展").assertExists()
        rule.onNodeWithText("展览说明").assertExists()
        rule.onNodeWithText("2026.12.01-2026.12.31").assertExists()
        rule.onNodeWithText("西安美术馆").assertExists()
        rule.onNodeWithText("19-36").assertExists()
        rule.onNodeWithText("乘坐1路到达美术馆下车").assertExists()

        // 本地招聘（recruits）
        scrollTo("本地招聘")
        rule.onNodeWithText("本地招聘").assertIsDisplayed()
        scrollTo("西安公交集团")
        rule.onNodeWithText("西安公交集团").assertExists()
        rule.onNodeWithText("招聘站务员若干人").assertExists()

        // 特价机票（airs）：官方显示 ¥ 价格 + 「MM-DD 周X」
        scrollTo("特价机票")
        rule.onNodeWithText("特价机票").assertIsDisplayed()
        scrollTo("¥ 219")
        rule.onNodeWithText("¥ 219").assertExists()
        rule.onNodeWithText("12-23 周三").assertExists()

        // 微博热搜（保留）
        scrollTo("微博热搜")
        scrollTo("热搜一")
        rule.onNodeWithText("热搜一").assertExists()
        rule.onNodeWithText("热搜二").assertExists()
    }

    @Test
    fun content_clickWeatherCard_opensWeatherForActiveCity() {
        val openedWeather = mutableListOf<WeatherCity>()
        render(contentState(), openedWeather = openedWeather)

        rule.onNodeWithTag("discover_weather_card").performClick()
        assertEquals(listOf(city), openedWeather)
    }

    @Test
    fun content_hotItemAndWeibo_click_onlyReportsSafeHttpLinks() {
        val openedLinks = mutableListOf<String>()
        render(contentState(), openedLinks = openedLinks)

        rule.onNodeWithTag("discover_hot_item_0").performClick()
        assertEquals(listOf("https://example.com/news/1"), openedLinks)

        scrollTo("热搜一")
        rule.onNode(hasText("热搜一") and hasClickAction()).performClick()
        assertEquals(
            listOf("https://example.com/news/1", "https://example.com/weibo/1"),
            openedLinks
        )
    }

    @Test
    fun content_nonHttpLinks_areDisabled_andNeverReported() {
        val openedLinks = mutableListOf<String>()
        render(
            contentState(
                feed().copy(
                    hots = listOf(
                        DiscoverHotItem(title = "危险热点", desc = "自定义协议", link = "trackr://weather?cityId=076"),
                    ),
                    wbs = listOf(
                        DiscoverWeiboItem(title = "危险热搜", link = "javascript:alert(1)", order = 1),
                    ),
                )
            ),
            openedLinks = openedLinks
        )

        rule.onNodeWithTag("discover_hot_item_0").assertIsNotEnabled()
        scrollTo("危险热搜")
        rule.onNode(hasText("危险热搜") and hasClickAction()).assertIsNotEnabled()
        assertTrue(openedLinks.isEmpty())
    }

    @Test
    fun hots_beyondFive_areCollapsedUntilExpanded() {
        val manyHots = (1..7).map { index ->
            DiscoverHotItem(title = "热点$index", desc = "摘要$index", link = "https://example.com/news/$index")
        }
        render(contentState(feed().copy(hots = manyHots)))

        scrollTo("【热点5】 摘要5")
        rule.onNodeWithText("【热点5】 摘要5").assertExists()
        rule.onNodeWithText("【热点6】 摘要6").assertDoesNotExist()
        scrollToTag("discover_hots_expand")
        rule.onNodeWithTag("discover_hots_expand").performClick()
        scrollTo("【热点7】 摘要7")
        rule.onNodeWithText("【热点6】 摘要6").assertExists()
        rule.onNodeWithText("【热点7】 摘要7").assertExists()
    }

    @Test
    fun contents_groupByOfficialCategories_andOtherBucketHoldsUnknownTags() {
        val contents = listOf(
            DiscoverContentItem(title = "展一", tag = "展览", link = "https://example.com/1"),
            DiscoverContentItem(title = "展二", tag = "展览", link = "https://example.com/2"),
            DiscoverContentItem(title = "沉浸剧", tag = "沉浸剧场", link = "https://example.com/3"),
            DiscoverContentItem(title = "相声场", tag = "相声", link = "https://example.com/4"),
            DiscoverContentItem(title = "无标签", tag = "", link = "https://example.com/5"),
            DiscoverContentItem(title = "脱口秀场", tag = "脱口秀", link = "https://example.com/6"),
        )
        render(contentState(feed().copy(contents = contents, hots = emptyList(), recruits = emptyList(), airs = emptyList(), wbs = emptyList())))

        scrollTo("发现身边好玩")
        rule.onNodeWithTag("discover_content_tab_展览").assertIsDisplayed()
        rule.onNodeWithTag("discover_content_tab_脱口秀").assertIsDisplayed()
        rule.onNodeWithTag("discover_content_tab_其他").assertIsDisplayed()
        // 官方只保留四类原名，其它 tag 归入「其他」，不会出现「沉浸剧场」「相声」tab
        rule.onNodeWithTag("discover_content_tab_沉浸剧场").assertDoesNotExist()
        rule.onNodeWithTag("discover_content_tab_相声").assertDoesNotExist()

        rule.onNodeWithTag("discover_content_tab_其他").performClick()
        scrollTo("沉浸剧")
        rule.onNodeWithText("沉浸剧").assertExists()
        rule.onNodeWithText("相声场").assertExists()
        rule.onNodeWithText("无标签").assertExists()
        rule.onNodeWithText("展一").assertDoesNotExist()
    }

    @Test
    fun moduleVisibility_followsAvailableData_perCity() {
        // 只有本地热点 + 天气的城市：不显示招聘/机票/好玩/段子
        render(
            contentState(
                feed().copy(contents = emptyList(), recruits = emptyList(), airs = emptyList(), wbs = emptyList())
            )
        )
        rule.onNodeWithTag("discover_hotspot_card").assertIsDisplayed()
        scrollTo("免责声明")
        rule.onNodeWithText("发现身边好玩").assertDoesNotExist()
        rule.onNodeWithText("本地招聘").assertDoesNotExist()
        rule.onNodeWithText("特价机票").assertDoesNotExist()
        rule.onNodeWithTag("discover_disclaimer").assertExists()
    }

    @Test
    fun memeStyleCity_hidesHotspotCardAndWeather_showsHeadlineAndMemes() {
        val memeFeed = DiscoverFeed(
            title = "「快乐速递：一秒笑喷合集」",
            cityName = "",
            dt = "2025-09-11",
            memes = listOf(
                DiscoverMemeItem(title = "为了防止我下个月又要乱花钱", memeContent = "我提前把钱都花完了"),
                DiscoverMemeItem(title = "第二则", memeContent = "内容二"),
            ),
        )
        render(DiscoverUiState(city = shanghai, feed = DiscoverFeedUiState.Content(memeFeed)))

        rule.onNodeWithTag("discover_hotspot_card").assertDoesNotExist()
        rule.onNodeWithTag("discover_weather_card").assertDoesNotExist()
        rule.onNodeWithTag("discover_filter_bar").assertDoesNotExist()
        rule.onNodeWithTag("discover_headline").assertIsDisplayed()
        rule.onNodeWithText("快乐速递：一秒笑喷合集").assertIsDisplayed()
        scrollTo("快乐速递")
        rule.onNodeWithText("为了防止我下个月又要乱花钱").assertExists()
        rule.onNodeWithText("我提前把钱都花完了").assertExists()
        rule.onNodeWithTag("discover_meme_item_1").assertExists()
    }

    @Test
    fun errorState_showsRetryInsideDiscover_andEmitsRetry() {
        val events = mutableListOf<DiscoverEvent>()
        render(
            DiscoverUiState(city = city, feed = DiscoverFeedUiState.Error("网络异常，请检查网络后重试")),
            events,
        )

        rule.onNodeWithTag("discover_error").assertIsDisplayed()
        rule.onNodeWithText("发现内容加载失败").assertIsDisplayed()
        rule.onNodeWithText("网络异常，请检查网络后重试").assertIsDisplayed()
        rule.onNodeWithTag("discover_retry").performClick()
        assertEquals(listOf<DiscoverEvent>(DiscoverEvent.Retry), events)
    }

    @Test
    fun unsupportedCity_showsGuidance_andPickCityEmitsOpenCityPicker() {
        val events = mutableListOf<DiscoverEvent>()
        render(
            DiscoverUiState(city = null, feed = DiscoverFeedUiState.UnsupportedCity()),
            events,
        )

        rule.onNodeWithTag("discover_unsupported").assertIsDisplayed()
        rule.onNodeWithText(DiscoverViewModel.UNSUPPORTED_CITY_MESSAGE).assertIsDisplayed()
        rule.onNodeWithText("选择具体城市").assertIsDisplayed()
        rule.onNodeWithTag("discover_pick_city").performClick()
        assertEquals(listOf<DiscoverEvent>(DiscoverEvent.OpenCityPicker), events)
    }

    @Test
    fun emptyFeed_showsReloadActionDistinctFromError() {
        val events = mutableListOf<DiscoverEvent>()
        render(DiscoverUiState(city = city, feed = DiscoverFeedUiState.Empty), events)

        rule.onNodeWithTag("discover_empty").assertIsDisplayed()
        rule.onNodeWithTag("discover_error").assertDoesNotExist()
        rule.onNodeWithTag("discover_empty_retry").performClick()
        assertEquals(listOf<DiscoverEvent>(DiscoverEvent.Retry), events)
    }

    @Test
    fun cityPicker_searchInputAndSelection_emitEvents() {
        val events = mutableListOf<DiscoverEvent>()
        render(
            DiscoverUiState(
                city = null,
                feed = DiscoverFeedUiState.UnsupportedCity(),
                isCityPickerOpen = true,
                cityResults = listOf(city, beijing),
            ),
            events,
        )

        rule.onNodeWithTag("discover_city_picker").assertExists()
        rule.onNodeWithTag("discover_city_search").performTextInput("北")
        rule.waitForIdle()
        assertEquals(DiscoverEvent.CityQueryChanged("北"), events.last())

        rule.onNode(hasText("北京") and hasClickAction()).performClick()
        assertEquals(DiscoverEvent.SelectCity("027"), events.last())
    }

    @Test
    fun multiModuleFeed_showsFilterChips_andEmitsSelectFilter() {
        val events = mutableListOf<DiscoverEvent>()
        val full = feed().copy(memes = listOf(DiscoverMemeItem(title = "段子一", memeContent = "内容一")))
        render(contentState(full), events)

        rule.onNodeWithTag("discover_filter_bar").assertIsDisplayed()
        rule.onNodeWithTag("discover_filter_ALL").assertIsDisplayed()
        rule.onNodeWithTag("discover_filter_HOTSPOT").assertExists()
        rule.onNodeWithTag("discover_filter_SHOW").performClick()
        assertEquals(DiscoverEvent.SelectFilter(DiscoverModuleFilter.SHOW), events.last())
    }

    @Test
    fun selectedFilter_showsOnlyChosenModule_butKeepsFilterBar() {
        val full = feed().copy(memes = listOf(DiscoverMemeItem(title = "段子一", memeContent = "内容一")))
        render(contentState(full).copy(selectedFilter = DiscoverModuleFilter.SHOW))

        rule.onNodeWithTag("discover_filter_bar").assertIsDisplayed()
        scrollTo("发现身边好玩")
        rule.onNodeWithText("发现身边好玩").assertIsDisplayed()
        scrollTo("城市影像展")
        rule.onNodeWithText("城市影像展").assertExists()
        rule.onNodeWithTag("discover_hotspot_card").assertDoesNotExist()
        rule.onNodeWithText("西安公交集团").assertDoesNotExist()
        rule.onNodeWithText("¥ 219").assertDoesNotExist()
        rule.onNodeWithText("段子一").assertDoesNotExist()
        rule.onNodeWithText("热搜一").assertDoesNotExist()
    }

    @Test
    fun routeDescCopyChip_emitsCopyText_withoutOpeningLink() {
        val events = mutableListOf<DiscoverEvent>()
        val openedLinks = mutableListOf<String>()
        render(contentState(), events, openedLinks = openedLinks)

        scrollTo("乘坐1路到达美术馆下车")
        rule.onNodeWithTag("discover_copy_route").performClick()
        assertEquals(DiscoverEvent.CopyText("乘坐1路到达美术馆下车", "公交乘车指引"), events.last())
        assertTrue(openedLinks.isEmpty())
    }

    @Test
    fun memeButtons_copyAndLikeEmitEvents_andLikedLabelShows() {
        val events = mutableListOf<DiscoverEvent>()
        val meme = DiscoverMemeItem(title = "为了防止我下个月又要乱花钱", memeContent = "我提前把钱都花完了")
        val memeFeed = DiscoverFeed(
            title = "「快乐速递：一秒笑喷合集」",
            cityName = "",
            dt = "2025-09-11",
            memes = listOf(meme),
        )
        render(
            DiscoverUiState(
                city = shanghai,
                feed = DiscoverFeedUiState.Content(memeFeed),
                likedMemeIds = setOf(memeLikeKey(0, meme)),
            ),
            events,
        )

        scrollTo("我提前把钱都花完了")
        rule.onNodeWithTag("discover_meme_copy").performClick()
        assertEquals(DiscoverEvent.CopyText("我提前把钱都花完了", "段子内容"), events.last())
        rule.onNodeWithTag("discover_meme_like").performClick()
        assertEquals(DiscoverEvent.ToggleMemeLike(memeLikeKey(0, meme)), events.last())
        rule.onNodeWithText("已赞").assertExists()
    }
}
