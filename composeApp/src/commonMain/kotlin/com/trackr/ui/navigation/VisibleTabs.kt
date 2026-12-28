package com.trackr.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import com.trackr.core.data.repository.AmapKeyRepository
import com.trackr.core.navigation.Navigator
import com.trackr.core.navigation.ScreenKey
import com.trackr.core.navigation.TopLevel

/**
 * 底栏要显示的页签：路线规划常显，不再按高德 Key 隐藏——
 * 没有高德 Key 时仍可用站名提示（本地站点搜索）+ 本地直达线路规划，只是不画地图。
 * 高德隐私说明只在真的配置了高德 Key 时由 `TrackrRoot` 弹。
 *
 * 保留 [amapKeys] 参数以兼容调用方 / 测试；页签集合变了仍交给 [Navigator.onTabsChanged]。
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun rememberVisibleTabs(amapKeys: AmapKeyRepository, navigator: Navigator): List<ScreenKey> {
    val tabs = remember { TopLevel.visibleTabs() }
    LaunchedEffect(navigator, tabs) {
        navigator.onTabsChanged(tabs.toSet())
    }
    return tabs
}
