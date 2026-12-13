package com.trackr.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class ThemeColorSource { System, Preset, Custom, Imported }

@Serializable
enum class ThemeColorStyle { TonalSpot, Neutral, Vibrant, Expressive, Fidelity, Content, Monochrome, Rainbow, FruitSalad }

@Serializable
enum class ThemeSeed(val rgb: Int) {
    Blue(0x1F5FD6), Teal(0x00796B), Purple(0x7954A1), Rose(0xB34F78), Orange(0xAA5C12), Gray(0x66717E)
}

@Serializable
enum class SystemThemeSeed { Primary, Secondary, Tertiary }

/** Store choices, never a snapshot of wallpaper colors: those must keep following the system. */
@Serializable
data class ThemeColors(
    val source: ThemeColorSource = ThemeColorSource.Preset,
    val preset: ThemeSeed = ThemeSeed.Blue,
    val customRgb: Int = ThemeSeed.Blue.rgb,
    val style: ThemeColorStyle = ThemeColorStyle.TonalSpot,
    val systemSeed: SystemThemeSeed = SystemThemeSeed.Primary,
    val followSystem: Boolean = true,
    /** 导入并保存的主题方案，按导入先后；最多 [ThemeScheme.MAX_SAVED] 套 */
    val schemes: List<ThemeScheme> = emptyList(),
    /** 正在用的导入方案（[schemes] 里的 id）。只有 [ThemeColorSource.Imported] 时生效；换回其他来源时留着，切回来还在 */
    val schemeId: String? = null,
) {
    /** 当前生效的导入方案；没用导入方案时为 null */
    fun activeScheme(): ThemeScheme? =
        if (source == ThemeColorSource.Imported) schemes.firstOrNull { it.id == schemeId } else null

    fun normalized(): ThemeColors {
        val rgb = if (customRgb in 0..0xFFFFFF) customRgb else ThemeSeed.Blue.rgb
        // 在用的导入方案被删掉、或存档里的 id 对不上时退回预设颜色，不能停在「来源是导入但没有方案」
        return if (source == ThemeColorSource.Imported && activeScheme() == null) {
            copy(customRgb = rgb, source = ThemeColorSource.Preset, schemeId = null)
        } else {
            copy(customRgb = rgb)
        }
    }
}
