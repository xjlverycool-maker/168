package com.trackr.ui.screens.me

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.trackr.core.designsystem.theme.TrackrTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 「我的 → 交互体验优化 → 预测性返回手势」：Android 14（API 34）起才显示，
 * 点一次只发一个事件，真正落库由 [MeViewModel] 负责。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PredictiveBackSettingsTest {

    @get:Rule
    val rule = createComposeRule()

    private fun render(checked: Boolean, events: MutableList<MeEvent>) {
        rule.setContent {
            TrackrTheme {
                MeScreen(
                    state = MeUiState(predictiveBackGesture = checked),
                    onEvent = { events += it }
                )
            }
        }
        rule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("row_predictive_back_gesture"))
    }

    @Test
    fun supportedSystem_showsGroupAndRow_withSubtitle() {
        val events = mutableListOf<MeEvent>()
        render(checked = true, events = events)

        rule.onNodeWithText("交互体验优化").assertIsDisplayed()
        rule.onNodeWithText("预测性返回手势").assertIsDisplayed()
        rule.onNodeWithText("侧滑返回时实时预览上一级界面；关掉后返回没有预览动画").assertIsDisplayed()
        assertEquals(emptyList<MeEvent>(), events)
    }

    @Test
    fun tappingRow_sendsToggleEvent_once() {
        val events = mutableListOf<MeEvent>()
        render(checked = true, events = events)

        rule.onNodeWithTag("row_predictive_back_gesture").performClick()
        assertEquals(listOf(MeEvent.SetPredictiveBackGesture(false)), events)
    }

    @Test
    fun previewRow_isShownInInteractionGroup_andOpensPreview_once() {
        val events = mutableListOf<MeEvent>()
        render(checked = true, events = events)

        rule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("row_predictive_back_preview"))
        rule.onNodeWithText("返回手势动画预览").assertIsDisplayed()
        rule.onNodeWithText("查看预测性返回手势在手机上的动画示意（官方文档图 1）").assertIsDisplayed()

        rule.onNodeWithTag("row_predictive_back_preview").performClick()
        assertEquals(listOf(MeEvent.OpenPredictiveBackPreview), events)
    }
}
