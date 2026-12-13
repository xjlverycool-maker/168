package com.trackr.ui.screens.me

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext

/** 主题文件默认目录（相对公共存储根）：Download/zhuike_theme/aShellYouThemeFile */
internal const val THEME_FOLDER_RELATIVE = "Download/zhuike_theme/aShellYouThemeFile"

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
    return remember(launcher, context) {
        { fileName, content ->
            // Android 10+ 直接写进默认目录（应用自己写入的文件不需要任何权限）；
            // 更老的系统或写入失败再退回到系统保存器。
            val location = saveToThemeFolder(context, fileName, content)
            if (location != null) {
                latestOnResult.value(ThemeExportResult.Saved(location))
            } else {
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
}

/** 成功返回实际保存的路径（重名时系统会加后缀）；不支持或失败返回 null */
private fun saveToThemeFolder(context: Context, fileName: String, content: String): String? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
    return runCatching {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, "application/json")
            put(MediaStore.Downloads.RELATIVE_PATH, "$THEME_FOLDER_RELATIVE/")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@runCatching null
        try {
            val output = resolver.openOutputStream(uri) ?: error("无法写入主题文件")
            output.use { it.write(content.encodeToByteArray()) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        val savedName = resolver
            .query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
            ?: fileName
        "$THEME_FOLDER_RELATIVE/$savedName"
    }.getOrNull()
}

private fun writeText(context: Context, uri: Uri, content: String): ThemeExportResult = try {
    val output = context.contentResolver.openOutputStream(uri)
        ?: return ThemeExportResult.Failed("无法写入所选位置")
    output.use { it.write(content.encodeToByteArray()) }
    ThemeExportResult.Saved()
} catch (e: Exception) {
    ThemeExportResult.Failed("导出失败：${e.message ?: "未知错误"}")
}
