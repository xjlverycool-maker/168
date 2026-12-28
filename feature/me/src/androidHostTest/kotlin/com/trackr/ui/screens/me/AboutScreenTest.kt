package com.trackr.ui.screens.me

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.core.app.ApplicationProvider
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
 * 关于页：品牌头（标题 + 版本胶囊）、工作副本特性、上游溯源与 MIT 许可证弹窗、免责声明，
 * 以及保留的返回 / 检查更新 / 测试版开关交互。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1600dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AboutScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private val openedUris = mutableListOf<String>()

    private fun show(
        state: AboutUiState = AboutUiState(
            versionCode = 25,
            versionName = "0.2.3",
            canCheckUpdates = true,
            showLiveUpdateNote = true
        ),
        events: MutableList<AboutEvent> = mutableListOf()
    ) {
        rule.setContent {
            TrackrTheme {
                CompositionLocalProvider(
                    LocalUriHandler provides object : UriHandler {
                        override fun openUri(uri: String) {
                            openedUris += uri
                        }
                    }
                ) {
                    AboutScreen(state = state, onEvent = { events += it })
                }
            }
        }
    }

    @Test
    fun brandHeader_showsTitleVersionPillAndTagline() {
        show()

        rule.onNodeWithTag("about_app_icon").assertIsDisplayed()
        rule.onNodeWithText("追客 · Trackr").assertIsDisplayed()
        rule.onNodeWithTag("about_version_pill").assertIsDisplayed()
        rule.onNodeWithText("v0.2.3 (25)").assertIsDisplayed()
        rule.onNodeWithText("本地优先的公交到站、地铁线网与天气出行助手").assertIsDisplayed()
    }

    @Test
    fun brandHeader_versionWithoutCode_omitsParentheses() {
        show(state = AboutUiState(versionName = "0.2.3", versionCode = 0))

        rule.onNodeWithTag("about_version_pill").assertIsDisplayed()
        rule.onNodeWithText("v0.2.3").assertIsDisplayed()
    }

    @Test
    fun featuresCard_listsAllForkCapabilities() {
        show()

        rule.onNodeWithTag("about_features_card").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("本地 JSON 规则引擎与自建服务双模式").assertIsDisplayed()
        rule.onNodeWithText("高德静态地铁线网与离线换乘").assertIsDisplayed()
        rule.onNodeWithText("彩云天气与分钟级降水").assertIsDisplayed()
        rule.onNodeWithText("位置隐私与出网治理").assertIsDisplayed()
        rule.onNodeWithText("主题方案导入导出").assertIsDisplayed()
    }

    @Test
    fun licenseRow_opensMitDialogWithFullText_andCloses() {
        show()

        rule.onNodeWithTag("about_upstream_card").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("本项目采用 MIT License").assertIsDisplayed()
        rule.onNodeWithText("本工作副本基于上游 MIT 协议独立维护与扩展，引擎本身不内置、不提供任何实时公交数据。")
            .assertIsDisplayed()

        rule.onNodeWithTag("about_license_row").performScrollTo().performClick()
        rule.onNodeWithTag("about_license_dialog").assertIsDisplayed()
        rule.onNodeWithText("MIT License").assertIsDisplayed()
        rule.onNodeWithText("Permission is hereby granted", substring = true).assertIsDisplayed()

        rule.onNodeWithText("关闭").performClick()
        rule.onNodeWithTag("about_license_dialog").assertDoesNotExist()
    }

    @Test
    fun repoRow_opensUpstreamUrl_andCopyLinkWritesClipboard() {
        show()

        rule.onNodeWithTag("about_repo_row").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("5151561/Trackr").assertIsDisplayed()
        rule.onNodeWithText(PROJECT_URL).assertIsDisplayed()

        rule.onNodeWithTag("about_repo_row").performClick()
        assertEquals(listOf(PROJECT_URL), openedUris)

        rule.onNodeWithTag("about_copy_link").performClick()
        rule.waitForIdle()
        val clipboard = ApplicationProvider.getApplicationContext<Context>()
            .getSystemService(ClipboardManager::class.java)
        assertEquals(PROJECT_URL, clipboard.primaryClip?.getItemAt(0)?.text?.toString())
    }

    @Test
    fun disclaimerCard_showsComplianceAndDataStatement() {
        show()

        rule.onNodeWithTag("about_disclaimer_card").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("免责与合规说明").assertIsDisplayed()
        rule.onNodeWithText("个人数据源规则由使用者自行配置", substring = true).assertIsDisplayed()
        rule.onNodeWithText("公交实时数据来源于公开网络接口，仅供出行参考。").assertIsDisplayed()
    }

    @Test
    fun backButton_emitsBackEvent() {
        val events = mutableListOf<AboutEvent>()
        show(events = events)

        rule.onNodeWithContentDescription("返回").performClick()
        assertEquals(listOf(AboutEvent.Back), events)
    }

    @Test
    fun updateCard_preservesCheckUpdateAndBetaToggle() {
        val events = mutableListOf<AboutEvent>()
        show(events = events)

        rule.onNodeWithText("检查新版本").performScrollTo().performClick()
        assertTrue(events.contains(AboutEvent.CheckForUpdates))

        rule.onNodeWithText("接收测试版").performScrollTo().performClick()
        assertTrue(events.contains(AboutEvent.SetBetaUpdates(true)))
    }
}
