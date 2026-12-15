package com.trackr.ui.screens.me

/**
 * 当前平台是否提供系统级预测返回手势（Android 14 / API 34 起）。
 *
 * 只有系统支持时「我的 → 交互体验优化」才显示这个开关：iOS 和老 Android 上没有对应的系统动画，
 * 显示一个点不动的开关只会误导人。设置值本身照样存着，用户换机 / 升系统后继续生效。
 */
expect fun predictiveBackGestureSupported(): Boolean
