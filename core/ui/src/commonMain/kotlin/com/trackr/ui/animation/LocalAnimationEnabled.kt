package com.trackr.ui.animation

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 全局动效开关（compose-m3-ui-guard 红线 7 / 9）：
 * - 默认 `true`：数字切换、展开收起、颜色过渡等有限动效正常播放；
 * - 测试 / 截图 / 无障碍场景可通过 `CompositionLocalProvider(LocalAnimationEnabled provides false)`
 *   关掉过渡，让 Compose 测试 `waitForIdle()` 不被动画帧拖住，也方便断言最终态；
 * - 关闭时各页面以「瞬时切换」呈现同一份最终内容，不改变布局与语义。
 */
val LocalAnimationEnabled = staticCompositionLocalOf { true }
