package com.trackr.feature.bus.citypicker

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 进程级有界 LRU 缓存（atomicfu 锁，commonMain 纯 Kotlin）。
 *
 * 城市图标 URL 内容寻址，32 张 320px ARGB_8888 约 13MB 上限，避免反复切换数据源时缓存只增不减。
 */
internal class BoundedLogoLruCache<K : Any, V : Any>(
    private val maxEntries: Int = 32
) : SynchronizedObject() {

    init {
        require(maxEntries > 0) { "maxEntries 必须大于 0" }
    }

    private val map = LinkedHashMap<K, V>(maxEntries + 1, 0.75f, true)

    fun get(key: K): V? = synchronized(this) { map[key] }

    fun put(key: K, value: V): V? = synchronized(this) {
        val previous = map.put(key, value)
        while (map.size > maxEntries) {
            val eldest = map.keys.iterator().next()
            map.remove(eldest)
        }
        previous
    }

    fun size(): Int = synchronized(this) { map.size }

    fun clear() = synchronized(this) { map.clear() }
}

/**
 * 计算 2 的幂次下采样率，保证下采样后最长边仍 >= [targetMaxSidePx]，
 * 后续再由 downscaleLogo 精确缩放到目标尺寸，兼顾解码内存峰值与边缘抗锯齿。
 */
internal fun calculatePowerOfTwoSampleSize(
    rawWidth: Int,
    rawHeight: Int,
    targetMaxSidePx: Int
): Int {
    if (rawWidth <= 0 || rawHeight <= 0 || targetMaxSidePx <= 0) return 1
    val rawMax = max(rawWidth, rawHeight)
    var sampleSize = 1
    while (rawMax / (sampleSize * 2) >= targetMaxSidePx) {
        sampleSize *= 2
    }
    return sampleSize
}

/**
 * 跨平台解码并下采样城市图标。
 * Android 侧用 inSampleSize 在解码期降峰值（保留 ARGB_8888 与 SOFTWARE 配置）；
 * iOS 侧沿用 Skia 原生解码。
 */
internal expect fun ByteArray.decodeSampledCityLogo(targetMaxSidePx: Int = 320): ImageBitmap

/** 极坐标采样点数：64 个方位角，圆周分布均匀 */
private const val LOGO_ANGLE_STEPS = 64

/** 环带采样半径（相对外接圆半径），落在原 0.88..0.96 环带内 */
private val LOGO_RING_RATIOS = doubleArrayOf(0.89, 0.92, 0.95)

/** 圆外检测半径倍数：覆盖 1.05r 到方形四角（约 1.414r） */
private val LOGO_OUTSIDE_RATIOS = doubleArrayOf(1.05, 1.18, 1.32, 1.46)

/** 圆外不透明像素占比超过该值说明不是标准纯圆图标，降级 */
private const val LOGO_OUTSIDE_OPAQUE_MAX = 0.02f

/** 环带有效样本下限，不足则降级 */
private const val LOGO_MIN_RING_SAMPLES = 16

/**
 * 极坐标稀疏环带取色：替代原二维网格全图遍历，采样点从约 2.5 万次降到约 450 次。
 *
 * 保持原有判定语义不变：
 * - 圆外不透明像素（alpha > 0.08f）占比 > 2% 判「非标准圆」降级；
 * - 环带（0.88..0.96r）不透明像素（alpha > 0.9f）RGB 中位数作为卡片底色；
 * - 有效样本 < 16 降级；亮度 (max+min)/2 超出 0.15..0.94 降级，不做 HSL 调色。
 */
internal fun analyzeLogoBackdropSparse(bitmap: ImageBitmap): Color? {
    val pixels = bitmap.toPixelMap()
    return analyzeLogoBackdropFromPixels(bitmap.width, bitmap.height) { x, y -> pixels[x, y] }
}

/**
 * 纯像素采样版环带取色，便于在 commonTest 中不依赖任何平台位图即可验证算法与降级条件。
 */
internal fun analyzeLogoBackdropFromPixels(
    width: Int,
    height: Int,
    pixelAt: (Int, Int) -> Color
): Color? {
    if (width < 32 || height < 32) return null

    val centerX = (width - 1) / 2.0
    val centerY = (height - 1) / 2.0
    val radius = minOf(width, height) / 2.0
    val angleStep = (2.0 * PI) / LOGO_ANGLE_STEPS

    var outsideTotal = 0
    var outsideOpaque = 0
    for (ratio in LOGO_OUTSIDE_RATIOS) {
        val r = radius * ratio
        for (i in 0 until LOGO_ANGLE_STEPS) {
            val theta = i * angleStep
            val x = (centerX + r * cos(theta)).roundToInt()
            val y = (centerY + r * sin(theta)).roundToInt()
            if (x in 0 until width && y in 0 until height) {
                outsideTotal++
                if (pixelAt(x, y).alpha > 0.08f) outsideOpaque++
            }
        }
    }
    // 圆外不透明占比超过 2% 说明带角标/异形外框，不是标准纯圆图标
    if (outsideTotal == 0 || outsideOpaque.toFloat() / outsideTotal > LOGO_OUTSIDE_OPAQUE_MAX) {
        return null
    }

    val reds = ArrayList<Int>(LOGO_ANGLE_STEPS * LOGO_RING_RATIOS.size)
    val greens = ArrayList<Int>(LOGO_ANGLE_STEPS * LOGO_RING_RATIOS.size)
    val blues = ArrayList<Int>(LOGO_ANGLE_STEPS * LOGO_RING_RATIOS.size)
    for (ratio in LOGO_RING_RATIOS) {
        val r = radius * ratio
        for (i in 0 until LOGO_ANGLE_STEPS) {
            val theta = i * angleStep
            val x = (centerX + r * cos(theta)).roundToInt()
            val y = (centerY + r * sin(theta)).roundToInt()
            if (x in 0 until width && y in 0 until height) {
                val color = pixelAt(x, y)
                if (color.alpha > 0.9f) {
                    reds.add((color.red * 255f).roundToInt())
                    greens.add((color.green * 255f).roundToInt())
                    blues.add((color.blue * 255f).roundToInt())
                }
            }
        }
    }
    if (reds.size < LOGO_MIN_RING_SAMPLES) return null

    return constrainLogoBackdrop(median(reds), median(greens), median(blues))
}

private fun median(values: MutableList<Int>): Int {
    values.sort()
    val mid = values.size / 2
    return if (values.size % 2 == 0) (values[mid - 1] + values[mid]) / 2 else values[mid]
}

/**
 * 亮度约束：接近纯白会和弹窗背景融在一起，过暗显得压抑；返回 null 即降级。
 * 注意不做调色——浅色插画的 HSL 饱和度普遍接近 1，钳制会改色并让四角与圆缘出现色差，
 * 这里只做接受区间判断，通过的色一律用环带中位数原值，保证无缝。
 */
private fun constrainLogoBackdrop(red: Int, green: Int, blue: Int): Color? {
    val max = maxOf(red, green, blue) / 255f
    val min = minOf(red, green, blue) / 255f
    val lightness = (max + min) / 2f
    if (lightness > 0.94f || lightness < 0.15f) return null
    return Color(red, green, blue)
}
