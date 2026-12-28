package com.trackr.platform.device

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageInfo
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.StatFs
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Display
import androidx.core.content.pm.PackageInfoCompat
import com.hjq.device.compat.SystemPropertyCompat
import com.trackr.core.domain.platform.DeviceInfo
import com.trackr.core.domain.platform.DeviceInfoProvider
import com.trackr.core.domain.platform.DeviceSystemProperty
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.hypot

class AndroidDeviceInfoProvider(context: Context) : DeviceInfoProvider {

    private val appContext: Context = context.applicationContext ?: context

    override suspend fun collect(): DeviceInfo = withContext(Dispatchers.IO) {
        runCatching { collectBlocking() }.getOrElse { DeviceInfo() }
    }

    private fun collectBlocking(): DeviceInfo {
        val compat = runCatching { DeviceCompatCenter.info(appContext) }.getOrNull()
        val resMetrics = runCatching { appContext.resources.displayMetrics }.getOrNull()
        val primaryDisplay = runCatching { getPrimaryDisplay() }.getOrNull()
        val realMetrics = primaryDisplay?.let { display ->
            DisplayMetrics().also {
                @Suppress("DEPRECATION")
                display.getRealMetrics(it)
            }
        }
        val activeMetrics = realMetrics ?: resMetrics
        val memory = runCatching { readMemory() }.getOrNull()
        val storage = runCatching { readStorage() }.getOrNull()
        val appInfo = runCatching { readAppInfo() }.getOrNull()
        val model = Build.MODEL.clean()

        val currentRefreshRate = primaryDisplay?.refreshRate?.takeIf { it.isFinite() && it > 0f }
        val maxRefreshRate = primaryDisplay?.let { readMaxRefreshRate(it) }

        return DeviceInfo(
            marketName = compat?.marketName.clean(),
            brandName = compat?.brandName.clean(),
            model = model,
            manufacturer = Build.MANUFACTURER.clean(),
            device = Build.DEVICE.clean(),
            hardware = Build.HARDWARE.clean(),
            deviceName = runCatching { readDeviceName() }.getOrNull().clean() ?: model,
            osName = compat?.osName.clean(),
            osVersionName = compat?.osVersionName.clean(),
            osBigVersionCode = compat?.osBigVersionCode?.takeIf { it >= 0 },
            androidRelease = Build.VERSION.RELEASE.clean(),
            sdkInt = Build.VERSION.SDK_INT,
            radioVersion = runCatching { readRadioVersion() }.getOrNull().clean(),
            systemProperties = runCatching { readSystemProperties() }.getOrDefault(emptyList()),
            supportedAbis = runCatching { Build.SUPPORTED_ABIS.toList() }
                .getOrDefault(emptyList())
                .filter { it.isNotBlank() },
            cpuCores = runCatching { Runtime.getRuntime().availableProcessors() }.getOrNull()?.takeIf { it > 0 },
            memoryTotalBytes = memory?.first,
            memoryAvailableBytes = memory?.second,
            storageTotalBytes = storage?.first,
            storageAvailableBytes = storage?.second,
            screenWidthPx = activeMetrics?.widthPixels?.takeIf { it > 0 },
            screenHeightPx = activeMetrics?.heightPixels?.takeIf { it > 0 },
            densityDpi = resMetrics?.densityDpi?.takeIf { it > 0 },
            density = resMetrics?.density?.takeIf { it.isFinite() && it > 0f },
            refreshRateHz = currentRefreshRate,
            maxRefreshRateHz = maxRefreshRate,
            screenInches = activeMetrics?.let { runCatching { computeScreenInches(it) }.getOrNull() },
            appVersionName = appInfo?.versionName.clean(),
            appVersionCode = appInfo?.versionCode,
            packageName = appContext.packageName.clean(),
            buildId = Build.ID.clean(),
        )
    }

    private fun getPrimaryDisplay(): Display? {
        val displayManager = appContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        return displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
    }

    private fun readMaxRefreshRate(display: Display): Float? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
        val currentMode = display.mode
        return runCatching {
            display.supportedModes
                .filter { mode ->
                    mode.physicalWidth == currentMode.physicalWidth &&
                            mode.physicalHeight == currentMode.physicalHeight
                }
                .maxOfOrNull { it.refreshRate }
                ?.takeIf { it.isFinite() && it > 0f }
        }.getOrNull()
    }

    private fun readDeviceName(): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
            return Settings.Global.getString(appContext.contentResolver, Settings.Global.DEVICE_NAME)
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun readRadioVersion(): String? = Build.getRadioVersion()

    private fun readSystemProperties(): List<DeviceSystemProperty> =
        SYSTEM_PROPERTY_KEYS.mapNotNull { key ->
            val value = runCatching { SystemPropertyCompat.getSystemPropertyValue(key) }.getOrNull().clean()
            if (value == null) null else DeviceSystemProperty(key, value)
        }

    private fun readMemory(): Pair<Long, Long>? {
        val activityManager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return null
        val info = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(info)
        if (info.totalMem <= 0L) return null
        return info.totalMem to info.availMem.coerceAtLeast(0L)
    }

    private fun readStorage(): Pair<Long, Long>? {
        val stat = StatFs(appContext.filesDir.absolutePath)
        val total = stat.totalBytes
        if (total <= 0L) return null
        return total to stat.availableBytes.coerceAtLeast(0L)
    }

    private fun computeScreenInches(metrics: DisplayMetrics): Float? {
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        if (width <= 0 || height <= 0) return null
        val xdpi = metrics.xdpi
        val ydpi = metrics.ydpi
        val inches = if (xdpi.isFinite() && ydpi.isFinite() && xdpi > 0f && ydpi > 0f) {
            hypot(width.toDouble() / xdpi, height.toDouble() / ydpi)
        } else if (metrics.densityDpi > 0) {
            hypot(width.toDouble(), height.toDouble()) / metrics.densityDpi
        } else {
            return null
        }
        return inches.toFloat().takeIf { it.isFinite() && it > 0f }
    }

    private fun readAppInfo(): AppPackageInfo? {
        val info: PackageInfo = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        return AppPackageInfo(
            versionName = info.versionName,
            versionCode = PackageInfoCompat.getLongVersionCode(info),
        )
    }

    private data class AppPackageInfo(val versionName: String?, val versionCode: Long?)

    private companion object {
        val SYSTEM_PROPERTY_KEYS: List<String> = listOf(
            "ro.build.version.incremental",
            "ro.build.display.id",
            "ro.board.platform",
            "ro.product.cpu.abi",
        )
    }
}

private fun String?.clean(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
