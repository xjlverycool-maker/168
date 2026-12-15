/*
 * 弹窗内保存结果提示条的行为锁：
 * 成功时展示「已保存到系统相册」并可点「去相册查看」回传 MediaStore Uri；
 * 失败时展示具体原因且不出现去相册按钮。
 */
package com.trackr.feature.bus.notice

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.trackr.core.designsystem.theme.TrackrTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DialogSaveFeedbackBannerTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `成功提示带高对比度文案并可回传 mediaUri 去相册查看`() {
        var opened = false
        var openedUri: String? = null
        composeTestRule.setContent {
            TrackrTheme {
                Box {
                    DialogSaveFeedbackBanner(
                        visible = true,
                        result = SaveGalleryResult.Success("content://media/external/images/media/42"),
                        onOpenGallery = {
                            opened = true
                            openedUri = it
                        },
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }
            }
        }

        composeTestRule.onNodeWithText("已保存到系统相册").assertIsDisplayed()
        composeTestRule.onNodeWithText("去相册查看").assertIsDisplayed().performClick()
        assertTrue(opened)
        assertEquals("content://media/external/images/media/42", openedUri)
    }

    @Test
    fun `失败提示展示具体原因且不渲染去相册查看`() {
        composeTestRule.setContent {
            TrackrTheme {
                DialogSaveFeedbackBanner(
                    visible = true,
                    result = SaveGalleryResult.Failure("存储空间不足，请清理后重试"),
                    onOpenGallery = {},
                    modifier = Modifier
                )
            }
        }

        composeTestRule.onNodeWithText("保存失败：存储空间不足，请清理后重试").assertIsDisplayed()
        composeTestRule.onNodeWithText("去相册查看").assertDoesNotExist()
    }

    @Test
    fun `visible 为 false 时不渲染任何提示`() {
        composeTestRule.setContent {
            TrackrTheme {
                DialogSaveFeedbackBanner(
                    visible = false,
                    result = SaveGalleryResult.Success("content://media/external/images/media/42"),
                    onOpenGallery = {},
                    modifier = Modifier
                )
            }
        }

        composeTestRule.onNodeWithText("已保存到系统相册").assertDoesNotExist()
        composeTestRule.onNodeWithText("去相册查看").assertDoesNotExist()
    }
}
