package com.trackr.ui.screens.me

import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext

@Composable
internal actual fun rememberThemeExporter(
    onResult: (ThemeExportResult) -> Unit,
): ((fileName: String, content: String) -> Unit)? {
    val context = LocalContext.current
    val latestOnResult = rememberUpdatedState(onResult)
    val pending = remember { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val content = pending.value
        pending.value = null
        if (uri == null) return@rememberLauncherForActivityResult
        latestOnResult.value(
            when {
                content == null -> ThemeExportResult.Failed("导出内容已失效，请重试")
                else -> writeText(context, uri, content)
            }
        )
    }
    return remember(launcher) {
        { fileName, content ->
            pending.value = content
            try {
                launcher.launch(fileName)
            } catch (_: ActivityNotFoundException) {
                pending.value = null
                latestOnResult.value(ThemeExportResult.Failed("无法打开系统文件保存器"))
            }
        }
    }
}

private fun writeText(context: Context, uri: Uri, content: String): ThemeExportResult = try {
    val output = context.contentResolver.openOutputStream(uri)
        ?: return ThemeExportResult.Failed("无法写入所选位置")
    output.use { it.write(content.encodeToByteArray()) }
    ThemeExportResult.Saved
} catch (e: Exception) {
    ThemeExportResult.Failed("导出失败：${e.message ?: "未知错误"}")
}
