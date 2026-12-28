package com.trackr.ui.screens.me

import androidx.compose.runtime.Composable

/**
 * 平台级短提示：Android 用系统 Toast（复制信息后的反馈），iOS 返回空实现。
 * 页面本身只用 commonMain 的 Composable，Toast 经 expect/actual 下沉到各平台。
 */
@Composable
internal expect fun rememberToastLauncher(): (String) -> Unit
