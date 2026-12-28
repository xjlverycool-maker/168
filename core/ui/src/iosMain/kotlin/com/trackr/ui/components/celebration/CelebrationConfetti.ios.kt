package com.trackr.ui.components.celebration

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * iOS 兼容实现：`konfetti-compose` 只有 Android 产物，这里不引入任何平台依赖，
 * 保持跨平台调用方零改动与 iOS 编译通过（后续可换成 Compose Canvas 的轻量粒子兜底）。
 */
@Composable
actual fun CelebrationConfettiOverlay(triggerKey: Any?, modifier: Modifier) {
    // 空实现：不渲染粒子，也不消费触发事件
}
