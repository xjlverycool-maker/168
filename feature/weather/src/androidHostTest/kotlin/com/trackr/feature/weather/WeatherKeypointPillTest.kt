package com.trackr.feature.weather

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.ui.animation.LocalAnimationEnabled
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 顶部 Hero 关键天气提醒胶囊：双模式文案切换与空文案自动折叠。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WeatherKeypointPillTest {

    @get:Rule
    val rule = createComposeRule()

    private val firstKeypoint = "多云，明天上午9点钟后转小雪，其后多云"
    private val nextKeypoint = "未来一小时有阵雨，出门请带伞"

    @Test
    fun keypointPill_switchesTextImmediately_whenAnimationDisabled() {
        val keypoint = mutableStateOf(firstKeypoint)
        rule.setContent {
            TrackrTheme {
                CompositionLocalProvider(LocalAnimationEnabled provides false) {
                    WeatherKeypointPill(keypointText = keypoint.value)
                }
            }
        }

        rule.onNodeWithTag("weather_forecast_keypoint_pill").assertIsDisplayed()
        rule.onNodeWithText(firstKeypoint).assertIsDisplayed()

        rule.runOnIdle { keypoint.value = nextKeypoint }

        // 动画关闭时瞬时替换：新文案立即出现，旧文案不残留
        rule.onNodeWithText(nextKeypoint).assertIsDisplayed()
        rule.onNodeWithText(firstKeypoint).assertDoesNotExist()
    }

    @Test
    fun keypointPill_completesAnimatedTextTransition_whenAnimationEnabled() {
        val keypoint = mutableStateOf(firstKeypoint)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            TrackrTheme {
                CompositionLocalProvider(LocalAnimationEnabled provides true) {
                    WeatherKeypointPill(keypointText = keypoint.value)
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()

        rule.runOnUiThread { keypoint.value = nextKeypoint }
        // 推进超过进入 180ms / 退出 120ms 的完整过渡时长
        rule.mainClock.advanceTimeBy(400L)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        rule.onNodeWithText(nextKeypoint).assertIsDisplayed()
        rule.onNodeWithText(firstKeypoint).assertDoesNotExist()
    }

    @Test
    fun keypointPill_isNotComposed_whenTextIsBlank() {
        rule.setContent {
            TrackrTheme {
                CompositionLocalProvider(LocalAnimationEnabled provides false) {
                    WeatherKeypointPill(keypointText = "   ")
                }
            }
        }

        rule.onNodeWithTag("weather_forecast_keypoint_pill").assertDoesNotExist()
    }
}
