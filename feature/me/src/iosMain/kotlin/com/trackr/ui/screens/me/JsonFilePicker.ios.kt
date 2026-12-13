@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.trackr.ui.screens.me

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.trackr.core.network.provider.rule.RuleValidator
import platform.Foundation.NSData
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataWithContentsOfURL
import platform.UIKit.UIApplication
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.UniformTypeIdentifiers.UTTypeData
import platform.UniformTypeIdentifiers.UTTypeJSON
import platform.UniformTypeIdentifiers.UTTypePlainText
import platform.darwin.NSObject

@Composable
internal actual fun rememberJsonFilePicker(
    onResult: (JsonFilePickResult) -> Unit,
    anyFileType: Boolean,
): (() -> Unit)? {
    val latestOnResult = rememberUpdatedState(onResult)
    var activeDelegate by remember { mutableStateOf<IosJsonPickerDelegate?>(null) }
    DisposableEffect(Unit) {
        onDispose { activeDelegate = null }
    }
    return remember(anyFileType) {
        {
            val presenter = findTopViewController()
            if (presenter == null) {
                latestOnResult.value(JsonFilePickResult.Error(pickerUnavailableMessage(anyFileType)))
            } else {
                val delegate = IosJsonPickerDelegate(anyFileType) { result ->
                    activeDelegate = null
                    if (result != null) latestOnResult.value(result)
                }
                activeDelegate = delegate
                val picker = UIDocumentPickerViewController(
                    forOpeningContentTypes = if (anyFileType) listOf(UTTypeJSON, UTTypePlainText, UTTypeData) else listOf(UTTypeJSON, UTTypePlainText),
                    asCopy = true
                )
                picker.allowsMultipleSelection = false
                picker.delegate = delegate
                presenter.presentViewController(picker, animated = true, completion = null)
            }
        }
    }
}

private class IosJsonPickerDelegate(
    private val anyFileType: Boolean,
    private val onFinish: (JsonFilePickResult?) -> Unit
) : NSObject(), UIDocumentPickerDelegateProtocol {

    override fun documentPicker(
        controller: UIDocumentPickerViewController,
        didPickDocumentsAtURLs: List<*>
    ) {
        val url = didPickDocumentsAtURLs.firstOrNull() as? NSURL
        if (url == null) {
            onFinish(null)
            return
        }
        val scoped = url.startAccessingSecurityScopedResource()
        val result = try {
            val data = NSData.dataWithContentsOfURL(url)
            if (data == null) {
                JsonFilePickResult.Error("无法读取所选文件")
            } else if (data.length.toLong() > RuleValidator.MAX_RULE_BYTES.toLong()) {
                JsonFilePickResult.Error(tooLargeMessage(RuleValidator.MAX_RULE_BYTES, anyFileType))
            } else {
                val text = NSString.create(data = data, encoding = NSUTF8StringEncoding)?.toString()
                if (text.isNullOrBlank()) {
                    JsonFilePickResult.Error("所选文件不是有效的 UTF-8 文本或内容为空")
                } else {
                    JsonFilePickResult.Content(text = text, displayName = url.lastPathComponent)
                }
            }
        } catch (e: Exception) {
            JsonFilePickResult.Error("读取文件失败：${e.message ?: "未知错误"}")
        } finally {
            if (scoped) url.stopAccessingSecurityScopedResource()
        }
        onFinish(result)
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
        onFinish(null)
    }
}

internal fun findTopViewController(): UIViewController? {
    val scenes = UIApplication.sharedApplication.connectedScenes
    val windowScene = scenes.firstOrNull { it is UIWindowScene } as? UIWindowScene
    val windows = windowScene?.windows ?: return null
    val keyWindow = (windows.firstOrNull { (it as? UIWindow)?.isKeyWindow() == true }
        ?: windows.firstOrNull()) as? UIWindow
    var top = keyWindow?.rootViewController ?: return null
    while (top.presentedViewController != null) {
        top = top.presentedViewController!!
    }
    return top
}
