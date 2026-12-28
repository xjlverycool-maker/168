package com.trackr.ui.components.celebration

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/**
 * 庆祝动画总开关。默认开启；UI 测试里注入 `false`，避免彩带粒子持续请求动画帧把
 * `waitForIdle()` 拖到超时（和天气头图 `LocalWeatherHeroAnimationEnabled` 同一套做法）。
 */
val LocalCelebrationAnimationEnabled = staticCompositionLocalOf { true }

/**
 * 跨平台庆祝彩带覆盖层：放在页面最外层 `Box` 的最后（Z 轴最上层），不拦截任何点击与滑动。
 *
 * - **触发方式**：一次性事件 ID（如导入成功时递增的 `Long`）。同一个 [triggerKey] 只喷一次
 *   （旋转屏幕后也不会重播）；`null` 或 `0` 之类的初始值不触发。
 * - **配色**：从当前 `MaterialTheme.colorScheme` 的 `primary` / `tertiary` / `secondary` /
 *   `primaryContainer` 实时取色，主题刚切换时也取重组后的新配色。
 * - **无障碍**：尊重 [LocalCelebrationAnimationEnabled]、全局 `LocalAnimationEnabled` 与系统「减弱动画」
 *   设置，任一关闭时什么都不画，页面原有的成功提示照旧显示。
 * - **回收**：粒子播完由 `onPartyEnded` 主动重置，不在后台空转。
 *
 * Android 用 `konfetti-compose` 实现，iOS 为兼容的空实现（零编译依赖）。
 */
@Composable
expect fun CelebrationConfettiOverlay(
    triggerKey: Any?,
    modifier: Modifier = Modifier,
)
