package com.trackr.ui.screens.me

internal actual fun citySyncPlatformNote(): String =
    "iOS 后台调度不保证精确执行：系统可能延后或跳过定时同步；" +
        "App 启动或回到前台时会自动检查并补齐到期同步，也可以随时点「立即同步」。"
