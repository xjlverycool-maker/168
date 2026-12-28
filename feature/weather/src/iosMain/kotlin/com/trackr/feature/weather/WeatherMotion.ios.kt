package com.trackr.feature.weather

import androidx.compose.runtime.Composable
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled

/**
 * iOS 侧读取系统无障碍「减弱动态效果」开关（UIAccessibilityIsReduceMotionEnabled）。
 */
@Composable
internal actual fun rememberReducedMotionEnabled(): Boolean =
    UIAccessibilityIsReduceMotionEnabled()
