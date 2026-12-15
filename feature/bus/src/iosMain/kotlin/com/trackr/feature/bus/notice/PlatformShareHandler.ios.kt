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
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.suspendCancellableCoroutine
import org.koin.core.module.Module
import org.koin.dsl.module
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIImage
import platform.UIKit.UINotificationFeedbackGenerator
import platform.UIKit.UINotificationFeedbackType
import platform.UIKit.UIImageWriteToSavedPhotosAlbum
import platform.UIKit.UIPasteboard
import platform.UIKit.UIViewController
import platform.UIKit.popoverPresentationController
import platform.darwin.NSObject
import kotlin.coroutines.resume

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

    /**
     * 挂起保存回调期间强引用 target 对象：`UIImageWriteToSavedPhotosAlbum` 不保证强持有
     * completionTarget，局部对象若先被回收，回调就永远等不到。UI 侧同一时刻只会有一个保存任务。
     */
    private var pendingSaveCallback: NSObject? = null

    /**
     * 保存海报到系统照片库。
     *
     * `UIImageWriteToSavedPhotosAlbum` 是回调式 API，这里用 `suspendCancellableCoroutine`
     * 把「写完 / 失败」的 delegate 回调挂起为 [SaveGalleryResult]；Info.plist 必须带
     * `NSPhotoLibraryAddUsageDescription`，否则系统会直接终止进程。
     * iOS 没有公开的单张照片深链，成功时 mediaUri 返回 null，「去相册查看」统一打开照片 App。
     */
    @OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
    actual suspend fun saveImageToGallery(
        pngBytes: ByteArray,
        fileName: String
    ): SaveGalleryResult {
        if (pngBytes.isEmpty()) return SaveGalleryResult.Failure("海报图像数据为空")
        val data = pngBytes.toNSData()
            ?: return SaveGalleryResult.Failure("海报图像数据无效")
        val image = runCatching { UIImage.imageWithData(data) }.getOrNull()
            ?: return SaveGalleryResult.Failure("海报图片解码失败")

        return suspendCancellableCoroutine { continuation ->
            val callback = object : NSObject() {
                @ObjCAction
                fun imageDidFinishSavingWithError(
                    image: UIImage?,
                    error: NSError?,
                    contextInfo: COpaquePointer?
                ) {
                    pendingSaveCallback = null
                    if (continuation.isActive) {
                        continuation.resume(
                            if (error == null) {
                                SaveGalleryResult.Success(mediaUri = null)
                            } else {
                                SaveGalleryResult.Failure(error.toSaveFailureReason())
                            }
                        )
                    }
                }
            }
            pendingSaveCallback = callback
            UIImageWriteToSavedPhotosAlbum(
                image = image,
                completionTarget = callback,
                completionSelector = NSSelectorFromString(
                    "imageDidFinishSavingWithError:error:contextInfo:"
                ),
                contextInfo = null
            )
        }
    }

    /**
     * iOS 原生保存反馈：成功 / 失败统一用 UINotificationFeedbackGenerator 给出触觉确认。
     * 视觉提示（M3 浮动胶囊提示条）由 commonMain 的弹窗负责，双端共享同一套 UI。
     */
    actual fun notifySaveResult(result: SaveGalleryResult) {
        runCatching {
            val generator = UINotificationFeedbackGenerator()
            generator.prepare()
            generator.notificationOccurred(
                when (result) {
                    is SaveGalleryResult.Success ->
                        UINotificationFeedbackType.UINotificationFeedbackTypeSuccess
                    is SaveGalleryResult.Failure ->
                        UINotificationFeedbackType.UINotificationFeedbackTypeError
                }
            )
        }
    }

    /**
     * 打开系统照片 App。`photos-redirect://` 是系统照片 App 的跳转 scheme；
     * 不走 canOpenURL（自定义 scheme 需要 Info.plist 白名单），直接 openURL 由系统分发。
     */
    actual fun openSystemGallery(mediaUri: String?) {
        val url = NSURL.URLWithString("photos-redirect://") ?: return
        runCatching {
            UIApplication.sharedApplication.openURL(
                url,
                options = emptyMap<Any?, Any>(),
                completionHandler = null
            )
        }
    }

    private fun NSError.toSaveFailureReason(): String {
        val detail = localizedDescription.lowercase()
        return when {
            "denied" in detail || "permission" in detail || "authoriz" in detail ->
                "没有相册写入权限，请在系统设置中开启"
            "space" in detail || "storage" in detail || "disk" in detail ->
                "存储空间不足，请清理后重试"
            else -> "无法写入系统相册，请重试"
        }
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
