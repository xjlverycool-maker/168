package com.trackr.core.domain.platform

/** 一项系统属性（名称 → 值），如 `ro.build.version.incremental`。 */
data class DeviceSystemProperty(val name: String, val value: String)

/**
 * 本机信息快照（「关于本机」页用）。
 *
 * 所有字段都允许缺失（null / 空集合）：读取失败或系统未暴露的字段由页面统一显示「未知」，
 * 不抛异常、不展示 null。厂商系统相关字段与 Android 的 `Build.*` 解耦，便于测试与平台替换。
 */
data class DeviceInfo(
    // 设备信息
    val marketName: String? = null,
    val brandName: String? = null,
    val model: String? = null,
    val manufacturer: String? = null,
    val device: String? = null,
    val hardware: String? = null,
    val deviceName: String? = null,
    // 系统
    val osName: String? = null,
    val osVersionName: String? = null,
    /** 厂商系统大版本号；-1 / 缺失表示未知 */
    val osBigVersionCode: Int? = null,
    val androidRelease: String? = null,
    val sdkInt: Int? = null,
    val radioVersion: String? = null,
    val systemProperties: List<DeviceSystemProperty> = emptyList(),
    // 硬件与存储
    val supportedAbis: List<String> = emptyList(),
    val cpuCores: Int? = null,
    val memoryTotalBytes: Long? = null,
    val memoryAvailableBytes: Long? = null,
    val storageTotalBytes: Long? = null,
    val storageAvailableBytes: Long? = null,
// 屏幕
    val screenWidthPx: Int? = null,
    val screenHeightPx: Int? = null,
    val densityDpi: Int? = null,
    val density: Float? = null,
    val refreshRateHz: Float? = null,
    /** 硬件支持的最大刷新率（Hz）；缺失或与当前刷新率一致时界面仅展示当前值 */
    val maxRefreshRateHz: Float? = null,
    val screenInches: Float? = null,
    // 应用
    val appVersionName: String? = null,
    val appVersionCode: Long? = null,
    val packageName: String? = null,
    val buildId: String? = null,
)

/**
 * 本机信息采集能力：Android 由 `:androidApp` 的 `AndroidDeviceInfoProvider`
 * （DeviceCompat + 系统 API）实现；iOS 不绑定，页面入口不显示。
 *
 * 实现须自行处理异常与线程切换（挂起函数，可在后台调度器采集）。
 */
interface DeviceInfoProvider {
    suspend fun collect(): DeviceInfo
}
