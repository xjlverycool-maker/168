package com.trackr.ui.screens.me

import androidx.compose.runtime.Composable

/** iOS 不提供「关于本机」入口（DeviceInfoProvider 未绑定），这里只满足 expect/actual 编译 */
@Composable
internal actual fun rememberToastLauncher(): (String) -> Unit = { _ -> }
