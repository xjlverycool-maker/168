package com.trackr.ui.screens.me

import com.trackr.core.model.ThemeScheme
import com.trackr.core.model.ThemeSchemeCodec
import com.trackr.feature.me.resources.Res
import org.jetbrains.compose.resources.ExperimentalResourceApi

/** 随 App 打包的 aShellYou 主题（composeResources/files/themes，已内置不影响用户目录） */
private data class BuiltInTheme(val key: String, val resourcePath: String)

private val BUILT_IN_THEMES = listOf(
    BuiltInTheme("day", "files/themes/day.ashellyoucolorscheme"),
    BuiltInTheme("night", "files/themes/night.ashellyoucolorscheme"),
    BuiltInTheme("Soft_Lavender_Rest", "files/themes/Soft_Lavender_Rest.ashellyoucolorscheme"),
    BuiltInTheme("Soft_Lilac_Mist", "files/themes/Soft_Lilac_Mist.ashellyoucolorscheme"),
    BuiltInTheme("Lavender_Dream", "files/themes/Lavender_Dream.ashellyoucolorscheme"),
    BuiltInTheme("Citrus_Fruit_Salad", "files/themes/Citrus_Fruit_Salad.ashellyoucolorscheme"),
    BuiltInTheme("Forest_Terminal", "files/themes/Forest_Terminal.ashellyoucolorscheme"),
    BuiltInTheme("Crimson_Abyss", "files/themes/Crimson_Abyss.ashellyoucolorscheme"),
)

/**
 * 解析全部内置主题。单套解析失败只跳过它，不影响其他；
 * id 用资源名固定下来，界面上「保存过 / 使用中」的判定不会随保存次数变化。
 */
@OptIn(ExperimentalResourceApi::class)
internal suspend fun loadBuiltInThemes(): List<ThemeScheme> = BUILT_IN_THEMES.mapNotNull { theme ->
    runCatching {
        val text = Res.readBytes(theme.resourcePath).decodeToString()
        ThemeSchemeCodec.parse(text).getOrThrow().copy(id = "builtin-${theme.key}")
    }.getOrNull()
}
