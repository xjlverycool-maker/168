package com.trackr.feature.weather

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * Android 侧读取 `Settings.Global.ANIMATOR_DURATION_SCALE`：
 * 为 `0f` 表示系统动画被关闭（无障碍「移除动画」/ 开发者选项动画时长 0x），此时降级为静态图标。
 */
@Composable
internal actual fun rememberReducedMotionEnabled(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) <= 0f
        }.getOrDefault(false)
    }
}
