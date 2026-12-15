package com.trackr.core.designsystem.theme

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 配图容器统一圆角 `min(24dp, 短边 × 15%)` 的尺寸规则。
 *
 * 回归背景：公告头部横幅 694×91 自带约短边 21% 的圆角与蓝色描边，
 * 在 360dp 宽正文里只有约 47dp 高；容器若一律用 24dp 圆角会把原图边框切掉一圈。
 */
class AdaptiveShapesTest {

    private val density = Density(3f)
    private val shape = adaptiveImageShape()

    private fun radiusPx(width: Float, height: Float): Float =
        shape.topStart.toPx(Size(width, height), density)

    @Test
    fun bannerUsesShortSideFractionAndKeepsOwnCorners() {
        // 374dp 正文宽、694:91 横幅 -> 1124×147px（@3x）
        val radius = radiusPx(1124f, 147f)
        assertEquals(147f * ADAPTIVE_IMAGE_SHORT_SIDE_FRACTION, radius, 0.01f)
        assertEquals(22.05f, radius, 0.01f)
        // 原图自带圆角约短边 21%（实测 31px），容器圆角必须更小才能完整保留描边
        assertTrue("容器圆角 $radius 不应超过原图自带圆角", radius < 147f * 0.21f)
        assertTrue("短图不应触发 24dp 上限", radius < with(density) { AdaptiveImageMaxRadius.toPx() })
    }

    @Test
    fun tallImageRoundsProportionally() {
        // 961:231 尾部动图 -> 1124×270px（@3x）
        val radius = radiusPx(1124f, 270f)
        assertEquals(270f * ADAPTIVE_IMAGE_SHORT_SIDE_FRACTION, radius, 0.01f)
        assertTrue("越高的图圆角越大，但仍按比例", radius > radiusPx(1124f, 147f))
    }

    @Test
    fun largeImageIsCappedAt24dp() {
        assertEquals(with(density) { 24.dp.toPx() }, radiusPx(1080f, 1800f), 0.01f)
    }

    @Test
    fun zeroSizeDoesNotProduceNaN() {
        assertEquals(0f, radiusPx(0f, 0f), 0.0001f)
    }

    @Test
    fun customFractionAndMaxRadiusAreHonoured() {
        val custom = adaptiveImageShape(maxRadius = 12.dp, shortSideFraction = 0.2f)
        val radius = custom.topStart.toPx(Size(400f, 100f), density)
        assertEquals(20f, radius, 0.01f) // min(36px, 100×0.2)
        assertEquals(36f, custom.topStart.toPx(Size(400f, 400f), density), 0.01f) // 80 > 12dp=36px
    }
}
