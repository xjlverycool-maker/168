package com.trackr.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.trackr.core.model.ThemeColorStyle
import com.trackr.core.model.ThemeRole
import com.trackr.core.model.ThemeScheme

/** 导入方案的实际配色：文件里给的角色原样用，没给的按主色生成补齐（角色名和 Material 3 `ColorScheme` 一一对应）。 */
fun ThemeScheme.toColorScheme(): ColorScheme {
    val base = generatedThemeColorScheme(Color(colors[ThemeRole.Primary.key] ?: 0xFF7952B8.toInt()), ThemeColorStyle.TonalSpot, isDark)
    fun of(role: ThemeRole): Color? = colors[role.key]?.let { Color(it) }
    return base.copy(
        primary = of(ThemeRole.Primary) ?: base.primary,
        onPrimary = of(ThemeRole.OnPrimary) ?: base.onPrimary,
        primaryContainer = of(ThemeRole.PrimaryContainer) ?: base.primaryContainer,
        onPrimaryContainer = of(ThemeRole.OnPrimaryContainer) ?: base.onPrimaryContainer,
        inversePrimary = of(ThemeRole.InversePrimary) ?: base.inversePrimary,
        secondary = of(ThemeRole.Secondary) ?: base.secondary,
        onSecondary = of(ThemeRole.OnSecondary) ?: base.onSecondary,
        secondaryContainer = of(ThemeRole.SecondaryContainer) ?: base.secondaryContainer,
        onSecondaryContainer = of(ThemeRole.OnSecondaryContainer) ?: base.onSecondaryContainer,
        tertiary = of(ThemeRole.Tertiary) ?: base.tertiary,
        onTertiary = of(ThemeRole.OnTertiary) ?: base.onTertiary,
        tertiaryContainer = of(ThemeRole.TertiaryContainer) ?: base.tertiaryContainer,
        onTertiaryContainer = of(ThemeRole.OnTertiaryContainer) ?: base.onTertiaryContainer,
        error = of(ThemeRole.Error) ?: base.error,
        onError = of(ThemeRole.OnError) ?: base.onError,
        errorContainer = of(ThemeRole.ErrorContainer) ?: base.errorContainer,
        onErrorContainer = of(ThemeRole.OnErrorContainer) ?: base.onErrorContainer,
        background = of(ThemeRole.Background) ?: base.background,
        onBackground = of(ThemeRole.OnBackground) ?: base.onBackground,
        surface = of(ThemeRole.Surface) ?: base.surface,
        onSurface = of(ThemeRole.OnSurface) ?: base.onSurface,
        surfaceVariant = of(ThemeRole.SurfaceVariant) ?: base.surfaceVariant,
        onSurfaceVariant = of(ThemeRole.OnSurfaceVariant) ?: base.onSurfaceVariant,
        surfaceTint = of(ThemeRole.SurfaceTint) ?: base.surfaceTint,
        inverseSurface = of(ThemeRole.InverseSurface) ?: base.inverseSurface,
        inverseOnSurface = of(ThemeRole.InverseOnSurface) ?: base.inverseOnSurface,
        surfaceBright = of(ThemeRole.SurfaceBright) ?: base.surfaceBright,
        surfaceDim = of(ThemeRole.SurfaceDim) ?: base.surfaceDim,
        surfaceContainer = of(ThemeRole.SurfaceContainer) ?: base.surfaceContainer,
        surfaceContainerHigh = of(ThemeRole.SurfaceContainerHigh) ?: base.surfaceContainerHigh,
        surfaceContainerHighest = of(ThemeRole.SurfaceContainerHighest) ?: base.surfaceContainerHighest,
        surfaceContainerLow = of(ThemeRole.SurfaceContainerLow) ?: base.surfaceContainerLow,
        surfaceContainerLowest = of(ThemeRole.SurfaceContainerLowest) ?: base.surfaceContainerLowest,
        outline = of(ThemeRole.Outline) ?: base.outline,
        outlineVariant = of(ThemeRole.OutlineVariant) ?: base.outlineVariant,
        scrim = of(ThemeRole.Scrim) ?: base.scrim,
    )
}

/** 导出用：把当前生效的 ColorScheme 拆成 [ThemeRole.key] -> ARGB。 */
fun ColorScheme.toThemeRoleColors(): Map<String, Int> = mapOf(
    ThemeRole.Primary.key to primary.toArgb(),
    ThemeRole.OnPrimary.key to onPrimary.toArgb(),
    ThemeRole.PrimaryContainer.key to primaryContainer.toArgb(),
    ThemeRole.OnPrimaryContainer.key to onPrimaryContainer.toArgb(),
    ThemeRole.InversePrimary.key to inversePrimary.toArgb(),
    ThemeRole.Secondary.key to secondary.toArgb(),
    ThemeRole.OnSecondary.key to onSecondary.toArgb(),
    ThemeRole.SecondaryContainer.key to secondaryContainer.toArgb(),
    ThemeRole.OnSecondaryContainer.key to onSecondaryContainer.toArgb(),
    ThemeRole.Tertiary.key to tertiary.toArgb(),
    ThemeRole.OnTertiary.key to onTertiary.toArgb(),
    ThemeRole.TertiaryContainer.key to tertiaryContainer.toArgb(),
    ThemeRole.OnTertiaryContainer.key to onTertiaryContainer.toArgb(),
    ThemeRole.Error.key to error.toArgb(),
    ThemeRole.OnError.key to onError.toArgb(),
    ThemeRole.ErrorContainer.key to errorContainer.toArgb(),
    ThemeRole.OnErrorContainer.key to onErrorContainer.toArgb(),
    ThemeRole.Background.key to background.toArgb(),
    ThemeRole.OnBackground.key to onBackground.toArgb(),
    ThemeRole.Surface.key to surface.toArgb(),
    ThemeRole.OnSurface.key to onSurface.toArgb(),
    ThemeRole.SurfaceVariant.key to surfaceVariant.toArgb(),
    ThemeRole.OnSurfaceVariant.key to onSurfaceVariant.toArgb(),
    ThemeRole.SurfaceTint.key to surfaceTint.toArgb(),
    ThemeRole.InverseSurface.key to inverseSurface.toArgb(),
    ThemeRole.InverseOnSurface.key to inverseOnSurface.toArgb(),
    ThemeRole.SurfaceBright.key to surfaceBright.toArgb(),
    ThemeRole.SurfaceDim.key to surfaceDim.toArgb(),
    ThemeRole.SurfaceContainer.key to surfaceContainer.toArgb(),
    ThemeRole.SurfaceContainerHigh.key to surfaceContainerHigh.toArgb(),
    ThemeRole.SurfaceContainerHighest.key to surfaceContainerHighest.toArgb(),
    ThemeRole.SurfaceContainerLow.key to surfaceContainerLow.toArgb(),
    ThemeRole.SurfaceContainerLowest.key to surfaceContainerLowest.toArgb(),
    ThemeRole.Outline.key to outline.toArgb(),
    ThemeRole.OutlineVariant.key to outlineVariant.toArgb(),
    ThemeRole.Scrim.key to scrim.toArgb(),
)
