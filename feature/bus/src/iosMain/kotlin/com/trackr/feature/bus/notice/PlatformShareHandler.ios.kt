/*
 * iOS 侧分享实现。
 *
 * 和 Android 的差别：iOS 没有「指定包名直达某个 App」的概念，正确做法是
 * UIActivityViewController——用户在系统面板里自己选微信 / 朋友圈 / QQ / 拷贝，
 * 已安装的社交 App 会以 Share Extension 出现。所以这里的 channel 参数只用于
 * 决定「分享链接还是图片」，不再区分具体目标。
 *
 * 链接先写进 UIPasteboard：Cllelaile 官方在 iOS 上也是同样的兜底（用户取消面板还能粘贴）。
 */
package com.trackr.feature.bus.notice

import coil3.ComponentRegistry
import coil3.ImageLoader
import coil3.PlatformContext
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import org.koin.core.module.Module
import org.koin.dsl.module
import platform.Foundation.NSData
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIImage
import platform.UIKit.UIPasteboard
import platform.UIKit.UIViewController
import platform.UIKit.popoverPresentationController

actual class PlatformShareHandler {

    actual fun shareLink(
        channel: NoticeShareChannel,
        title: String,
        description: String,
        url: String
    ): NoticeShareResult {
        val text = buildString {
            append(title)
            if (description.isNotBlank()) append('\n').append(description)
            append('\n').append(url)
        }
        runCatching { UIPasteboard.generalPasteboard.string = text }

        val items = buildList<Any> {
            add(text)
            NSURL.URLWithString(url)?.let { add(it) }
        }
        return present(items)
    }

    actual fun shareImage(
        channel: NoticeShareChannel,
        pngBytes: ByteArray,
        fileName: String,
        title: String
    ): NoticeShareResult {
        if (pngBytes.isEmpty()) return NoticeShareResult.Failed
        val image = runCatching {
            val data = pngBytes.toNSData() ?: return NoticeShareResult.Failed
            UIImage.imageWithData(data) ?: return NoticeShareResult.Failed
        }.getOrNull() ?: return NoticeShareResult.Failed
        return present(listOf(image))
    }

    actual fun copyText(text: String) {
        runCatching { UIPasteboard.generalPasteboard.string = text }
    }

    private fun present(items: List<Any>): NoticeShareResult {
        val host = topViewController() ?: return NoticeShareResult.Failed
        return runCatching {
            val controller = UIActivityViewController(
                activityItems = items,
                applicationActivities = null
            )
            // iPad 上不给锚点会直接崩（popover 必须有 sourceView）
            controller.popoverPresentationController?.sourceView = host.view
            host.presentViewController(controller, animated = true, completion = null)
            NoticeShareResult.Launched
        }.getOrElse { NoticeShareResult.Failed }
    }

    private fun topViewController(): UIViewController? {
        var current = UIApplication.sharedApplication.keyWindow?.rootViewController
        while (current?.presentedViewController != null) {
            current = current.presentedViewController
        }
        return current
    }
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun ByteArray.toNSData(): NSData? {
    if (isEmpty()) return null
    return usePinned { pinned ->
        NSData.create(bytes = pinned.addressOf(0), length = size.toULong())
    }
}

actual val busPlatformModule: Module = module {
    single { PlatformShareHandler() }
    // 公告图片：iOS 传 Coil 的 PlatformContext 单例，网络仍走调用方的 Ktor HttpClient
    single<ImageLoader> { buildNoticeImageLoader(PlatformContext.INSTANCE, get()) }
}

/**
 * iOS 不需要额外解码器：Coil 3 在 iOS 上走 Skia 的 `Codec`，多帧 GIF 由它自己逐帧解。
 * 这里保留 actual 是为了以后要接 `coil-gif` 或自定义解码时有落点。
 */
actual fun ComponentRegistry.Builder.addPlatformImageDecoders() = Unit
