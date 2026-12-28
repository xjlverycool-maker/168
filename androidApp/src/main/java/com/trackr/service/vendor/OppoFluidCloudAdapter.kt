package com.trackr.service.vendor

import android.content.Context
import android.content.Intent
import android.util.Log
import com.trackr.platform.device.DeviceCompatCenter
import com.trackr.platform.device.DeviceOsFamily

/**
 * OPPO 系（ColorOS / realme UI）流体云适配器。
 *
 * 厂商系统识别走 DeviceCompat 的 `DeviceOs`：仅凭品牌是 OPPO / 一加 / 真我并不能说明
 * 当前运行的是 ColorOS（刷原生或其他 ROM 时没有流体云入口）。
 */
object OppoFluidCloudAdapter {

    private const val TAG = "OppoFluidCloud"

    const val ACTION_FLUID_CLOUD_SETTINGS = "oplus.fluid.seeding.settings.main"
    const val ACTION_FLUID_CLOUD_SETTINGS_COMPONENT = "com.oplus.notificationmanager"
    const val ACTION_FLUID_CLOUD_SETTINGS_CLASS =
        "com.oplus.notificationmanager.fluidseedingsettings.activity.FluidSeedingSettingMainActivity"

    private val COLOR_OS_NAMES = setOf("ColorOS", "realmeUI")

    /** 当前设备是否运行 ColorOS / realme UI（经 DeviceCompat 按系统属性识别） */
    fun isColorOs(): Boolean = isColorOs(DeviceCompatCenter.currentOsName())

    internal fun isColorOs(osName: String): Boolean = osName in COLOR_OS_NAMES

    fun isFluidCloudSupported(): Boolean = LiveUpdatePromotion.isPromotionSupported()

    fun canShowFluidCloud(context: Context): Boolean = LiveUpdatePromotion.canPromote(context)

    fun openFluidCloudSettings(context: Context): Boolean {
        val byAction = Intent(ACTION_FLUID_CLOUD_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (startSafely(context, byAction)) return true

        val byComponent = Intent().apply {
            setClassName(
                ACTION_FLUID_CLOUD_SETTINGS_COMPONENT,
                ACTION_FLUID_CLOUD_SETTINGS_CLASS
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (startSafely(context, byComponent)) return true

        return LiveUpdatePromotion.openPromotionSettings(context)
    }

    fun openPromotionSettings(context: Context): Boolean = LiveUpdatePromotion.openPromotionSettings(context)

    private fun startSafely(context: Context, intent: Intent): Boolean {
        return try {
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Cannot start fluid cloud settings", e)
            false
        }
    }
}
