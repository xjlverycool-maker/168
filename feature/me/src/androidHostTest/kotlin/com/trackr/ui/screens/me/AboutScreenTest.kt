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
import com.trackr.core.model.AppUpdateInfo
import com.trackr.ui.animation.LocalAnimationEnabled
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

    private fun aboutState() = AboutUiState(
        versionCode = 25,
        versionName = "0.2.3",
        canCheckUpdates = true,
        showLiveUpdateNote = true
    )

    private fun show(
        state: AboutUiState = aboutState(),
        events: MutableList<AboutEvent> = mutableListOf(),
        animationsEnabled: Boolean = false
    ) {
        rule.setContent {
            TrackrTheme {
                CompositionLocalProvider(
                    LocalUriHandler provides object : UriHandler {
                        override fun openUri(uri: String) {
                            openedUris += uri
                        }
                    },
                    LocalAnimationEnabled provides animationsEnabled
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

    @Test
    fun updateCard_showsCurrentVersionAndAutoCheckToggle() {
        val events = mutableListOf<AboutEvent>()
        show(events = events)

        rule.onNodeWithTag("about_update_card").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("about_manual_check_row").assertIsDisplayed()
        rule.onNodeWithText("当前版本 v0.2.3").assertIsDisplayed()
        rule.onNodeWithText("自动检查更新").assertIsDisplayed()
        rule.onNodeWithTag("switch_auto_check_update").assertIsDisplayed()

        // 默认关闭：首次点击应发出开启事件
        rule.onNodeWithTag("switch_auto_check_update").performClick()
        assertTrue(events.contains(AboutEvent.SetAutoCheckUpdateEnabled(true)))
    }

    @Test
    fun manualCheckRow_isAlwaysAvailableAndAutoBadgeHiddenWhenDisabled() {
        val events = mutableListOf<AboutEvent>()
        val detected = AppUpdateInfo(
            versionCode = 30,
            versionName = "0.3.0",
            changelog = "新版本",
            downloadUrl = "https://github.com/xjlverycool-maker/168/releases/tag/v0.3.0"
        )
        show(
            state = aboutState().copy(autoCheckUpdateEnabled = false, autoDetectedUpdate = detected),
            events = events
        )

        rule.onNodeWithTag("about_manual_check_row").performScrollTo().performClick()
        assertTrue(events.contains(AboutEvent.CheckForUpdates))
        rule.onNodeWithText("发现新版本").assertDoesNotExist()
    }

    @Test
    fun autoBadge_shownWhenAutoCheckEnabledAndUpdateDetected() {
        val detected = AppUpdateInfo(
            versionCode = 30,
            versionName = "0.3.0",
            changelog = "新版本",
            downloadUrl = "https://github.com/xjlverycool-maker/168/releases/tag/v0.3.0"
        )
        show(state = aboutState().copy(autoCheckUpdateEnabled = true, autoDetectedUpdate = detected))

        rule.onNodeWithTag("about_manual_check_row").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("发现新版本").assertIsDisplayed()
    }

    @Test
    fun releaseNotesSheet_showsVersionPublishTimeChangelogAndNonForcedActions() {
        val events = mutableListOf<AboutEvent>()
        val info = AppUpdateInfo(
            versionCode = 102,
            versionName = "1.0.2",
            changelog = "修复位置明示告知死锁，新增自动检查更新偏好",
            downloadUrl = "https://github.com/xjlverycool-maker/168/releases/tag/v1.0.2",
            publishTime = "2026-12-30",
            forceUpdate = true
        )
        show(state = aboutState().copy(update = AboutUpdateUiState.HasUpdate(info, isForce = true)), events = events)

        rule.onNodeWithTag("about_release_notes_sheet").assertIsDisplayed()
        rule.onNodeWithText("发行说明").assertIsDisplayed()
        rule.onNodeWithText("发现新版本 v1.0.2").assertIsDisplayed()
        rule.onNodeWithText("发布时间: 2026-12-30").assertIsDisplayed()
        rule.onNodeWithText("修复位置明示告知死锁，新增自动检查更新偏好").assertIsDisplayed()
        rule.onNodeWithTag("btn_go_download").assertIsDisplayed()
        rule.onNodeWithTag("btn_ignore_version").assertIsDisplayed()

        rule.onNodeWithTag("btn_ignore_version").performClick()
        assertTrue("绝不强制升级：忽略此版本必须可用", events.contains(AboutEvent.DismissUpdateDialog))

        rule.onNodeWithTag("btn_go_download").performClick()
        assertEquals(listOf(info.downloadUrl), openedUris)
    }

    @Test
    fun checkingState_respectsLocalAnimationEnabled() {
        show(
            state = aboutState().copy(update = AboutUpdateUiState.Checking),
            animationsEnabled = false
        )
        rule.onNodeWithText("正在检查...").assertIsDisplayed()
    }
}
