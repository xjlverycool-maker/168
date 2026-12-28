package com.trackr.core.navigation

import androidx.navigation3.runtime.NavKey

/**
 * 顶层页签（每个页签一条返回栈），4 个：公交、路线、发现、我的。
 * 路线页不再依赖高德 Key 才显示：没有 Key 时用站名提示 + 本地直达线路规划兜底（只是不画地图）。
 * 发现始终可见（定位城市不支持时在页内降级，不灰置底栏）。
 * Key 沿用旧名（[ScreenKey.Home] / [ScreenKey.RoutePlan] / [ScreenKey.More]），底栏文字在 `:composeApp` 的 `TrackrRoot` 里。
 * 「收藏」不是页签：编辑收藏是首页栈的子页（[ScreenKey.FavoritesEdit]）；[ScreenKey.FavoritesGroup] 的页面已删，只剩 Key。
 */
object TopLevel {
    /** 起始页签：非起始页签在根页按返回回到这里；它的根页再按返回就退出（exit-through-home）。 */
    val start: ScreenKey = ScreenKey.Home

    /** 底栏顺序。 */
    val tabs: List<ScreenKey> = listOf(
        ScreenKey.Home,
        ScreenKey.RoutePlan,
        ScreenKey.Discover,
        ScreenKey.More,
    )

    fun isTopLevel(key: NavKey?): Boolean = key != null && key in tabs

    /** 底栏实际显示的页签：全部顶层页签常显（顺序同 [tabs]）。 */
    fun visibleTabs(): List<ScreenKey> = tabs
}
