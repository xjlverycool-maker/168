package com.trackr.ui.screens.me

import com.trackr.core.domain.platform.DeviceInfo
import com.trackr.core.domain.platform.DeviceSystemProperty
import kotlin.math.roundToInt

/** 读取不到 / 为空的字段统一显示这个，不展示 null */
const val DEVICE_INFO_UNKNOWN: String = "未知"

data class DeviceInfoRow(val label: String, val value: String)

data class DeviceInfoSection(val title: String, val rows: List<DeviceInfoRow>)

const val DEVICE_INFO_SECTION_DEVICE: String = "设备信息"
const val DEVICE_INFO_SECTION_SYSTEM: String = "系统"
const val DEVICE_INFO_SECTION_HARDWARE: String = "硬件与存储"
const val DEVICE_INFO_SECTION_SCREEN: String = "屏幕"
const val DEVICE_INFO_SECTION_APP: String = "应用"

private fun String?.orUnknown(): String =
    this?.trim()?.takeIf { it.isNotEmpty() } ?: DEVICE_INFO_UNKNOWN

/** 主卡片标题：优先市场名称，其次型号；都读不到显示「未知」 */
fun DeviceInfo.headerTitle(): String =
    listOf(marketName, model).firstNotNullOfOrNull { it?.trim()?.takeIf(String::isNotEmpty) }
        ?: DEVICE_INFO_UNKNOWN

/**
 * 厂商系统标签，例如「HyperOS 2.0」「MIUI 14」「ColorOS 15」。
 * 厂商系统识别不到时退回「Android <版本>」；连 Android 版本也读不到时为「未知」。
 */
fun DeviceInfo.osBadge(): String {
    val name = osName?.trim().orEmpty()
    val version = osVersionName?.trim().orEmpty()
    if (name.isNotEmpty()) {
        return if (version.isEmpty()) name else "$name $version"
    }
    val android = androidRelease?.trim().orEmpty()
    return if (android.isNotEmpty()) "Android $android" else DEVICE_INFO_UNKNOWN
}

/**
 * 常见配置项里不想把「Android 15（API 35）」拆成两行，但又必须带 API 级别；
 * 任一缺失按实际可得部分展示，都缺显示「未知」。
 */
fun formatAndroidVersion(release: String?, sdkInt: Int?): String {
    val r = release?.trim().orEmpty()
    return when {
        r.isNotEmpty() && sdkInt != null -> "$r（API $sdkInt）"
        r.isNotEmpty() -> r
        sdkInt != null -> "API $sdkInt"
        else -> DEVICE_INFO_UNKNOWN
    }
}

/** 厂商系统大版本号：-1 / null 表示 ROM 没暴露，显示「未知」 */
fun formatOsBigVersion(code: Int?): String =
    if (code == null || code < 0) DEVICE_INFO_UNKNOWN else code.toString()

/**
 * 字节数按 1024 进制格式化（B / KB / MB / GB / TB / PB / EB / ZB / YB），保留一位小数。
 *
 * 取对数定位单位后，四舍五入的结果若顶到 1024.0 就升一级重算，
 * 避免出现「1024.0 KB」这种进位没归一的结果；null / 负数显示「未知」。
 */
fun formatBytes(bytes: Long?): String = ByteSizeFormatter.format(
    bytes = bytes,
    decimals = 1,
    fallbackWhenInvalid = DEVICE_INFO_UNKNOWN,
)

/** 总量 + 可用量，例如「8.0 GB（可用 3.2 GB）」；总量缺失显示「未知」 */
fun formatMemory(totalBytes: Long?, availableBytes: Long?): String {
    if (totalBytes == null || totalBytes <= 0L) return DEVICE_INFO_UNKNOWN
    val total = formatBytes(totalBytes)
    if (availableBytes == null || availableBytes < 0L) return total
    return "$total（可用 ${formatBytes(availableBytes)}）"
}

private fun formatTwoDecimals(value: Float): String {
    val scaled = (value.toDouble() * 100).roundToInt()
    val whole = scaled / 100
    val fraction = (scaled % 100).toString().padStart(2, '0').trimEnd('0')
    return if (fraction.isEmpty()) whole.toString() else "$whole.$fraction"
}

fun formatDensity(densityDpi: Int?, density: Float?): String {
    val dpi = densityDpi?.takeIf { it > 0 }
    val factor = density?.takeIf { it.isFinite() && it > 0f }
    if (dpi == null && factor == null) return DEVICE_INFO_UNKNOWN
    val parts = buildList {
        if (dpi != null) add("$dpi dpi")
        if (factor != null) add("${formatTwoDecimals(factor)}x")
    }
    return parts.joinToString(" / ")
}

fun formatRefreshRate(currentHz: Float?, maxHz: Float? = null): String {
    val validCurrent = currentHz?.takeIf { it.isFinite() && it > 0f } ?: return DEVICE_INFO_UNKNOWN
    val currentText = "${formatTwoDecimals(validCurrent)} Hz"

    val validMax = maxHz?.takeIf { it.isFinite() && it > validCurrent + 0.5f }
    return if (validMax != null) {
        "$currentText（最高 ${formatTwoDecimals(validMax)} Hz）"
    } else {
        currentText
    }
}

fun formatScreenInches(inches: Float?): String {
    if (inches == null || !inches.isFinite() || inches <= 0f) return DEVICE_INFO_UNKNOWN
    val scaled = (inches.toDouble() * 10).roundToInt()
    val whole = scaled / 10
    val fraction = scaled % 10
    return if (fraction == 0) "$whole 英寸" else "$whole.$fraction 英寸"
}


fun formatResolution(widthPx: Int?, heightPx: Int?): String {
    if (widthPx == null || heightPx == null || widthPx <= 0 || heightPx <= 0) return DEVICE_INFO_UNKNOWN
    return "$widthPx × $heightPx px"
}

fun formatCpuCores(cores: Int?): String =
    if (cores == null || cores <= 0) DEVICE_INFO_UNKNOWN else "$cores 核"

fun formatAppVersion(name: String?, code: Long?): String {
    val n = name?.trim().orEmpty()
    return when {
        n.isNotEmpty() && code != null -> "$n（$code）"
        n.isNotEmpty() -> n
        code != null -> code.toString()
        else -> DEVICE_INFO_UNKNOWN
    }
}

private fun formatAbis(abis: List<String>): String {
    val cleaned = abis.map { it.trim() }.filter { it.isNotEmpty() }
    return if (cleaned.isEmpty()) DEVICE_INFO_UNKNOWN else cleaned.joinToString(", ")
}

private fun formatSystemProperties(properties: List<DeviceSystemProperty>): List<DeviceInfoRow> {
    val rows = properties.mapNotNull { prop ->
        val value = prop.value.trim()
        if (value.isEmpty()) null else DeviceInfoRow(prop.name, value)
    }
    return rows.ifEmpty { listOf(DeviceInfoRow("系统属性", DEVICE_INFO_UNKNOWN)) }
}

/** 按「设备信息 / 系统 / 硬件与存储 / 屏幕 / 应用」分组生成页面行；所有缺失值已替换为「未知」 */
fun buildDeviceInfoSections(info: DeviceInfo): List<DeviceInfoSection> {
    val deviceRows = listOf(
        DeviceInfoRow("市场名称", info.marketName.orUnknown()),
        DeviceInfoRow("品牌", info.brandName.orUnknown()),
        DeviceInfoRow("型号", info.model.orUnknown()),
        DeviceInfoRow("制造商", info.manufacturer.orUnknown()),
        DeviceInfoRow("设备代号", info.device.orUnknown()),
        DeviceInfoRow("硬件平台", info.hardware.orUnknown()),
        DeviceInfoRow("设备名称", info.deviceName.orUnknown()),
    )

    val systemRows = listOf(
        DeviceInfoRow("厂商系统", info.osName.orUnknown()),
        DeviceInfoRow("厂商系统版本", info.osVersionName.orUnknown()),
        DeviceInfoRow("系统大版本号", formatOsBigVersion(info.osBigVersionCode)),
        DeviceInfoRow("Android 版本", formatAndroidVersion(info.androidRelease, info.sdkInt)),
        DeviceInfoRow("基带版本", info.radioVersion.orUnknown()),
    ) + formatSystemProperties(info.systemProperties)

    val hardwareRows = listOf(
        DeviceInfoRow("CPU 架构", formatAbis(info.supportedAbis)),
        DeviceInfoRow("CPU 核心数", formatCpuCores(info.cpuCores)),
        DeviceInfoRow("运行内存", formatMemory(info.memoryTotalBytes, info.memoryAvailableBytes)),
        DeviceInfoRow("存储空间", formatMemory(info.storageTotalBytes, info.storageAvailableBytes)),
    )

    val screenRows = listOf(
        DeviceInfoRow("分辨率", formatResolution(info.screenWidthPx, info.screenHeightPx)),
        DeviceInfoRow("密度", formatDensity(info.densityDpi, info.density)),
        DeviceInfoRow("刷新率", formatRefreshRate(info.refreshRateHz, info.maxRefreshRateHz)),
        DeviceInfoRow("屏幕尺寸", formatScreenInches(info.screenInches)),
    )


    val appRows = listOf(
        DeviceInfoRow("版本号", formatAppVersion(info.appVersionName, info.appVersionCode)),
        DeviceInfoRow("应用包名", info.packageName.orUnknown()),
        DeviceInfoRow("编译版本号", info.buildId.orUnknown()),
    )

    return listOf(
        DeviceInfoSection(DEVICE_INFO_SECTION_DEVICE, deviceRows),
        DeviceInfoSection(DEVICE_INFO_SECTION_SYSTEM, systemRows),
        DeviceInfoSection(DEVICE_INFO_SECTION_HARDWARE, hardwareRows),
        DeviceInfoSection(DEVICE_INFO_SECTION_SCREEN, screenRows),
        DeviceInfoSection(DEVICE_INFO_SECTION_APP, appRows),
    )
}

/** 「复制信息」写入剪贴板的完整文本：按分组排列，每行「名称：值」，缺省值为「未知」 */
fun formatDeviceInfoText(info: DeviceInfo): String =
    buildDeviceInfoSections(info).joinToString("\n\n") { section ->
        buildString {
            append("【").append(section.title).append("】")
            section.rows.forEach { row ->
                append('\n').append(row.label).append('：').append(row.value)
            }
        }
    }
