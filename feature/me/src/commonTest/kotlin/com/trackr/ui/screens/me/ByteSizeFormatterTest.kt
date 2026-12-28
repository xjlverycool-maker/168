package com.trackr.ui.screens.me

import kotlin.test.Test
import kotlin.test.assertEquals

class ByteSizeFormatterTest {

    @Test
    fun format_handlesZeroNegativeNullAndNonFinite() {
        assertEquals("0 B", ByteSizeFormatter.format(0))
        assertEquals("0 B", ByteSizeFormatter.format(0.0))
        assertEquals("未知", ByteSizeFormatter.format(null))
        assertEquals("未知", ByteSizeFormatter.format(-1))
        assertEquals("未知", ByteSizeFormatter.format(Double.NaN))
        assertEquals("未知", ByteSizeFormatter.format(Double.POSITIVE_INFINITY))
        assertEquals("0 Bytes", ByteSizeFormatter.format(null, units = ByteSizeFormatter.PLUPLOAD_UNITS, fallbackWhenInvalid = "0 Bytes"))
        assertEquals("0 Bytes", ByteSizeFormatter.format(0, units = ByteSizeFormatter.PLUPLOAD_UNITS))
    }

    @Test
    fun format_rollsOverWhenRoundingReachesNextUnit() {
        assertEquals("1023 B", ByteSizeFormatter.format(1023, decimals = 2))
        assertEquals("1.00 KB", ByteSizeFormatter.format(1024, decimals = 2))
        assertEquals("1.00 MB", ByteSizeFormatter.format(1024L * 1024L - 1L, decimals = 2))
        assertEquals("1.00 GB", ByteSizeFormatter.format(1024L * 1024L * 1024L - 1L, decimals = 2))
        assertEquals("1.0 MB", ByteSizeFormatter.format(1024L * 1024L - 1L, decimals = 1))
    }

    @Test
    fun format_supportsLargeUnitsUpToYBAndCustomDecimals() {
        assertEquals("1.0 KB", ByteSizeFormatter.format(1024, decimals = 1))
        assertEquals("1.5 KB", ByteSizeFormatter.format(1536, decimals = 1))
        assertEquals("2 KB", ByteSizeFormatter.format(1536, decimals = 0))
        assertEquals("1.0 PB", formatBytes(1L shl 50))
        assertEquals("1.0 EB", formatBytes(1L shl 60))
        assertEquals("1.50 MB", ByteSizeFormatter.format(1572864, decimals = 2))
        assertEquals("1.5 MB", ByteSizeFormatter.format(1572864, decimals = 2, trimTrailingZeros = true))
        assertEquals("8 GB", ByteSizeFormatter.format(8L * 1024 * 1024 * 1024, decimals = 2, trimTrailingZeros = true))
    }

    @Test
    fun renderPluploadSize_matchesAndFixesJsBehavior() {
        assertEquals("0 Bytes", ByteSizeFormatter.renderPluploadSize(null))
        assertEquals("0 Bytes", ByteSizeFormatter.renderPluploadSize(""))
        assertEquals("0 Bytes", ByteSizeFormatter.renderPluploadSize("abc"))
        assertEquals("0 Bytes", ByteSizeFormatter.renderPluploadSize("0"))
        assertEquals("0 Bytes", ByteSizeFormatter.renderPluploadSize(-10))
        assertEquals("0 Bytes", ByteSizeFormatter.renderPluploadSize(Double.NaN))
        assertEquals("512 Bytes", ByteSizeFormatter.renderPluploadSize("512"))
        assertEquals("1.50 KB", ByteSizeFormatter.renderPluploadSize("1536"))
        assertEquals("1.00 MB", ByteSizeFormatter.renderPluploadSize(1024L * 1024L))
        // 原版 PluploadUtil 在 1024*1024-1 时会输出 1024.00KB，这里应进位为 1.00 MB
        assertEquals("1.00 MB", ByteSizeFormatter.renderPluploadSize(1024L * 1024L - 1L))
        assertEquals("1.00 GB", ByteSizeFormatter.renderPluploadSize(1024L * 1024L * 1024L))
    }
}
