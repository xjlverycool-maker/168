package com.trackr.ui.screens.me

import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * 通用文件与存储大小格式化工具（纯 Kotlin，跨平台 commonMain 可用）。
 *
 * 完整覆盖 PluploadUtil.renderSize 的 1024 进制换底对数算法，同时修复以下原版缺陷：
 * 1. 修复传入 `0` 时 `ln(0) = -Infinity` 导致的数组越界与 `NaN` 异常；
 * 2. 增加四舍五入进位归一化（例如 `1023.999 KB` 进位为 `1024.00 KB` 时自动升为 `1.00 MB`）；
 * 3. 支持自由配置小数位数、单位风格（`B` 或 `Bytes`）以及空值/负数兜底文本。
 */
object ByteSizeFormatter {

    /** 标准 IEC/二进制简写单位（适用于移动端硬件/存储展示） */
    val SHORT_UNITS: List<String> = listOf("B", "KB", "MB", "GB", "TB", "PB", "EB", "ZB", "YB")

    /** Plupload 风格单位（首项为 Bytes，其余与简写一致） */
    val PLUPLOAD_UNITS: List<String> = listOf("Bytes", "KB", "MB", "GB", "TB", "PB", "EB", "ZB", "YB")

    /**
     * 格式化字节数为人类可读字符串
     *
     * @param bytes 字节数，支持 [Long] / [Double] 等数值类型，传 `null` 或负数触发兜底逻辑
     * @param decimals 保留小数位数（默认 2 位，与 PluploadUtil `toFixed(2)` 一致；传 1 则与 DeviceInfo 展示一致）
     * @param trimTrailingZeros 是否去除小数末尾多余的 `0`（例如 `8.00 GB` -> `8 GB`，默认 `false` 保持固定精度）
     * @param units 单位列表，默认使用 [SHORT_UNITS]
     * @param fallbackWhenInvalid 当输入为 `null`、负数或非有限数时的默认返回值
     */
    fun format(
        bytes: Number?,
        decimals: Int = 2,
        trimTrailingZeros: Boolean = false,
        units: List<String> = SHORT_UNITS,
        fallbackWhenInvalid: String = "未知",
    ): String {
        require(decimals in 0..6) { "小数位数必须在 0..6 之间，当前为: $decimals" }
        require(units.isNotEmpty()) { "单位列表不能为空" }

        val rawValue = bytes?.toDouble()
        if (rawValue == null || !rawValue.isFinite() || rawValue < 0.0) {
            return fallbackWhenInvalid
        }

        // 处理 0 字节边界（规避 ln(0.0) = -Infinity）
        if (rawValue == 0.0) {
            return "0 ${units.first()}"
        }

        // 1. 换底公式计算 1024 的幂次索引：log_1024(value) = ln(value) / ln(1024)
        var unitIndex = floor(ln(rawValue) / LN_1024)
            .toInt()
            .coerceIn(0, units.lastIndex)

        // 2. 放大 10^decimals 倍后四舍五入，避免浮点精度误差
        val scale = 10.0.pow(decimals).roundToLong()
        var scaledValue = (rawValue / 1024.0.pow(unitIndex) * scale).roundToLong()

        // 3. 进位归一化：若四舍五入后顶到 1024（如 1024.00 KB），自动向更高单位进位
        val carryThreshold = 1024L * scale
        while (scaledValue >= carryThreshold && unitIndex < units.lastIndex) {
            unitIndex++
            scaledValue = (rawValue / 1024.0.pow(unitIndex) * scale).roundToLong()
        }

        // 4. 格式化数字部分（最小单位且无小数时直接输出整数，其余按指定精度输出）
        val formattedNumber = if (unitIndex == 0 && scaledValue % scale == 0L) {
            (scaledValue / scale).toString()
        } else {
            formatScaledLong(scaledValue, decimals, scale, trimTrailingZeros)
        }

        return "$formattedNumber ${units[unitIndex]}"
    }

    /**
     * 1:1 对标 `PluploadUtil.renderSize(value)` 的快捷方法：
     * 支持任意字符串或数字入参；无效输入统一返回 `"0 Bytes"`，默认保留 2 位小数。
     */
    fun renderPluploadSize(value: Any?): String {
        val numeric = when (value) {
            null -> null
            is Number -> value.toDouble()
            is String -> value.trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()
            else -> null
        }
        return format(
            bytes = numeric,
            decimals = 2,
            trimTrailingZeros = false,
            units = PLUPLOAD_UNITS,
            fallbackWhenInvalid = "0 Bytes",
        )
    }

    private fun formatScaledLong(
        scaled: Long,
        decimals: Int,
        scale: Long,
        trimTrailingZeros: Boolean,
    ): String {
        if (decimals == 0) return scaled.toString()
        val whole = scaled / scale
        var fraction = (scaled % scale).toString().padStart(decimals, '0')
        if (trimTrailingZeros) {
            fraction = fraction.trimEnd('0')
        }
        return if (fraction.isEmpty()) whole.toString() else "$whole.$fraction"
    }

    private val LN_1024: Double = ln(1024.0)
}
