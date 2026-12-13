package com.trackr.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ThemeColorsTest {

    private val scheme = ThemeScheme(
        id = "s1",
        name = "夜间",
        isDark = true,
        colors = mapOf(ThemeRole.Primary.key to 0xFFB69AE0.toInt(), ThemeRole.Background.key to 0xFF17121F.toInt()),
    )

    @Test
    fun `导入方案只有来源是导入时才算在用`() {
        val imported = ThemeColors(source = ThemeColorSource.Imported, schemes = listOf(scheme), schemeId = scheme.id)
        assertEquals(scheme, imported.activeScheme())
        // 换回其他来源时 id 留着，切回来还在
        val preset = imported.copy(source = ThemeColorSource.Preset)
        assertNull(preset.activeScheme())
        assertEquals(scheme.id, preset.schemeId)
        assertEquals(scheme, preset.copy(source = ThemeColorSource.Imported).activeScheme())
    }

    @Test
    fun `在用的方案没了就退回预设颜色`() {
        val dangling = ThemeColors(source = ThemeColorSource.Imported, schemes = listOf(scheme), schemeId = "gone")
        val normalized = dangling.normalized()
        assertEquals(ThemeColorSource.Preset, normalized.source)
        assertNull(normalized.schemeId)

        val empty = ThemeColors(source = ThemeColorSource.Imported).normalized()
        assertEquals(ThemeColorSource.Preset, empty.source)
    }

    @Test
    fun `自定义色值越界时回到默认预设色`() {
        assertEquals(ThemeSeed.Blue.rgb, ThemeColors(customRgb = -1).normalized().customRgb)
        assertEquals(ThemeSeed.Blue.rgb, ThemeColors(customRgb = 0x1000000).normalized().customRgb)
        assertEquals(0xCF304A, ThemeColors(customRgb = 0xCF304A).normalized().customRgb)
    }
}
