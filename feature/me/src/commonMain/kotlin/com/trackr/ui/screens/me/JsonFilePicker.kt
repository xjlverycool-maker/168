package com.trackr.ui.screens.me

import androidx.compose.runtime.Composable

/**
 * 平台文件选择结果。
 */
internal sealed interface JsonFilePickResult {
    data class Content(val text: String, val displayName: String? = null) : JsonFilePickResult
    data class Error(val message: String) : JsonFilePickResult
}

/**
 * 调起系统文件选择器导入本地文本文件（Android SAF / iOS `UIDocumentPickerViewController`）。
 * 返回 null 表示当前环境不支持文件选择（此时页面仍可通过粘贴导入）。
 *
 * @param anyFileType 不限文件类型（主题方案还可能是 aShellYou 的 `.ashellyoucolorscheme`），提示文案也不再说「规则」
 */
@Composable
internal expect fun rememberJsonFilePicker(
    onResult: (JsonFilePickResult) -> Unit,
    anyFileType: Boolean = false,
): (() -> Unit)?

internal fun pickerUnavailableMessage(anyFileType: Boolean): String =
    if (anyFileType) "无法打开系统文件选择器，请直接粘贴主题内容" else "无法打开系统文件选择器，请直接粘贴 JSON 规则"

internal fun tooLargeMessage(maxBytes: Int, anyFileType: Boolean): String =
    if (anyFileType) "文件超过 ${maxBytes / 1024} KB 上限" else "规则文件超过 ${maxBytes / 1024} KB 上限"
