package com.trackr.platform.device

import android.content.Context
import com.hjq.device.compat.DeviceBrand
import com.hjq.device.compat.DeviceMarketName
import com.hjq.device.compat.DeviceOs

/**
 * 厂商定制系统的统一分类（依据 DeviceCompat 的 [DeviceOs.getOsName] 返回值）。
 * 只用于能力判断与兼容适配，界面上不按厂商换称呼。
 */
enum class DeviceOsFamily(val displayName: String) {
    XIAOMI("小米（HyperOS / MIUI）"),
    OPPO("OPPO 系（ColorOS / realme UI）"),
    VIVO("vivo（OriginOS / FuntouchOS）"),
    HONOR("荣耀（MagicOS）"),
    HUAWEI("华为（HarmonyOS / EMUI）"),
    SAMSUNG("三星（OneUI）"),
    MEIZU("魅族（Flyme）"),
    OTHER("其他 / 原生 Android");

    companion object {
        /** 把 DeviceCompat 的 OS 名称映射到家族；空串或未知系统归为 [OTHER] */
        fun fromOsName(osName: String): DeviceOsFamily = when (osName) {
            "HyperOS", "MIUI" -> XIAOMI
            "ColorOS", "realmeUI", "OxygenOS" -> OPPO
            "OriginOS", "FuntouchOS" -> VIVO
            "MagicOS" -> HONOR
            "HarmonyOS", "HarmonyOS NEXT AndroidCompatible", "EMUI" -> HUAWEI
            "OneUI" -> SAMSUNG
            "Flyme" -> MEIZU
            else -> OTHER
        }
    }
}

/**
 * 设备兼容信息快照：品牌、厂商系统名称/版本、大版本号、市场名称。
 * 各字段都可能为空（ROM 未暴露对应系统属性），调用方按「未知」降级。
 */
data class DeviceCompatInfo(
    val brandName: String = "",
    val osName: String = "",
    val osVersionName: String = "",
    val osBigVersionCode: Int = -1,
    val marketName: String = "",
) {
    val osFamily: DeviceOsFamily get() = DeviceOsFamily.fromOsName(osName)
    val hasKnownOs: Boolean get() = osName.isNotBlank()
}

/**
 * DeviceCompat（https://github.com/getActivity/DeviceCompat）的统一入口。
 *
 * 以往厂商适配直接用 `Build.BRAND` / `Build.MANUFACTURER` 猜系统，机型品牌与实际运行的 ROM
 * 不一定一致（小米手机刷原生 Android、海外品牌刷 HyperOS 等都会误判）。DeviceCompat 按系统属性
 * 识别真实厂商系统及版本；这里再统一缓存一次，避免重复读取。
 *
 * 注意：`DeviceOs` 首次静态初始化会读取多条系统属性，在反射受限的 ROM 上会退回执行 `getprop`，
 * 可能耗时，所以 [TrackrApp] 在启动时的 IO 协程调用 [warmUp] 预热；业务侧首次调用若缓存尚未就绪
 * 只会计算一次。
 */
object DeviceCompatCenter {
    private data class OsSnapshot(
        val brandName: String,
        val osName: String,
        val osVersionName: String,
        val osBigVersionCode: Int,
    )

    @Volatile
    private var cachedOs: OsSnapshot? = null

    @Volatile
    private var cachedMarketName: String? = null

    /** 预热设备兼容信息（应放在后台 IO 线程调用） */
    fun warmUp(context: Context) {
        info(context)
    }

    /** 完整设备兼容信息；同一进程内只真正读取一次 */
    fun info(context: Context): DeviceCompatInfo {
        val os = osSnapshot()
        val appContext = context.applicationContext ?: context
        return DeviceCompatInfo(
            brandName = os.brandName,
            osName = os.osName,
            osVersionName = os.osVersionName,
            osBigVersionCode = os.osBigVersionCode,
            marketName = marketName(appContext),
        )
    }

    /** 当前厂商系统名称（如 HyperOS / MIUI / ColorOS），未识别时为空串 */
    fun currentOsName(): String = osSnapshot().osName

    /** 当前厂商系统家族 */
    fun currentFamily(): DeviceOsFamily = DeviceOsFamily.fromOsName(currentOsName())

    /** 设备市场名称（如 Xiaomi Pad 5）；依赖 Context，因此只在需要展示/诊断时读取 */
    @Synchronized
    fun marketName(context: Context): String {
        cachedMarketName?.let { return it }
        val appContext = context.applicationContext ?: context
        val read = runCatching { DeviceMarketName.getMarketName(appContext) }.getOrDefault("")
        cachedMarketName = read
        return read
    }

    /** 仅供测试清理缓存；`DeviceOs` 自身的静态结果由进程生命周期决定 */
    internal fun resetForTests() {
        cachedOs = null
        cachedMarketName = null
    }

    @Synchronized
    private fun osSnapshot(): OsSnapshot {
        cachedOs?.let { return it }
        val read = runCatching {
            OsSnapshot(
                brandName = DeviceBrand.getBrandName(),
                osName = DeviceOs.getOsName(),
                osVersionName = DeviceOs.getOsVersionName(),
                osBigVersionCode = DeviceOs.getOsBigVersionCode(),
            )
        }.getOrElse {
            // 任何异常（隐藏 API 限制、ROM 裁剪属性等）都按「未知系统」降级，不能让通知/设置页崩
            OsSnapshot("", "", "", -1)
        }
        cachedOs = read
        return read
    }
}
