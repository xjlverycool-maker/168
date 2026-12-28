package com.trackr.ui.components.celebration

import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.ui.animation.LocalAnimationEnabled
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * `CelebrationConfettiOverlay`（Android actual）测试：
 * 总开关 / 减弱动画关闭时不挂载画布；开启后手动推帧能启动粒子并完整播完。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CelebrationConfettiOverlayTest {

    @get:Rule
    val rule = createComposeRule()

    private val resolver get() = RuntimeEnvironment.getApplication().contentResolver
    private var previousScale = 1f

    @Before
    fun setUp() {
        previousScale = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    @After
    fun tearDown() {
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, previousScale)
    }

    private fun show(triggerKey: Any?, enabled: Boolean = true, globalEnabled: Boolean = true) {
        rule.setContent {
            TrackrTheme(darkTheme = false) {
                CompositionLocalProvider(
                    LocalCelebrationAnimationEnabled provides enabled,
                    LocalAnimationEnabled provides globalEnabled,
                ) {
                    Box(Modifier.fillMaxSize()) {
                        CelebrationConfettiOverlay(triggerKey = triggerKey)
                    }
                }
            }
        }
    }

    @Test
    fun animationDisabled_doesNotMountCanvas() {
        show(triggerKey = 1L, enabled = false)
        rule.onNodeWithTag(CELEBRATION_CONFETTI_TAG).assertDoesNotExist()
    }

    @Test
    fun nullTrigger_doesNotMountCanvas() {
        show(triggerKey = null)
        rule.onNodeWithTag(CELEBRATION_CONFETTI_TAG).assertDoesNotExist()
    }

    @Test
    fun globalAnimationDisabled_doesNotMountCanvas() {
        show(triggerKey = 1L, globalEnabled = false)
        rule.onNodeWithTag(CELEBRATION_CONFETTI_TAG).assertDoesNotExist()
    }

    @Test
    fun reduceMotion_doesNotMountCanvas() {
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        show(triggerKey = 1L)
        rule.onNodeWithTag(CELEBRATION_CONFETTI_TAG).assertDoesNotExist()
    }

    @Test
    fun enabledTrigger_rendersParticlesAndFinishesWithoutBlockingIdle() {
        rule.mainClock.autoAdvance = false
        show(triggerKey = 1L)

        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline &&
            rule.onAllNodesWithTag(CELEBRATION_CONFETTI_TAG).fetchSemanticsNodes().isEmpty()
        ) {
            rule.mainClock.advanceTimeByFrame()
            Thread.sleep(5)
        }
        check(rule.onAllNodesWithTag(CELEBRATION_CONFETTI_TAG).fetchSemanticsNodes().isNotEmpty()) { "未挂载彩带画布" }

        // 发射 120ms + 存活 2200ms，推进 3 秒让 onPartyEnded 走完并释放状态
        repeat(190) { rule.mainClock.advanceTimeByFrame() }
        check(rule.onAllNodesWithTag(CELEBRATION_CONFETTI_TAG).fetchSemanticsNodes().isNotEmpty())
    }
}
