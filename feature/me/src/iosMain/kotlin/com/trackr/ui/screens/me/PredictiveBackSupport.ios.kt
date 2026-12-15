package com.trackr.ui.screens.me

/** iOS 用系统自带的交互式 pop 手势，没有 Android 的预测返回开关，设置页不显示这一行 */
actual fun predictiveBackGestureSupported(): Boolean = false
