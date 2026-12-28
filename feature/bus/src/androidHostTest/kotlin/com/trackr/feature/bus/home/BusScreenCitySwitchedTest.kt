package com.trackr.feature.bus.home

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.model.TransitCity
import com.trackr.ui.bottombar.LocalBottomBarHeight
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import androidx.compose.ui.unit.dp

/** 公交页城市切换一次性副作用的 Snackbar 展示（Robolectric w360dp-h800dp） */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h800dp")
class BusScreenCitySwitchedTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val beijing = TransitCity(cityId = "001", cityName = "北京", pinyin = "beijing", province = "直辖市")

    @Test
    fun citySwitchedSideEffect_showsSnackbarWithCityName() {
        val sideEffects = MutableSharedFlow<BusSideEffect>(extraBufferCapacity = 4)
        val state = BusHomeMapper.derive(
            BusHomeUiState(),
            BusHomeUiState(
                currentCity = TransitCity(cityId = "051", cityName = "深圳", pinyin = "shenzhen", province = "广东"),
                isCityPickerOpen = false
            )
        )
        composeTestRule.setContent {
            CompositionLocalProvider(LocalBottomBarHeight provides 64.dp) {
                TrackrTheme {
                    BusHomeScreen(
                        state = state,
                        onEvent = {},
                        sideEffects = sideEffects
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        sideEffects.tryEmit(BusSideEffect.CitySwitched(beijing.cityName))
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText("城市已切换为北京").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("城市已切换为北京").assertIsDisplayed()
    }

    @Test
    fun consecutiveCitySwitches_replacePreviousSnackbarInsteadOfQueueing() {
        val sideEffects = MutableSharedFlow<BusSideEffect>(extraBufferCapacity = 4)
        val state = BusHomeMapper.derive(
            BusHomeUiState(),
            BusHomeUiState(
                currentCity = TransitCity(cityId = "051", cityName = "深圳", pinyin = "shenzhen", province = "广东")
            )
        )
        composeTestRule.setContent {
            CompositionLocalProvider(LocalBottomBarHeight provides 64.dp) {
                TrackrTheme {
                    BusHomeScreen(state = state, onEvent = {}, sideEffects = sideEffects)
                }
            }
        }
        composeTestRule.waitForIdle()
        sideEffects.tryEmit(BusSideEffect.CitySwitched("北京"))
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText("城市已切换为北京").fetchSemanticsNodes().isNotEmpty()
        }

        // 短时间再切到上海：旧提示被立即顶掉，不排在新提示后面
        sideEffects.tryEmit(BusSideEffect.CitySwitched("上海"))
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText("城市已切换为上海").fetchSemanticsNodes().isNotEmpty() &&
                composeTestRule.onAllNodesWithText("城市已切换为北京").fetchSemanticsNodes().isEmpty()
        }
        composeTestRule.onNodeWithText("城市已切换为上海").assertIsDisplayed()
    }
}
