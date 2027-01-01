package com.trackr.feature.bus.citypicker

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/**
 * 解码期下采样：先只探边界拿原始宽高，再按 2 的幂次 inSampleSize 解码，
 * 避免「整张 1024px 大图完整解码后再缩小」的瞬时内存峰值。
 *
 * 保留 ARGB_8888（保护透明四角）与默认 SOFTWARE 配置（后续 toPixelMap 取色必须可读像素），
 * 不使用 RGB_565 或 HARDWARE。解码失败由调用方 runCatching 兜底为文字首字。
 */
internal actual fun ByteArray.decodeSampledCityLogo(targetMaxSidePx: Int): ImageBitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(this, 0, size, bounds)
    val options = BitmapFactory.Options().apply {
        inSampleSize = calculatePowerOfTwoSampleSize(
            rawWidth = bounds.outWidth,
            rawHeight = bounds.outHeight,
            targetMaxSidePx = targetMaxSidePx
        )
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val decoded = BitmapFactory.decodeByteArray(this, 0, size, options)
        ?: error("城市图标解码失败（bytes=$size）")
    return decoded.asImageBitmap()
}
