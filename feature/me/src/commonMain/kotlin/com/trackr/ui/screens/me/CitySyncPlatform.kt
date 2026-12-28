package com.trackr.ui.screens.me

/**
 * 当前平台的后台同步调度说明（显示在「城市数据更新」页）：
 * Android 由 WorkManager 唯一周期任务调度；iOS 没有稳定的周期后台任务能力，靠系统后台刷新与前台到期补齐，
 * 必须在界面上明确说明不保证精确执行。
 */
internal expect fun citySyncPlatformNote(): String
