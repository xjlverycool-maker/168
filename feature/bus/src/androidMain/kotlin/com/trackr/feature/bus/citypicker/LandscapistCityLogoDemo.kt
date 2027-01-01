package com.trackr.feature.bus.citypicker

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.skydoves.landscapist.core.BitmapConfig
import com.skydoves.landscapist.core.DownsamplingStrategy
import com.skydoves.landscapist.core.ImageRequest
import com.skydoves.landscapist.core.Landscapist
import com.skydoves.landscapist.core.LandscapistConfig
import com.skydoves.landscapist.core.model.CachePolicy
import com.skydoves.landscapist.core.model.DataSource
import com.skydoves.landscapist.core.model.ImageResult
import com.skydoves.landscapist.core.network.FetchResult
import com.skydoves.landscapist.core.network.ImageFetcher
import kotlinx.coroutines.flow.Flow

/**
 * Landscapist 核心引擎隔离对照演示（仅 androidMain，不接入生产城市图标链路）。
 *
 * 设计要点：
 * - 出网仍由规则客户端完成白名单审计与 1MB 上限；这里只接收已审计的字节数组，
 *   自定义 [ApprovedBytesFetcher] 拒绝任何未提交字节的 URL，杜绝旁路出网。
 * - 关闭磁盘缓存（与隐私口径一致）、关闭 RGB_565（保护透明四角）与 HARDWARE（保证 toPixelMap 可读）。
 * - 解码尺寸由 [ImageRequest.size] 指定，交由 Landscapist 的 AUTO/FIT 降采样与内存 LRU 处理。
 */
internal object LandscapistCityLogoDemo {

    private const val MAX_APPROVED_BYTES = 1024 * 1024

    private val approvedBytes = BoundedLogoLruCache<String, ByteArray>(maxEntries = 32)

    private val engine: Landscapist = Landscapist.builder()
        .config(
            LandscapistConfig(
                memoryCacheSize = 12L * 1024 * 1024,
                diskCacheSize = 0L,
                bitmapConfig = BitmapConfig(
                    strategy = DownsamplingStrategy.FIT,
                    allowRgb565 = false,
                    allowHardware = false
                ),
                weakReferencesEnabled = false
            )
        )
        .noDiskCache()
        .fetcher(ApprovedBytesFetcher())
        .build()

    /** 仅接收已经过规则域名白名单与字节上限校验的 HTTPS 城市图标地址与内容 */
    fun submitApprovedBytes(approvedUrl: String, bytes: ByteArray) {
        require(approvedUrl.startsWith("https://")) { "只接受已通过规则白名单审计的 HTTPS 图标地址" }
        require(bytes.isNotEmpty() && bytes.size <= MAX_APPROVED_BYTES) { "图标字节数超出规则上限" }
        approvedBytes.put(approvedUrl, bytes)
    }

    /** 观察 Landscapist 的解码结果与缓存命中来源；不会发起任何直接网络请求 */
    fun load(approvedUrl: String, targetPx: Int = 320): Flow<ImageResult> {
        require(approvedUrl.startsWith("https://")) { "只接受已通过规则白名单审计的 HTTPS 图标地址" }
        return engine.load(
            ImageRequest.builder()
                .model(approvedUrl)
                .size(targetPx, targetPx)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .diskCachePolicy(CachePolicy.DISABLED)
                .build()
        )
    }

    /** 把 Landscapist 的 Android 平台位图转回 Compose ImageBitmap，供既有环带取色使用 */
    fun asImageBitmap(result: ImageResult.Success): ImageBitmap? =
        (result.data as? Bitmap)?.asImageBitmap()

    fun clear() {
        engine.clearMemoryCache()
        approvedBytes.clear()
    }

    private class ApprovedBytesFetcher : ImageFetcher {
        override fun canHandle(model: Any?): Boolean =
            model is String && approvedBytes.get(model) != null

        override suspend fun fetch(request: ImageRequest): FetchResult {
            val url = request.model as? String
                ?: return FetchResult.Error(
                    IllegalArgumentException("仅接受已审计的城市图标 URL")
                )
            val data = approvedBytes.get(url)
                ?: return FetchResult.Error(
                    IllegalArgumentException("未经规则白名单审计的地址不允许发起请求")
                )
            return FetchResult.Success(
                data = data,
                mimeType = "image/png",
                dataSource = DataSource.MEMORY
            )
        }
    }
}
