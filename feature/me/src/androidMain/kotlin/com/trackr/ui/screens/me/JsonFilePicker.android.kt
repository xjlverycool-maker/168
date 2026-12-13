package com.trackr.ui.screens.me

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.trackr.core.network.provider.rule.RuleValidator
import java.io.ByteArrayOutputStream

/** 主题导入时让系统文件选择器先打开默认主题目录；目录不存在或解析失败就退回系统默认位置 */
private class OpenDocumentAtThemeFolder(private val initialUri: Uri?) : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).apply {
            if (initialUri != null) putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri)
        }
}

private fun themeFolderDocumentUri(): Uri? = runCatching {
    // Downloads 文档提供器用 "raw:" + 绝对路径 标识真实目录
    DocumentsContract.buildDocumentUri(
        "com.android.providers.downloads.documents",
        "raw:/storage/emulated/0/$THEME_FOLDER_RELATIVE",
    )
}.getOrNull()

@Composable
internal actual fun rememberJsonFilePicker(
    onResult: (JsonFilePickResult) -> Unit,
    anyFileType: Boolean,
): (() -> Unit)? {
    val context = LocalContext.current
    val latestOnResult = rememberUpdatedState(onResult)
    val contract = remember(anyFileType) {
        OpenDocumentAtThemeFolder(if (anyFileType) themeFolderDocumentUri() else null)
    }
    val launcher = rememberLauncherForActivityResult(contract) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        latestOnResult.value(readTextFromUri(context, uri, anyFileType))
    }
    return remember(launcher, anyFileType) {
        {
            try {
                launcher.launch(if (anyFileType) arrayOf("*/*") else arrayOf("application/json", "text/plain", "*/*"))
            } catch (_: ActivityNotFoundException) {
                latestOnResult.value(JsonFilePickResult.Error(pickerUnavailableMessage(anyFileType)))
            }
        }
    }
}

private fun readTextFromUri(context: Context, uri: Uri, anyFileType: Boolean): JsonFilePickResult {
    return try {
        val displayName = queryDisplayName(context, uri)
        val input = context.contentResolver.openInputStream(uri)
            ?: return JsonFilePickResult.Error("无法读取所选文件")
        val maxBytes = RuleValidator.MAX_RULE_BYTES
        val bytes = input.use { stream ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val n = stream.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) {
                    return JsonFilePickResult.Error(tooLargeMessage(maxBytes, anyFileType))
                }
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
        val text = bytes.decodeToString()
        if (text.isBlank()) {
            JsonFilePickResult.Error("所选文件为空")
        } else {
            JsonFilePickResult.Content(text = text, displayName = displayName)
        }
    } catch (e: Exception) {
        JsonFilePickResult.Error("读取文件失败：${e.message ?: "未知错误"}")
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
}.getOrNull()
