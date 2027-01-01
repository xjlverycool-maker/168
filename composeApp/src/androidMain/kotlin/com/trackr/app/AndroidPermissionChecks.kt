package com.trackr.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat

/**
 * Android 运行时权限的两道实测防线（参考 ROM 权限申请库对「静默拒绝」的归纳）：
 * 1. Manifest 未声明的权限，系统不会弹窗、只会静默拒绝，发请求前先过滤；
 * 2. 部分 ROM 在永久拒绝后，即便权限回调报 granted，实际仍读不到定位，回调后按真实权限状态复查。
 *
 * 纯平台侧工具，不引入第三方库，也不触碰 commonMain。
 */
internal object AndroidPermissionChecks {

    /** 只保留当前安装包在 Manifest 中声明过的权限。 */
    fun filterDeclared(context: Context, permissions: Array<String>): Array<String> {
        val declared = runCatching {
            @Suppress("DEPRECATION")
            context.packageManager
                .getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
                .requestedPermissions
                ?.toSet()
        }.getOrNull().orEmpty()
        return permissions.filter { it in declared }.toTypedArray()
    }

    /** 回调报成功之后再查一次系统真实授权状态，防 MIUI 等 ROM 的「假授予」。 */
    fun isLocationActuallyGranted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** 静默拒绝时打开应用详情设置页；返回是否成功发出跳转，失败时页面要给出手动路径。 */
    fun openAppSettings(context: Context): Boolean = runCatching {
        context.startActivity(
            android.content.Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.fromParts("package", context.packageName, null)
            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        true
    }.getOrDefault(false)
}
