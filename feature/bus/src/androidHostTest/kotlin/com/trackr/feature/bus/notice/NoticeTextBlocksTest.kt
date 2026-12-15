package com.trackr.feature.bus.notice

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.trackr.core.designsystem.theme.TrackrTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NoticeTextBlocksTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `正文段落剥掉前导全角空格后仍完整渲染`() {
        composeTestRule.setContent {
            TrackrTheme {
                HighlightedNoticeText(text = "\u3000\u3000今年冬至是12月22日（星期二），12月12日为祭扫高峰日。")
            }
        }
        composeTestRule
            .onNodeWithText("今年冬至是12月22日（星期二），12月12日为祭扫高峰日。")
            .assertIsDisplayed()
    }

    @Test
    fun `公文落款单独成块正常渲染`() {
        composeTestRule.setContent {
            TrackrTheme { SourceSignOffBlock(text = "来源：上海交通") }
        }
        composeTestRule.onNodeWithText("来源：上海交通").assertIsDisplayed()
    }
}
