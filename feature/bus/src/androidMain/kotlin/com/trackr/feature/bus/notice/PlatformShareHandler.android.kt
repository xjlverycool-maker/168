/*
 * Android 侧分享实现。
 *
 * 微信 / QQ 没有公开的「只分享链接」SDK 入口（要接各家 SDK 与 AppID），
 * 但系统级 ACTION_SEND + 精确包名可以直达它们的分享面板，且不需要第三方 SDK 与签名校验。
 * 这也是官方 cll 桥接做的同一件事：把 title/desc/link/imgUrl 交给宿主原生层。
 *
 * 朋友圈是例外：微信没有公开的「纯文字/纯链接分享到朋友圈」Intent，只能由用户在微信里
 * 选「分享到朋友圈」。所以这里复制文案 + 拉起微信，并如实返回 [NoticeShareResult.CopiedOnly]，
 * 让 UI 提示「链接已复制，粘贴即可分享到朋友圈」，而不是假装分享成功。
 */
package com.trackr.feature.bus.notice

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import coil3.ComponentRegistry
import coil3.ImageLoader
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.dsl.module
import java.io.File
import java.io.IOException

private const val WECHAT_PACKAGE = "com.tencent.mm"
private const val QQ_PACKAGE = "com.tencent.mobileqq"
private const val QZONE_PACKAGE = "com.qzone"

/** 海报图片的临时目录，必须与 `res/xml/update_paths.xml` 里的 cache-path 一致 */
private const val SHARED_POSTER_DIR = "shared_posters"

/** 相册里存放公告海报的子目录：Pictures/BusNotices */
private const val POSTER_ALBUM_DIR = "BusNotices"

actual class PlatformShareHandler(private val context: Context) {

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
        // 先复制：朋友圈路径要靠粘贴，QQ 某些版本也会吞掉 EXTRA_TEXT
        copyToClipboard(text)

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, text)
        }

        return when (channel) {
            NoticeShareChannel.WECHAT_FRIEND -> sendTo(WECHAT_PACKAGE, intent)
            NoticeShareChannel.QQ -> sendTo(QQ_PACKAGE, intent)
            NoticeShareChannel.QZONE -> sendTo(QZONE_PACKAGE, intent)
            NoticeShareChannel.WECHAT_MOMENTS -> {
                // 朋友圈不支持直接发纯文本，拉起微信让用户自己粘贴
                openApp(WECHAT_PACKAGE)
                NoticeShareResult.CopiedOnly
            }
            NoticeShareChannel.QR_CODE, NoticeShareChannel.SYSTEM -> chooser(intent)
        }
    }

    actual fun shareImage(
        channel: NoticeShareChannel,
        pngBytes: ByteArray,
        fileName: String,
        title: String
    ): NoticeShareResult {
        if (pngBytes.isEmpty()) return NoticeShareResult.Failed
        val uri = runCatching {
            val dir = File(context.cacheDir, SHARED_POSTER_DIR).apply { mkdirs() }
            val file = File(dir, fileName.toSafeFileName())
            file.writeBytes(pngBytes)
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull() ?: return NoticeShareResult.Failed

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        return when (channel) {
            // 海报进微信后，用户可以在微信里自己选「发给朋友」或「分享到朋友圈」
            NoticeShareChannel.WECHAT_FRIEND, NoticeShareChannel.WECHAT_MOMENTS ->
                sendTo(WECHAT_PACKAGE, intent)
            NoticeShareChannel.QQ -> sendTo(QQ_PACKAGE, intent)
            NoticeShareChannel.QZONE -> sendTo(QZONE_PACKAGE, intent)
            NoticeShareChannel.QR_CODE, NoticeShareChannel.SYSTEM -> chooser(intent)
        }
    }

    actual fun copyText(text: String) {
        copyToClipboard(text)
    }

    /**
     * 保存海报到系统相册（`Pictures/BusNotices`）。
     *
     * Android 10+ 用 MediaStore 的分区存储 + IS_PENDING 两段式写入：不需要任何存储权限，
     * 写入完成前其他应用看不到半截文件；成功返回 MediaStore 生成的真实 `content://` Uri
     * （不是 file://，不会触发 Android 7+ 的 FileUriExposedException）。
     * Android 8/9 没有分区存储，未授予 WRITE_EXTERNAL_STORAGE 时 insert/openOutputStream 会抛
     * SecurityException；这里统一转成带原因的 [SaveGalleryResult.Failure]，写失败还会删掉半截记录。
     */
    actual suspend fun saveImageToGallery(
        pngBytes: ByteArray,
        fileName: String
    ): SaveGalleryResult = withContext(Dispatchers.IO) {
        if (pngBytes.isEmpty()) {
            return@withContext SaveGalleryResult.Failure("海报图像数据为空")
        }

        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName.toSafeFileName())
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_PICTURES}/$POSTER_ALBUM_DIR"
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val uri = runCatching {
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        }.getOrElse { throwable ->
            return@withContext SaveGalleryResult.Failure(throwable.toSaveFailureReason())
        } ?: return@withContext SaveGalleryResult.Failure("系统相册拒绝创建文件，请检查存储空间")

        runCatching {
            val out = resolver.openOutputStream(uri)
                ?: error("无法打开相册输出流")
            out.use { it.write(pngBytes) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
        }.fold(
            onSuccess = { SaveGalleryResult.Success(mediaUri = uri.toString()) },
            onFailure = { throwable ->
                // 半截文件不能留在相册里：写失败时把刚插入的 MediaStore 行删掉
                runCatching { resolver.delete(uri, null, null) }.let { }
                SaveGalleryResult.Failure(throwable.toSaveFailureReason())
            }
        )
    }

    /**
     * 平台级保存反馈：系统 Toast 作为保底提示。
     *
     * 弹窗里的 M3 浮动胶囊提示条负责可交互的「去相册查看」，但 Toast 独立于 Dialog Window，
     * 即使用户正好把弹窗关掉也能看到保存结果。
     */
    actual fun notifySaveResult(result: SaveGalleryResult) {
        val message = when (result) {
            is SaveGalleryResult.Success -> "海报已保存到系统相册"
            is SaveGalleryResult.Failure -> "保存失败：${result.reason}"
        }
        runCatching {
            Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show()
        }.let { }
    }

    /**
     * 直达系统相册查看刚保存的海报。
     *
     * 只接受 `content://`（MediaStore 返回的 Uri），拒绝 `file://` 等外部传入的任意 scheme：
     * Android 7+ 直接暴露 file:// 会 FileUriExposedException，跨应用授权也只对 content:// 有效。
     * 不调用 resolveActivity：Android 11+ 包可见性会让未在 manifest `<queries>` 声明的隐式 Intent
     * 返回 null（见本文件 sendTo 的注释），直接 startActivity 靠异常走降级更可靠。
     */
    actual fun openSystemGallery(mediaUri: String?) {
        val contentUri = parseGalleryContentUri(mediaUri)
        if (contentUri != null && startActivitySafely(galleryItemIntent(contentUri))) return
        if (startActivitySafely(galleryAppIntent())) return
        startActivitySafely(galleryImageFallbackIntent())
    }

    /** 直接 startActivity；ActivityNotFoundException / SecurityException 都转成 false 触发下一级降级 */
    private fun startActivitySafely(intent: Intent): Boolean =
        runCatching { context.startActivity(intent) }.isSuccess

    private fun Throwable.toSaveFailureReason(): String = when (this) {
        is SecurityException -> "没有相册写入权限，请在系统设置中授权"
        is IOException -> {
            val detail = message.orEmpty()
            if (detail.contains("ENOSPC", ignoreCase = true) ||
                detail.contains("No space", ignoreCase = true)
            ) {
                "存储空间不足，请清理后重试"
            } else {
                "无法写入相册文件，请检查存储空间"
            }
        }
        else -> "系统相册写入异常，请重试"
    }

    /**
     * 精确包名发送。
     *
     * Android 11+ 的 `resolveActivity` 需要 manifest 里 `<queries>` 声明对应包名，
     * 否则恒为 null，会误判成「未安装」而退到系统面板（见 androidApp 的 AndroidManifest）。
     */
    private fun sendTo(packageName: String, intent: Intent): NoticeShareResult {
        val targeted = Intent(intent).setPackage(packageName)
        val resolvable = runCatching {
            targeted.resolveActivity(context.packageManager) != null
        }.getOrDefault(false)

        if (!resolvable) {
            openApp(packageName)
            return chooser(intent).takeIf { it == NoticeShareResult.Launched }
                ?: NoticeShareResult.TargetMissing
        }
        return runCatching {
            context.startActivity(targeted.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            NoticeShareResult.Launched
        }.getOrElse {
            chooser(intent).takeIf { it == NoticeShareResult.Launched } ?: NoticeShareResult.TargetMissing
        }
    }

    private fun chooser(intent: Intent): NoticeShareResult = runCatching {
        context.startActivity(
            Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        NoticeShareResult.Launched
    }.getOrElse { NoticeShareResult.Failed }

    private fun openApp(packageName: String) {
        runCatching {
            context.packageManager.getLaunchIntentForPackage(packageName)
                ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ?.let(context::startActivity)
        }.let { }
    }

    private fun copyToClipboard(text: String) {
        runCatching {
            val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            manager.setPrimaryClip(ClipData.newPlainText("bus_notice", text))
        }.let { }
    }

    /** 标题当文件名时去掉路径分隔符与 Windows/Android 都不接受的控制字符 */
    private fun String.toSafeFileName(): String {
        val cleaned = replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_").trim()
        if (cleaned.isEmpty()) return "notice.png"
        return if (cleaned.endsWith(".png", ignoreCase = true)) cleaned else "$cleaned.png"
    }
}

/**
 * 校验并解析相册 Uri：只放行 `content://`。
 *
 * 保存成功返回的是 MediaStore 生成的 `content://media/external/images/media/<id>`；
 * 这里显式拒绝 `file://` / 裸路径 / 其它 scheme，保证跨应用打开时不会走 FileUriExposedException 路径。
 */
internal fun parseGalleryContentUri(mediaUri: String?): Uri? = mediaUri
    ?.takeIf { it.isNotBlank() }
    ?.let { runCatching { Uri.parse(it) }.getOrNull() }
    ?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }

/** 优先：用 MediaStore 的 content Uri 直接打开刚保存的海报大图（读授权 + 新任务栈） */
internal fun galleryItemIntent(contentUri: Uri): Intent =
    Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(contentUri, "image/*")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

/** 降级 A：系统标准相册 Category（部分 ROM 对 ACTION_VIEW 单图支持不全） */
internal fun galleryAppIntent(): Intent =
    Intent(Intent.ACTION_MAIN).apply {
        addCategory(Intent.CATEGORY_APP_GALLERY)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

/** 降级 B：系统图片浏览器 */
internal fun galleryImageFallbackIntent(): Intent =
    Intent(Intent.ACTION_VIEW).apply {
        type = "image/*"
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

actual val busPlatformModule: Module = module {
    single { PlatformShareHandler(androidContext()) }
    // 公告图片：复用 :androidApp 提供的 HttpClient，挂 Android 原生 GIF 解码器
    single<ImageLoader> { buildNoticeImageLoader(androidContext(), get()) }
}

/**
 * Android 的 GIF 解码器。
 *
 * API 28+ 用系统的 `AnimatedImageDecoder`（硬件解码、内存占用低）；
 * 更低版本回退到 `GifDecoder`（纯 Java 逐帧解，慢但可用）。项目的 minSdk 覆盖到 26，
 * 所以两套都要挂，不能只挂 `AnimatedImageDecoder` 否则 26/27 上 GIF 直接不显示。
 */
actual fun ComponentRegistry.Builder.addPlatformImageDecoders() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        add(AnimatedImageDecoder.Factory())
    } else {
        add(GifDecoder.Factory())
    }
}
