package com.trackr.feature.weather

import androidx.compose.runtime.Composable

/**
 * 系统无障碍「减弱动画」是否开启。
 *
 * - Android：`Settings.Global.ANIMATOR_DURATION_SCALE == 0f`（开发者选项 / 无障碍里关闭动画时长）；
 * - iOS：`UIAccessibilityIsReduceMotionEnabled()`。
 *
 * 开启时 [AnimatedWeatherHeroIcon] 不加载、不播放 Lottie，直接渲染 `TrackrIcons` 静态矢量图标。
 */
@Composable
internal expect fun rememberReducedMotionEnabled(): Boolean
