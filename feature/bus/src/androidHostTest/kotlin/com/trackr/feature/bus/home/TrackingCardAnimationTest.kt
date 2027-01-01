package com.trackr.feature.bus.home

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.domain.arrival.ArrivalTone
import com.trackr.core.model.DataSourceType
import com.trackr.ui.animation.LocalAnimationEnabled
import com.trackr.ui.components.arrival.ArrivalUi
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 追踪卡到站大字切换：默认带动画，测试可通过 LocalAnimationEnabled 关闭过渡直接落终态 */
@RunWith(RobolectricTestRunner::class)
class TrackingCardAnimationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private fun card(big: String) = TrackingCardUi(
        key = "k1",
        sessionId = "s1",
        title = "325 · 科技园",
        arrival = ArrivalUi(big = big, small = "2 站", tone = ArrivalTone.Normal),
        detail = "",
        open = LineTarget(
            cityId = "051",
            lineId = "l325",
            targetOrder = 5,
            stopId = "s1",
            source = DataSourceType.CUSTOM,
            lineName = "325"
        )
    )

    @Test
    fun arrivalText_withAnimationDisabled_swapsWithoutTransition() {
        val arrival = mutableStateOf(card("3 分钟"))
        composeTestRule.setContent {
            TrackrTheme {
                CompositionLocalProvider(LocalAnimationEnabled provides false) {
                    TrackingCard(card = arrival.value, onOpen = {}, onStop = {})
                }
            }
        }

        composeTestRule.onNodeWithText("3 分钟").assertExists()

        composeTestRule.runOnIdle { arrival.value = card("2 分钟") }

        composeTestRule.onNodeWithText("2 分钟").assertExists()
        // 动画关闭时是瞬时替换：不会同时保留旧文案
        composeTestRule.onNodeWithText("3 分钟").assertDoesNotExist()
    }

    @Test
    fun arrivalText_carryOver_withAnimationDisabled_landsOnTenMinutes() {
        val arrival = mutableStateOf(card("9 分钟"))
        composeTestRule.setContent {
            TrackrTheme {
                CompositionLocalProvider(LocalAnimationEnabled provides false) {
                    TrackingCard(card = arrival.value, onOpen = {}, onStop = {})
                }
            }
        }

        composeTestRule.runOnIdle { arrival.value = card("10 分钟") }

        composeTestRule.onNodeWithText("10 分钟").assertExists()
        composeTestRule.onNodeWithText("9 分钟").assertDoesNotExist()
    }

    @Test
    fun arrivalText_borrow_withAnimationDisabled_landsOnNineMinutes() {
        val arrival = mutableStateOf(card("10 分钟"))
        composeTestRule.setContent {
            TrackrTheme {
                CompositionLocalProvider(LocalAnimationEnabled provides false) {
                    TrackingCard(card = arrival.value, onOpen = {}, onStop = {})
                }
            }
        }

        composeTestRule.runOnIdle { arrival.value = card("9 分钟") }

        composeTestRule.onNodeWithText("9 分钟").assertExists()
        composeTestRule.onNodeWithText("10 分钟").assertDoesNotExist()
    }

    @Test
    fun arrivalText_withAnimationEnabled_landsOnNewText() {
        val arrival = mutableStateOf(card("3 分钟"))
        composeTestRule.setContent {
            TrackrTheme {
                TrackingCard(card = arrival.value, onOpen = {}, onStop = {})
            }
        }

        composeTestRule.runOnIdle { arrival.value = card("2 分钟") }
        composeTestRule.waitForIdle()

        // 语义树合并为完整大字（读屏不读碎数字位）；逐位静止由 RollingDigitsDiffTest 覆盖
        composeTestRule.onNodeWithText("2 分钟").assertExists()
        composeTestRule.onNodeWithText("3 分钟").assertDoesNotExist()
    }
}
