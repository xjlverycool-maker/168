package com.trackr.ui.navigation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trackr.core.data.repository.AmapKeyDefaults
import com.trackr.core.model.DataSourceType
import com.trackr.core.navigation.NavigationState
import com.trackr.core.navigation.Navigator
import com.trackr.core.navigation.ScreenKey
import com.trackr.core.navigation.TopLevel
import com.trackr.core.testing.FakeAmapKeyRepository
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * 底栏页签：[rememberVisibleTabs] 始终给出全部顶层页签（公交、路线、发现、我的）。
 * 路线规划不再依赖高德 Key：没有 Key 时仍可用站名提示 + 本地直达线路规划，只是不画地图。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class NavigationFlowTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val line = ScreenKey.LineDetail(
        cityId = "021",
        lineId = "line_49",
        targetOrder = 4,
        stopId = "stop_004",
        source = DataSourceType.CUSTOM,
        lineName = "49路",
    )

    private fun newState() = NavigationState(
        start = TopLevel.start,
        current = mutableStateOf(TopLevel.start),
        stacks = TopLevel.tabs.associateWith { NavBackStack<NavKey>(it) },
    )

    /** 最近一次组合时 [rememberVisibleTabs] 返回的页签 */
    private var visibleTabs: List<ScreenKey> = emptyList()

    /** 把底栏渲染成一排带 testTag 的文字，返回导航状态 */
    private fun render(amapKeys: FakeAmapKeyRepository, state: NavigationState = newState()): NavigationState {
        composeTestRule.setContent {
            val navigator = remember { Navigator(state) }
            val tabs = rememberVisibleTabs(amapKeys, navigator)
            visibleTabs = tabs
            Column {
                tabs.forEach { key -> Text(key.toString(), Modifier.testTag("tab_$key")) }
            }
        }
        composeTestRule.waitForIdle()
        return state
    }

    /** 底栏始终是这四个页签：公交、路线、发现、我的；「收藏」不是页签 */
    private fun assertAllTabsShown() {
        listOf(ScreenKey.Home, ScreenKey.RoutePlan, ScreenKey.Discover, ScreenKey.More).forEach { key ->
            composeTestRule.onNodeWithTag("tab_$key").assertExists()
        }
        composeTestRule.onNodeWithTag("tab_${ScreenKey.FavoritesGroup}").assertDoesNotExist()
        composeTestRule.runOnIdle {
            assertEquals(listOf(ScreenKey.Home, ScreenKey.RoutePlan, ScreenKey.Discover, ScreenKey.More), visibleTabs)
        }
    }

    @Test
    fun noKey_stillShowsRoutePlanTab() {
        render(FakeAmapKeyRepository())
        assertAllTabsShown()
    }

    @Test
    fun bothKeys_showAllTabs() {
        render(FakeAmapKeyRepository(androidKey = "and", webKey = "web"))
        assertAllTabsShown()
    }

    @Test
    fun onlyWebKey_showsAllTabs() {
        val keys = FakeAmapKeyRepository(webKey = "web")
        render(keys)
        assertAllTabsShown()
        assertEquals(false, keys.canShowMap.value)
    }

    @Test
    fun onlyAndroidKey_showsAllTabs() {
        val keys = FakeAmapKeyRepository(androidKey = "and")
        render(keys)
        assertAllTabsShown()
        assertEquals(true, keys.canShowMap.value)
    }

    @Test
    fun buildTimeKeyOnly_showsAllTabs() {
        render(FakeAmapKeyRepository(defaults = AmapKeyDefaults(webKey = "build_web")))
        assertAllTabsShown()
    }

    @Test
    fun keyClearedWhileOnRoutePlan_keepsRouteTabAndCurrentPage() {
        val keys = FakeAmapKeyRepository(webKey = "web")
        val state = newState()
        Navigator(state).run {
            open(ScreenKey.Search)
            selectTab(ScreenKey.RoutePlan)
            open(line)
        }
        render(keys, state)
        assertAllTabsShown()
        assertEquals(ScreenKey.RoutePlan, state.topLevel)

        composeTestRule.runOnIdle { keys.setWebKey(null) }
        composeTestRule.waitForIdle()

        assertAllTabsShown()
        // 页签没有消失：当前停在路线页，栈也保留
        assertEquals(ScreenKey.RoutePlan, state.topLevel)
        assertEquals(line, state.currentKey)
        assertEquals(
            listOf<NavKey>(ScreenKey.RoutePlan, line),
            state.stacks.getValue(ScreenKey.RoutePlan).toList()
        )
    }

    @Test
    fun savedOnRoutePlanWithoutKeyAtStart_staysOnRoutePlan() {
        // 进程重建恢复到「路线规划」且没有高德 Key：路线页仍可进入（走本地规划）
        val state = newState()
        Navigator(state).selectTab(ScreenKey.RoutePlan)
        render(FakeAmapKeyRepository(), state)
        assertAllTabsShown()
        assertEquals(ScreenKey.RoutePlan, state.topLevel)
    }

    @Test
    fun discoverTab_keepsOwnBackStackWithWeatherDetail_acrossTabSwitches() {
        val state = newState()
        val navigator = Navigator(state)
        val weather = ScreenKey.Weather(cityId = "076", name = "西安")

        navigator.selectTab(ScreenKey.Discover)
        navigator.open(weather)
        assertEquals(weather, state.currentKey)

        // 切去「我的」再切回「发现」：发现页签的返回栈（含天气详情）完整保留
        navigator.selectTab(ScreenKey.More)
        assertEquals(ScreenKey.More, state.currentKey)
        navigator.selectTab(ScreenKey.Discover)
        assertEquals(weather, state.currentKey)

        // 子页返回回到发现页签根
        navigator.popChildPage()
        assertEquals(ScreenKey.Discover, state.currentKey)
    }

    @Test
    fun keyAddedLater_keepsTabsAndCurrentPage() {
        val keys = FakeAmapKeyRepository()
        val state = render(keys)
        assertAllTabsShown()

        composeTestRule.runOnIdle { keys.setAndroidKey("and") }
        composeTestRule.waitForIdle()

        assertAllTabsShown()
        assertEquals(ScreenKey.Home, state.topLevel)
    }
}
