package com.trackr.core.model

import kotlinx.serialization.Serializable

/**
 * 一套完整配色里的一项颜色，对应 Material 3 `ColorScheme` 的一个角色。
 *
 * [key] 是导入 / 导出 JSON 里的字段名；[hint] 是导出时写进文件的用途说明，方便直接把文件发给 AI 改色。
 */
enum class ThemeRole(val key: String, val hint: String) {
    Primary("primary", "主色：按钮底色、选中项、进度条"),
    OnPrimary("onPrimary", "主色上的文字 / 图标"),
    PrimaryContainer("primaryContainer", "主色容器：选中卡片、强调区块底色"),
    OnPrimaryContainer("onPrimaryContainer", "主色容器上的文字 / 图标"),
    InversePrimary("inversePrimary", "反色场景里的主色（深色底上的强调）"),
    Secondary("secondary", "辅助色：次要按钮、标签"),
    OnSecondary("onSecondary", "辅助色上的文字 / 图标"),
    SecondaryContainer("secondaryContainer", "辅助色容器：标签、筛选条底色"),
    OnSecondaryContainer("onSecondaryContainer", "辅助色容器上的文字 / 图标"),
    Tertiary("tertiary", "点缀色：角标、补充强调"),
    OnTertiary("onTertiary", "点缀色上的文字 / 图标"),
    TertiaryContainer("tertiaryContainer", "点缀色容器底色"),
    OnTertiaryContainer("onTertiaryContainer", "点缀色容器上的文字 / 图标"),
    Error("error", "错误色：错误文字、删除、警示图标"),
    OnError("onError", "错误色上的文字 / 图标"),
    ErrorContainer("errorContainer", "错误提示框底色"),
    OnErrorContainer("onErrorContainer", "错误提示框上的文字"),
    Background("background", "页面背景色"),
    OnBackground("onBackground", "页面背景上的正文"),
    Surface("surface", "卡片、顶栏、弹窗（提示框）底色"),
    OnSurface("onSurface", "卡片、弹窗上的正文"),
    SurfaceVariant("surfaceVariant", "输入框、次级区块底色"),
    OnSurfaceVariant("onSurfaceVariant", "次要文字、说明文字、未选中图标"),
    SurfaceTint("surfaceTint", "叠在表面上的主色（点击涟漪、抬升着色）"),
    InverseSurface("inverseSurface", "反色表面：Snackbar、提示条底色"),
    InverseOnSurface("inverseOnSurface", "反色表面上的文字"),
    SurfaceBright("surfaceBright", "最亮的表面（浅色模式下的浮层）"),
    SurfaceDim("surfaceDim", "最暗的表面"),
    SurfaceContainer("surfaceContainer", "容器表面：分组区块、底栏"),
    SurfaceContainerHigh("surfaceContainerHigh", "较高的容器：菜单、提示框"),
    SurfaceContainerHighest("surfaceContainerHighest", "最高的容器：悬浮层"),
    SurfaceContainerLow("surfaceContainerLow", "较低的容器：列表卡片"),
    SurfaceContainerLowest("surfaceContainerLowest", "最低的容器"),
    Outline("outline", "描边：按钮边框、输入框边框"),
    OutlineVariant("outlineVariant", "弱描边：分割线、卡片边框"),
    Scrim("scrim", "遮罩：弹窗背后的半透明黑"),
}

/**
 * 导入后保存下来的一套完整配色（[ThemeColorSource.Imported] 用它渲染，页面背景、按钮、文字、提示框都是文件里给的值）。
 *
 * @param id 保存后的唯一标识，导入时新生成
 * @param isDark 这套配色是深色还是浅色；用上它时应用的明暗跟着它走
 * @param colors [ThemeRole.key] -> ARGB；没给的角色渲染时按主色生成补齐
 */
@Serializable
data class ThemeScheme(
    val id: String,
    val name: String,
    val isDark: Boolean,
    val colors: Map<String, Int>,
) {
    companion object {
        /** 最多保存这么多套（一套约 1 KB，存在设置里） */
        const val MAX_SAVED = 12
    }
}
