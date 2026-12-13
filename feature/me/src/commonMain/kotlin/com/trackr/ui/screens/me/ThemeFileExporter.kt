package com.trackr.ui.screens.me

import androidx.compose.runtime.Composable

internal sealed interface ThemeExportResult {
    /** [location] 是直接落盘时的完整路径；走系统保存器时为 null */
    data class Saved(val location: String? = null) : ThemeExportResult
    data class Failed(val message: String) : ThemeExportResult
}

/**
 * 把主题 JSON 存成文件交给用户（Android 系统保存器 / iOS 分享面板）。
 * 返回 null 表示当前环境不支持导出。
 */
@Composable
internal expect fun rememberThemeExporter(
    onResult: (ThemeExportResult) -> Unit,
): ((fileName: String, content: String) -> Unit)?
