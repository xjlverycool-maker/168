package com.trackr.feature.metro

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.model.MetroCity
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
class MetroCityListScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val cities = listOf(
        MetroCity("029", "西安市", "6101", "xian", ""),
        MetroCity("010", "北京市", "1100", "beijing", ""),
        MetroCity("021", "上海市", "3100", "shanghai", ""),
        MetroCity("0571", "杭州市", "3301", "hangzhou", ""),
        MetroCity("00852", "香港特别行政区", "8100", "xianggang", ""),
        MetroCity("0743", "湘西土家族苗族自治州", "4331", "", ""),
    )

    private fun render(
        state: MetroCityListUiState,
        onBack: () -> Unit = {},
        onRetry: () -> Unit = {},
        onOpenCity: (MetroCity) -> Unit = {}
    ) {
        rule.setContent {
            TrackrTheme {
                MetroCityListScreen(
                    state = state,
                    onBack = onBack,
                    onRetry = onRetry,
                    onOpenCity = onOpenCity,
                    iconContent = { _, modifier -> Box(modifier) }
                )
            }
        }
    }

    @Test
    fun grid_showsAtLeastThreePerRow_andAllDataFields() {
        val opened = mutableListOf<MetroCity>()
        var backs = 0
        render(MetroCityListUiState(cities = cities, isLoading = false), onBack = { backs++ }, onOpenCity = { opened += it })

        rule.onNodeWithTag("metro_city_grid").assertIsDisplayed()
        rule.onNodeWithText("共 6 个城市 · 点击卡片进入地铁线网").assertIsDisplayed()
        val first = rule.onNodeWithTag("metro_city_card_029").getUnclippedBoundsInRoot()
        val second = rule.onNodeWithTag("metro_city_card_010").getUnclippedBoundsInRoot()
        val third = rule.onNodeWithTag("metro_city_card_021").getUnclippedBoundsInRoot()
        val fourth = rule.onNodeWithTag("metro_city_card_0571").getUnclippedBoundsInRoot()
        assertEquals("前三个城市应同一行", first.top.value, second.top.value, 0.5f)
        assertEquals("前三个城市应同一行", first.top.value, third.top.value, 0.5f)
        assertTrue("第四个城市应在下一行", fourth.top > first.top)
        assertTrue("每行至少三个（360dp 宽）", first.left < second.left && second.left < third.left)

        rule.onNodeWithText("行政码 6101").assertIsDisplayed()
        rule.onNodeWithTag("metro_city_icon_029", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("metro_city_icon_0743", useUnmergedTree = true).assertExists()

        rule.onNodeWithTag("metro_city_card_029").performClick()
        assertEquals("029", opened.single().cityCode)
        rule.onNodeWithTag("metro_cities_back").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun loadingAndError_states_offerRetry() {
        var state by mutableStateOf(MetroCityListUiState(isLoading = true))
        var retries = 0
        rule.setContent {
            TrackrTheme {
                MetroCityListScreen(
                    state = state,
                    onBack = {},
                    onRetry = { retries++ },
                    onOpenCity = {},
                    iconContent = { _, modifier -> Box(modifier) }
                )
            }
        }
        rule.onNodeWithText("正在加载地铁城市…").assertIsDisplayed()

        state = MetroCityListUiState(isLoading = false, error = "加载地铁城市失败")
        rule.waitForIdle()
        rule.onNodeWithText("加载地铁城市失败").assertIsDisplayed()
        rule.onNodeWithTag("metro_cities_retry").performClick()
        assertEquals(1, retries)
    }
}
