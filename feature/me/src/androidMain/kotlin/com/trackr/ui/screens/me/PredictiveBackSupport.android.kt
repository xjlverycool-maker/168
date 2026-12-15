package com.trackr.ui.screens.me

import android.os.Build

actual fun predictiveBackGestureSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
