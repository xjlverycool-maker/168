package com.trackr.ui.screens.me

internal actual fun citySyncPlatformNote(): String =
    "Android 后台定时同步由系统 WorkManager 调度（系统最小周期 15 分钟），省电或休眠策略可能让它延后；" +
        "每次启动 App 或回到前台时会自动检查并补齐到期同步。"
