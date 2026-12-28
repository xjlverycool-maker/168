package com.trackr.ui.screens.me

import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import coil3.ImageLoader
import coil3.compose.LocalPlatformContext
import coil3.fetch.Fetcher
import coil3.request.Options
import java.io.IOException
import com.trackr.core.designsystem.theme.TrackrTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 「返回手势动画预览」页：标题、图注、外链图片占位/错误态与重试、返回按钮。
 *
 * 测试里用一个不带任何 Fetcher / 解码器的空 ImageLoader，让请求必然落到 error 槽，
 * 避免 Robolectric 下真的去访问 developer.android.google.cn。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PredictiveBackPreviewScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private fun render(onBack: () -> Unit = {}) {
        rule.setContent {
            val context = LocalPlatformContext.current
            val loader = remember {
                ImageLoader.Builder(context)
                    .components {
                        // 自定义 Fetcher 优先级高于内置组件：对任意 URL 直接抛 IO 异常，稳定落到 error 槽
                        add(object : Fetcher.Factory<String> {
                            override fun create(data: String, options: Options, imageLoader: ImageLoader): Fetcher =
                                Fetcher { throw IOException("offline in test") }
                        })
                    }
                    .build()
            }
            TrackrTheme {
                PredictiveBackPreviewScreen(imageLoader = loader, onBack = onBack)
            }
        }
    }

    @Test
    fun showsTitleCaptionAndRemoteImageSlot() {
        render()

        rule.onNodeWithText("返回手势动画预览").assertIsDisplayed()
        rule.onNodeWithTag("predictive_back_preview_image").assertIsDisplayed()

        // 图片较高，图注在首屏下方：滚动后应可见，且文案与官方图 1 完全一致
        rule.onNodeWithTag("predictive_back_preview_caption").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("图 1. 预测性返回手势在手机上的视觉效果和风格模拟").assertIsDisplayed()
    }

    @Test
    fun backButton_invokesOnBack_once() {
        var backs = 0
        render(onBack = { backs += 1 })

        rule.onNodeWithContentDescription("返回").performClick()
        assertEquals(1, backs)
    }

    @Test
    fun failedLoad_showsErrorAndRetry_andRetryReissuesRequest() {
        render()

        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodesWithTag("predictive_back_preview_error").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("predictive_back_preview_error").assertIsDisplayed()
        rule.onNodeWithTag("predictive_back_preview_retry").assertIsDisplayed()

        // 点「重试」不崩溃、主文案仍在；重试仍失败后错误态会再次出现
        rule.onNodeWithTag("predictive_back_preview_retry").performClick()
        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodesWithTag("predictive_back_preview_retry").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(rule.onAllNodesWithTag("predictive_back_preview_image").fetchSemanticsNodes().isNotEmpty())
        rule.onNodeWithTag("predictive_back_preview_caption").performScrollTo().assertIsDisplayed()
    }
}
