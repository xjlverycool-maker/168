/*
 * 公告分享：渠道枚举 + 平台分享契约。
 *
 * 渠道对照的是车来了官方 H5 里的 `cllforshare.js`：
 * 它只做两件事——页面在微信内置浏览器里时调 `wx.onMenuShareTimeline / onMenuShareAppMessage /
 * onMenuShareQQ / onMenuShareWeibo / onMenuShareQZone`，页面在自家 App 里时调
 * `cll.onShareMenuPoped()` 把同一份参数交给原生桥。
 * 也就是说：**官方 App 里那个「分享到朋友圈 / 微信 / QQ / QQ空间 / 取消」弹窗是原生的，不是网页弹的**，
 * 我们照此实现 M3 底栏，参数用同一套（title=公告标题、desc=涉及线路、link=公告地址、imgUrl=分享封面）。
 *
 * `scanQRCode` 在官方 jsApiList 里是被注释掉的（网页端不支持二维码分享），
 * 这里把它补成「生成公告二维码海报」——比只支持扫码更实用，且不依赖微信 JS-SDK 的签名。
 */
package com.trackr.feature.bus.notice

import org.koin.core.module.Module

/** 分享渠道。QR_CODE 走海报弹窗，不直接调系统分享。 */
enum class NoticeShareChannel {
    WECHAT_MOMENTS,
    WECHAT_FRIEND,
    QQ,
    QZONE,
    QR_CODE,
    SYSTEM
}

/**
 * 分享结果。
 *
 * 不用 Boolean：朋友圈在 Android 上没有公开的「纯文字分享」Intent，只能复制链接再拉起微信，
 * 这和「已弹出分享面板」是两种不同的用户预期，必须在 UI 上说清楚。
 */
sealed interface NoticeShareResult {
    /** 已拉起目标应用或系统分享面板 */
    data object Launched : NoticeShareResult

    /** 目标渠道不支持这种内容（如朋友圈纯文字），已复制到剪贴板并拉起 App */
    data object CopiedOnly : NoticeShareResult

    /** 目标应用未安装，已回退到系统分享面板 */
    data object TargetMissing : NoticeShareResult

    data object Failed : NoticeShareResult
}

/**
 * 平台分享能力。
 *
 * 刻意不做成 Composable：分享是命令式副作用（startActivity / presentViewController），
 * 而且要在按钮回调和协程里都能调。
 */
expect class PlatformShareHandler {
    /** 分享链接：标题、描述（涉及线路）、地址 */
    fun shareLink(
        channel: NoticeShareChannel,
        title: String,
        description: String,
        url: String
    ): NoticeShareResult

    /** 分享海报图片（PNG 字节）。Android 走 FileProvider，iOS 走 UIActivityViewController */
    fun shareImage(
        channel: NoticeShareChannel,
        pngBytes: ByteArray,
        fileName: String,
        title: String
    ): NoticeShareResult

    /**
     * 只复制文本到系统剪贴板。
     *
     * 海报是图片、链接点不了，弹窗里要留一个「复制完整原文链接」的入口；
     * commonMain 没有统一的剪贴板 API（CMP 的 ClipEntry 各平台构造方式不同），
     * 因此并入这个已注入的平台契约，而不是在 Composable 里直接调平台类型。
     */
    fun copyText(text: String)

    /**
     * 把导出的海报 PNG 写入系统相册。
     *
     * - Android：`MediaStore.Images.Media` 写入 `Pictures/BusNotices`，Android 10+ 走分区存储，
     *   不需要申请存储运行时权限；低版本无权限时安全返回 false。
     * - iOS：`UIImageWriteToSavedPhotosAlbum`，需在 Info.plist 提供
     *   `NSPhotoLibraryAddUsageDescription`，否则系统会终止进程。
     *
     * @return true 表示已成功写入系统相册
     */
    suspend fun saveImageToGallery(pngBytes: ByteArray, fileName: String): Boolean
}

/** 平台分享实现的 Koin 模块（Android 需要 Context，iOS 不需要） */
expect val busPlatformModule: Module
