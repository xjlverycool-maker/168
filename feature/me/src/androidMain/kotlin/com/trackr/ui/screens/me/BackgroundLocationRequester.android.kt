package com.trackr.ui.screens.me

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

/** 系统静默秒拒（没弹权限页 / 永久拒绝）的判定阈值：短于这个时长就回落打开应用设置页 */
private const val SILENT_DENY_WINDOW_MILLIS = 350L

@Composable
actual fun rememberBackgroundLocationRequester(
    onResult: () -> Unit,
    onSettingsOpenFailed: () -> Unit,
): BackgroundLocationRequester? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
    val context = LocalContext.current
    val currentOnResult by rememberUpdatedState(onResult)
    val currentOnSettingsOpenFailed by rememberUpdatedState(onSettingsOpenFailed)
    var bgLaunchedAt by remember { mutableLongStateOf(0L) }
    var fineLaunchedAt by remember { mutableLongStateOf(0L) }

    /** 静默拒绝时打开应用详情设置页；失败时把手动路径交给页面展示，不吞异常 */
    fun fallbackToSettings() {
        if (!openAppSettings(context)) currentOnSettingsOpenFailed()
    }

    val bgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted && SystemClock.elapsedRealtime() - bgLaunchedAt < SILENT_DENY_WINDOW_MILLIS) {
            fallbackToSettings()
        }
        currentOnResult()
    }

    val fineLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            bgLaunchedAt = SystemClock.elapsedRealtime()
            // 后台定位权限也要先在 Manifest 声明，否则系统只会静默拒绝
            if (isPermissionDeclared(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)) {
                bgLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            } else {
                fallbackToSettings()
                currentOnResult()
            }
        } else {
            if (SystemClock.elapsedRealtime() - fineLaunchedAt < SILENT_DENY_WINDOW_MILLIS) {
                fallbackToSettings()
            }
            currentOnResult()
        }
    }

    return remember(context, bgLauncher, fineLauncher) {
        object : BackgroundLocationRequester {
            override fun request() {
                val declaredFine = isPermissionDeclared(context, Manifest.permission.ACCESS_FINE_LOCATION)
                if (!declaredFine) {
                    fallbackToSettings()
                    currentOnResult()
                    return
                }
                val hasFine = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                if (hasFine) {
                    bgLaunchedAt = SystemClock.elapsedRealtime()
                    if (isPermissionDeclared(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)) {
                        bgLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    } else {
                        fallbackToSettings()
                        currentOnResult()
                    }
                } else {
                    fineLaunchedAt = SystemClock.elapsedRealtime()
                    fineLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                }
            }
        }
    }
}

/** Manifest 未声明的权限系统不会弹窗，只会静默拒绝；发请求前先校验 */
private fun isPermissionDeclared(context: Context, permission: String): Boolean {
    val declared = runCatching {
        @Suppress("DEPRECATION")
        context.packageManager
            .getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions
    }.getOrNull().orEmpty()
    return permission in declared
}

private fun openAppSettings(context: Context): Boolean = runCatching {
    context.startActivity(
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
    true
}.getOrDefault(false)
