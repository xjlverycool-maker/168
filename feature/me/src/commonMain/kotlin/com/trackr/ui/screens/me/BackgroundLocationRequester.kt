package com.trackr.ui.screens.me

import androidx.compose.runtime.Composable

/**
 * 「始终允许定位」申请入口（issue #49）。
 *
 * Android 10+ 单独申请 `ACCESS_BACKGROUND_LOCATION`（先确保有精确定位，再单独发起后台定位；
 * 系统不弹窗时回落打开应用设置页）；Android < 10 与 iOS 返回 null，页面不显示这一行。
 */
interface BackgroundLocationRequester {
    fun request()
}

/**
 * @param onResult 权限结果返回 / 从系统设置页回来时刷新页面状态
 * @param onSettingsOpenFailed 无法打开系统设置页时回调，由页面给出手动路径提示，避免静默无反馈
 */
@Composable
expect fun rememberBackgroundLocationRequester(
    onResult: () -> Unit,
    onSettingsOpenFailed: () -> Unit = {},
): BackgroundLocationRequester?
