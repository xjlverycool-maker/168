package com.trackr.feature.bus.citypicker

import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CityLogoImagePipelineLogicTest {

    @Test
    fun calculateSampleSize_keepsDecodedLongestSideAtLeastTarget() {
        // 1024 / 2 = 512 >= 320；1024 / 4 = 256 < 320，所以取 2
        assertEquals(2, calculatePowerOfTwoSampleSize(1024, 1024, 320))
        // 1400 / 4 = 350 >= 320；1400 / 8 = 175 < 320，所以取 4
        assertEquals(4, calculatePowerOfTwoSampleSize(1400, 1400, 320))
        // 320 / 2 = 160 < 320，所以保持 1
        assertEquals(1, calculatePowerOfTwoSampleSize(320, 320, 320))
        assertEquals(1, calculatePowerOfTwoSampleSize(200, 180, 320))
        assertEquals(1, calculatePowerOfTwoSampleSize(0, -10, 320))
    }

    @Test
    fun boundedLruCache_evictsEldestAndRefreshesOnAccess() {
        val cache = BoundedLogoLruCache<String, String>(maxEntries = 3)
        cache.put("url_1", "art_1")
        cache.put("url_2", "art_2")
        cache.put("url_3", "art_3")
        assertEquals(3, cache.size())

        assertEquals("art_1", cache.get("url_1"))
        cache.put("url_4", "art_4")

        assertEquals(3, cache.size())
        assertNull(cache.get("url_2"))
        assertEquals("art_1", cache.get("url_1"))
        assertEquals("art_3", cache.get("url_3"))
        assertEquals("art_4", cache.get("url_4"))
    }

    @Test
    fun boundedLruCache_overwriteDoesNotGrowBeyondLimit() {
        val cache = BoundedLogoLruCache<String, Int>(maxEntries = 2)
        cache.put("a", 1)
        cache.put("b", 2)
        cache.put("a", 3)
        assertEquals(2, cache.size())
        assertEquals(3, cache.get("a"))
        cache.put("c", 4)
        assertEquals(2, cache.size())
        assertNull(cache.get("b"))
        assertEquals(3, cache.get("a"))
        assertEquals(4, cache.get("c"))
    }

    @Test
    fun analyzeLogoBackdropFromPixels_extractsRingColorForStandardCircle() {
        val target = Color(red = 42, green = 128, blue = 210)
        val extracted = requireNotNull(
            analyzeLogoBackdropFromPixels(160, 160, circlePixels(160, 79f, target))
        )
        assertTrue(abs((extracted.red * 255f).roundToInt() - 42) <= 2)
        assertTrue(abs((extracted.green * 255f).roundToInt() - 128) <= 2)
        assertTrue(abs((extracted.blue * 255f).roundToInt() - 210) <= 2)
    }

    @Test
    fun analyzeLogoBackdropFromPixels_rejectsNonStandardCircleWithCornerBadge() {
        val pixels = circlePixels(
            sizePx = 160,
            radiusPx = 78f,
            color = Color(red = 50, green = 140, blue = 200),
            withCornerBadge = true
        )
        assertNull(analyzeLogoBackdropFromPixels(160, 160, pixels))
    }

    @Test
    fun analyzeLogoBackdropFromPixels_rejectsTooBrightOrTooDarkBackdrop() {
        assertNull(
            analyzeLogoBackdropFromPixels(
                160, 160, circlePixels(160, 79f, Color(red = 250, green = 250, blue = 250))
            )
        )
        assertNull(
            analyzeLogoBackdropFromPixels(
                160, 160, circlePixels(160, 79f, Color(red = 15, green = 15, blue = 15))
            )
        )
    }

    @Test
    fun analyzeLogoBackdropFromPixels_rejectsTooSmallBitmap() {
        assertNull(analyzeLogoBackdropFromPixels(16, 16, circlePixels(16, 7f, Color.Red)))
    }

    private fun circlePixels(
        sizePx: Int,
        radiusPx: Float,
        color: Color,
        withCornerBadge: Boolean = false
    ): (Int, Int) -> Color {
        val center = (sizePx - 1) / 2.0
        return { x, y ->
            val dx = x - center
            val dy = y - center
            val inCircle = dx * dx + dy * dy <= radiusPx * radiusPx
            val inBadge = withCornerBadge && x >= sizePx * 0.75f && y <= sizePx * 0.25f
            if (inCircle || inBadge) color else Color.Transparent
        }
    }
}
