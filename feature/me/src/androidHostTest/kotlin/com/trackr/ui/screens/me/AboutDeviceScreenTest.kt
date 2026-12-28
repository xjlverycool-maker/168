package com.trackr.ui.screens.me

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.domain.platform.DeviceInfo
import com.trackr.core.domain.platform.DeviceSystemProperty
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 「关于本机」页：分组字段展示、未知兜底、复制信息写入系统剪贴板 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AboutDeviceScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private val info = DeviceInfo(
        marketName = "Xiaomi 15",
        brandName = "Xiaomi",
        model = "24129PN74C",
        osName = "HyperOS",
        osVersionName = "2.0",
        androidRelease = "15",
        sdkInt = 35,
        systemProperties = listOf(DeviceSystemProperty("ro.build.version.incremental", "OS2.0.5.0.VOCCNXM")),
        appVersionName = "1.2.3",
        appVersionCode = 10203L,
        packageName = "com.github.u5151561.trackr.debug",
    )

    private fun render(state: AboutDeviceUiState, onEvent: (AboutDeviceEvent) -> Unit = {}) {
        rule.setContent {
            TrackrTheme {
                AboutDeviceScreen(state = state, onEvent = onEvent)
            }
        }
    }

    @Test
    fun loadedState_showsHeaderBadgeAndAllSectionFields() {
        render(AboutDeviceUiState(supported = true, loaded = true, info = info))

        rule.onNodeWithText("关于本机").assertIsDisplayed()
        // 主卡片标题与「设备信息 - 市场名称」各出现一次
        assertEquals(2, rule.onAllNodesWithText("Xiaomi 15").fetchSemanticsNodes().size)
        rule.onNodeWithText("HyperOS 2.0").assertIsDisplayed()

        listOf("设备信息", "系统", "硬件与存储", "屏幕", "应用").forEach { title ->
            rule.onNode(hasScrollAction()).performScrollToNode(hasText(title))
            rule.onNodeWithText(title).assertIsDisplayed()
        }
        listOf("24129PN74C", "15（API 35）", "OS2.0.5.0.VOCCNXM").forEach { value ->
            rule.onNode(hasScrollAction()).performScrollToNode(hasText(value))
            rule.onNodeWithText(value).assertIsDisplayed()
        }
    }

    @Test
    fun copyAll_writesFormattedTextToClipboard() {
        val state = AboutDeviceUiState(supported = true, loaded = true, info = info)
        render(state)

        rule.onNode(hasScrollAction()).performScrollToNode(hasTestTag("about_device_copy_all"))
        rule.onNodeWithTag("about_device_copy_all").performClick()
        rule.waitForIdle()

        val clipboard = ApplicationProvider.getApplicationContext<Context>()
            .getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val copied = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
        assertEquals(formatDeviceInfoText(info), copied)
    }

    @Test
    fun emptyInfo_rendersUnknownInsteadOfNull() {
        render(AboutDeviceUiState(supported = true, loaded = true, info = DeviceInfo()))

        assertTrue(rule.onAllNodesWithText(DEVICE_INFO_UNKNOWN).fetchSemanticsNodes().isNotEmpty())
        assertTrue(rule.onAllNodesWithText("null").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun unsupportedPlatform_showsExplanation() {
        render(AboutDeviceUiState(supported = false))
        rule.onNodeWithText("当前平台暂不支持查看本机信息").assertIsDisplayed()
    }

    @Test
    fun loadingFirstTime_showsProgressText() {
        render(AboutDeviceUiState(supported = true, loading = true, loaded = false))
        rule.onNodeWithText("正在读取设备信息…").assertIsDisplayed()
    }
}
