/*
 * 公告详情「查看原文」状态下的分享入口行为锁。
 *
 * 之前分享面板、二维码海报、大图查看器都挂在 `article != null` 的原生正文分支里；
 * 点「查看原文」切到 WebView 后走的是另一个 when 分支，顶栏分享按钮虽然有点击态，
 * 但分享面板永远不会进入组合。这里用 Robolectric 走一遍真实组合：进入详情 →
 * 点「查看原文」→ 点顶栏分享 → 面板出现。
 */
package com.trackr.feature.bus.notice

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import coil3.ImageLoader
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.model.NoticeArticle
import com.trackr.core.model.NoticeSection
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class NoticeDetailShareInWebViewTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val article = NoticeArticle(
        url = "https://www.chelaile.net.cn/nt4web/202612/666b.html",
        title = "12月05日，惠阳666B路开通试运行",
        author = "车来了",
        publishDate = "2026年12月3日",
        sections = listOf(NoticeSection.Paragraph("12月5日起，666B路公交线路开通试运行。"))
    )

    @Test
    fun `查看原文切到 WebView 后顶栏分享按钮仍能弹出分享面板`() {
        val context: Context = RuntimeEnvironment.getApplication()
        composeTestRule.setContent {
            TrackrTheme {
                NoticeDetailScreen(
                    state = NoticeDetailUiState.Ready(article),
                    fallbackTitle = article.title,
                    fallbackTime = "",
                    imageLoader = ImageLoader.Builder(context).build(),
                    shareHandler = PlatformShareHandler(context),
                    onBack = {},
                    onRetry = {}
                )
            }
        }

        // 原生渲染时「查看原文」按钮存在；点它切到内嵌网页
        composeTestRule.onNodeWithText("查看原文").performClick()
        composeTestRule.waitForIdle()

        // 切到 WebView 后顶栏分享按钮还在，点击必须弹出分享面板（修复前只有触摸反馈）
        composeTestRule.onNodeWithContentDescription("分享公告").performClick()
        composeTestRule.onNodeWithText("分享公交公告").assertIsDisplayed()
    }
}
