@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.trackr.ui.screens.me

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.Foundation.writeToURL
import platform.UIKit.UIActivityViewController

@Composable
internal actual fun rememberJsonFileExporter(
    folderRelative: String,
    onResult: (ThemeExportResult) -> Unit,
): ((fileName: String, content: String) -> Unit)? {
    val latestOnResult = rememberUpdatedState(onResult)
    return remember {
        { fileName, content ->
            val presenter = findTopViewController()
            val url = writeTempFile(fileName, content)
            if (presenter == null || url == null) {
                latestOnResult.value(ThemeExportResult.Failed("无法打开系统分享面板"))
            } else {
                presenter.presentViewController(
                    UIActivityViewController(activityItems = listOf(url), applicationActivities = null),
                    animated = true,
                    completion = null,
                )
                latestOnResult.value(ThemeExportResult.Saved())
            }
        }
    }
}

private fun writeTempFile(fileName: String, content: String): NSURL? {
    val url = NSURL.fileURLWithPath(NSTemporaryDirectory()).URLByAppendingPathComponent(fileName) ?: return null
    val bytes = content.encodeToByteArray()
    val data = bytes.usePinned { pinned ->
        NSData.create(bytes = pinned.addressOf(0), length = bytes.size.toULong())
    }
    return if (data.writeToURL(url, atomically = true)) url else null
}
