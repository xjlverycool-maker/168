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
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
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
     * 写入完成前其他应用看不到半截文件。Android 8/9 没有分区存储，无权限时 insert 会抛
     * SecurityException，这里统一被 runCatching 收成 false，由 UI 提示保存失败而不崩溃。
     */
    actual suspend fun saveImageToGallery(pngBytes: ByteArray, fileName: String): Boolean =
        withContext(Dispatchers.IO) {
            if (pngBytes.isEmpty()) return@withContext false
            runCatching {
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
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return@runCatching false

                val written = resolver.openOutputStream(uri)?.use { out ->
                    out.write(pngBytes)
                    true
                } ?: false
                if (!written) {
                    resolver.delete(uri, null, null)
                    return@runCatching false
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
                true
            }.getOrDefault(false)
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
        }
    }

    private fun copyToClipboard(text: String) {
        runCatching {
            val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            manager.setPrimaryClip(ClipData.newPlainText("bus_notice", text))
        }
    }

    /** 标题当文件名时去掉路径分隔符与 Windows/Android 都不接受的控制字符 */
    private fun String.toSafeFileName(): String {
        val cleaned = replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_").trim()
        if (cleaned.isEmpty()) return "notice.png"
        return if (cleaned.endsWith(".png", ignoreCase = true)) cleaned else "$cleaned.png"
    }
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
