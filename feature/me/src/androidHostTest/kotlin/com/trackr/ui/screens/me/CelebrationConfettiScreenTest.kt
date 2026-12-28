package com.trackr.ui.screens.me

import android.provider.Settings
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.model.ThemeRole
import com.trackr.core.model.ThemeScheme
import com.trackr.ui.animation.LocalAnimationEnabled
import com.trackr.ui.components.celebration.LocalCelebrationAnimationEnabled
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 两个庆祝场景的页面级 UI 测试：
 * - `LocalCelebrationAnimationEnabled = false` 时不挂载粒子画布；
 * - 开启并手动推进帧时，规则导入页与主题方案页都能渲染彩带，播完不异常；
 * - 没有触发事件（ID = 0）时两个页面都不出现彩带。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CelebrationConfettiScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private val confettiTag = "celebration_confetti"

    private val currentTheme = ThemeScheme(
        id = "current",
        name = "当前",
        isDark = false,
        colors = mapOf(
            ThemeRole.Primary.key to 0xFF7952B8.toInt(),
            ThemeRole.Background.key to 0xFFF8F5FC.toInt(),
        ),
    )

    private fun showRuleImport(celebrationId: Long, animationEnabled: Boolean, globalEnabled: Boolean = true) {
        val state = RuleImportUiState(ruleImportCelebrationId = celebrationId)
        rule.setContent {
            TrackrTheme(darkTheme = false) {
                CompositionLocalProvider(
                    LocalCelebrationAnimationEnabled provides animationEnabled,
                    LocalAnimationEnabled provides globalEnabled,
                ) {
                    RuleImportScreen(state = state, onEvent = {}, canPickFile = false)
                }
            }
        }
    }

    private fun showThemeSchemes(celebrationId: Long, animationEnabled: Boolean) {
        val state = ThemeSchemesUiState(themeImportCelebrationId = celebrationId)
        rule.setContent {
            TrackrTheme(darkTheme = false) {
                CompositionLocalProvider(LocalCelebrationAnimationEnabled provides animationEnabled) {
                    ThemeSchemesScreen(
                        state = state,
                        current = currentTheme,
                        builtIns = emptyList(),
                        canPickFile = false,
                        canExport = false,
                        onEvent = {},
                    )
                }
            }
        }
    }

    /** 手动推帧直到彩带节点出现（不调用会等待空闲的 onNode 断言） */
    private fun advanceUntilConfettiMounted() {
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline &&
            rule.onAllNodesWithTag(confettiTag).fetchSemanticsNodes().isEmpty()
        ) {
            rule.mainClock.advanceTimeByFrame()
            Thread.sleep(5)
        }
        check(rule.onAllNodesWithTag(confettiTag).fetchSemanticsNodes().isNotEmpty()) {
            "彩带节点没有挂载"
        }
    }

    /** 推帧到整场粒子播完（≥ 2.5 秒），再确认没有异常且页面内容仍在 */
    private fun advanceThroughPartyAndAssertPageAlive(contentTag: String) {
        // 120ms 发射窗口 + 2200ms 粒子存活，留出余量播完整场
        repeat(180) { rule.mainClock.advanceTimeByFrame() }
        check(rule.onAllNodesWithTag(confettiTag).fetchSemanticsNodes().isNotEmpty()) { "彩带画布应在播完后保留" }
        check(rule.onAllNodesWithTag(contentTag).fetchSemanticsNodes().isNotEmpty()) { "页面内容应仍然存在" }
    }

    private fun enableAnimations() {
        Settings.Global.putFloat(
            RuntimeEnvironment.getApplication().contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        )
    }

    @Test
    fun ruleImport_withAnimationDisabled_doesNotMountConfetti() {
        showRuleImport(celebrationId = 1L, animationEnabled = false)
        rule.onNodeWithTag(confettiTag).assertDoesNotExist()
        rule.onNodeWithTag("input_rule_json").assertExists()
    }

    @Test
    fun ruleImport_withGlobalAnimationDisabled_doesNotMountConfetti() {
        showRuleImport(celebrationId = 1L, animationEnabled = true, globalEnabled = false)
        rule.onNodeWithTag(confettiTag).assertDoesNotExist()
        rule.onNodeWithTag("input_rule_json").assertExists()
    }

    @Test
    fun themeSchemes_withAnimationDisabled_doesNotMountConfetti() {
        showThemeSchemes(celebrationId = 1L, animationEnabled = false)
        rule.onNodeWithTag(confettiTag).assertDoesNotExist()
        rule.onNodeWithTag("theme_schemes").assertExists()
    }

    @Test
    fun ruleImport_withoutTrigger_doesNotMountConfetti() {
        showRuleImport(celebrationId = 0L, animationEnabled = true)
        rule.onNodeWithTag(confettiTag).assertDoesNotExist()
    }

    @Test
    fun ruleImport_withAnimationEnabled_rendersConfettiAndFinishesParty() {
        enableAnimations()
        rule.mainClock.autoAdvance = false
        showRuleImport(celebrationId = 1L, animationEnabled = true)

        advanceUntilConfettiMounted()
        rule.onNodeWithTag(confettiTag).assertExists()
        advanceThroughPartyAndAssertPageAlive("input_rule_json")
    }

    @Test
    fun themeSchemes_withAnimationEnabled_rendersConfettiAndFinishesParty() {
        enableAnimations()
        rule.mainClock.autoAdvance = false
        showThemeSchemes(celebrationId = 1L, animationEnabled = true)

        advanceUntilConfettiMounted()
        rule.onNodeWithTag(confettiTag).assertExists()
        advanceThroughPartyAndAssertPageAlive("theme_schemes")
    }
}
