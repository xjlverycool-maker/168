package com.trackr.ui.screens.me

import androidx.compose.runtime.Composable

internal sealed interface ThemeExportResult {
    /** [location] 是直接落盘时的完整路径；走系统保存器时为 null */
    data class Saved(val location: String? = null) : ThemeExportResult
    data class Failed(val message: String) : ThemeExportResult
}

/** 主题文件默认目录（相对公共存储根）：Download/zhuike_theme/aShellYouThemeFile */
internal const val THEME_FOLDER_RELATIVE = "Download/zhuike_theme/aShellYouThemeFile"

/**
 * 把一份 JSON 存成文件交给用户（Android 系统保存器 / iOS 分享面板）。
 * [folderRelative] 是 Android 直接落盘时使用的公共下载子目录。
 * 返回 null 表示当前环境不支持导出。
 */
@Composable
internal expect fun rememberJsonFileExporter(
    folderRelative: String,
    onResult: (ThemeExportResult) -> Unit,
): ((fileName: String, content: String) -> Unit)?

/** 主题导出：落到主题默认目录 */
@Composable
internal fun rememberThemeExporter(
    onResult: (ThemeExportResult) -> Unit,
): ((fileName: String, content: String) -> Unit)? =
    rememberJsonFileExporter(folderRelative = THEME_FOLDER_RELATIVE, onResult = onResult)
