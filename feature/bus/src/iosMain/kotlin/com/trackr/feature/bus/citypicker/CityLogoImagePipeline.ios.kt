package com.trackr.feature.bus.citypicker

import androidx.compose.ui.graphics.ImageBitmap
import org.jetbrains.compose.resources.decodeToImageBitmap

/**
 * iOS 侧 Skia 原生解码，再由公共 downscaleLogo 精确缩放到目标尺寸。
 * 解码失败由调用方 runCatching 兜底为文字首字。
 */
internal actual fun ByteArray.decodeSampledCityLogo(targetMaxSidePx: Int): ImageBitmap =
    decodeToImageBitmap()
