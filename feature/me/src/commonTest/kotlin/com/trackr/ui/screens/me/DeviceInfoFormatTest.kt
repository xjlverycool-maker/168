package com.trackr.ui.screens.me

import com.trackr.core.domain.platform.DeviceInfo
import com.trackr.core.domain.platform.DeviceSystemProperty
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DeviceInfoFormatTest {

    private val full = DeviceInfo(
        marketName = "Xiaomi 15",
        brandName = "Xiaomi",
        model = "24129PN74C",
        manufacturer = "Xiaomi",
        device = "dada",
        hardware = "qcom",
        deviceName = "我的小米 15",
        osName = "HyperOS",
        osVersionName = "2.0",
        osBigVersionCode = 2,
        androidRelease = "15",
        sdkInt = 35,
        radioVersion = "MPSS.DE.3.1",
        systemProperties = listOf(
            DeviceSystemProperty("ro.build.version.incremental", "OS2.0.5.0.VOCCNXM"),
            DeviceSystemProperty("ro.board.platform", "sun"),
            DeviceSystemProperty("ro.unknown.blank", "  "),
        ),
        supportedAbis = listOf("arm64-v8a", "armeabi-v7a"),
        cpuCores = 8,
        memoryTotalBytes = 16L * 1024 * 1024 * 1024,
        memoryAvailableBytes = 6L * 1024 * 1024 * 1024,
        storageTotalBytes = 256L * 1024 * 1024 * 1024,
        storageAvailableBytes = 120L * 1024 * 1024 * 1024,
        screenWidthPx = 1260,
        screenHeightPx = 2800,
        densityDpi = 480,
        density = 3f,
        refreshRateHz = 120f,
        screenInches = 6.4f,
        appVersionName = "1.2.3",
        appVersionCode = 10203L,
        packageName = "com.github.u5151561.trackr.debug",
        buildId = "AQ3A.240901.001",
    )

    @Test
    fun headerAndBadge_preferMarketNameAndVendorOs() {
        assertEquals("Xiaomi 15", full.headerTitle())
        assertEquals("HyperOS 2.0", full.osBadge())

        // 市场名称缺失回退型号
        assertEquals("24129PN74C", full.copy(marketName = " ").headerTitle())
        // 厂商系统名识别不到：用 Android 版本兜底
        assertEquals("Android 15", full.copy(osName = "", osVersionName = "").osBadge())
        // 全缺失统一显示「未知」
        assertEquals(DEVICE_INFO_UNKNOWN, DeviceInfo().headerTitle())
        assertEquals(DEVICE_INFO_UNKNOWN, DeviceInfo().osBadge())
    }

    @Test
    fun sections_haveFiveGroupsWithExpectedFieldLabels() {
        val sections = buildDeviceInfoSections(full)
        assertEquals(
            listOf(
                DEVICE_INFO_SECTION_DEVICE,
                DEVICE_INFO_SECTION_SYSTEM,
                DEVICE_INFO_SECTION_HARDWARE,
                DEVICE_INFO_SECTION_SCREEN,
                DEVICE_INFO_SECTION_APP,
            ),
            sections.map { it.title }
        )

        fun valueOf(sectionIndex: Int, label: String): String =
            sections[sectionIndex].rows.first { it.label == label }.value

        assertEquals("Xiaomi 15", valueOf(0, "市场名称"))
        assertEquals("Xiaomi", valueOf(0, "品牌"))
        assertEquals("24129PN74C", valueOf(0, "型号"))
        assertEquals("我的小米 15", valueOf(0, "设备名称"))

        assertEquals("HyperOS", valueOf(1, "厂商系统"))
        assertEquals("2.0", valueOf(1, "厂商系统版本"))
        assertEquals("2", valueOf(1, "系统大版本号"))
        assertEquals("15（API 35）", valueOf(1, "Android 版本"))
        assertEquals("MPSS.DE.3.1", valueOf(1, "基带版本"))
        assertEquals("OS2.0.5.0.VOCCNXM", valueOf(1, "ro.build.version.incremental"))
        assertEquals("sun", valueOf(1, "ro.board.platform"))
        // 空白系统属性不单独成行
        assertFalse(sections[1].rows.any { it.label == "ro.unknown.blank" })

        assertEquals("arm64-v8a, armeabi-v7a", valueOf(2, "CPU 架构"))
        assertEquals("8 核", valueOf(2, "CPU 核心数"))
        assertEquals("16.0 GB（可用 6.0 GB）", valueOf(2, "运行内存"))
        assertEquals("256.0 GB（可用 120.0 GB）", valueOf(2, "存储空间"))

        assertEquals("1260 × 2800 px", valueOf(3, "分辨率"))
        assertEquals("480 dpi / 3x", valueOf(3, "密度"))
        assertEquals("120 Hz", valueOf(3, "刷新率"))
        assertEquals("6.4 英寸", valueOf(3, "屏幕尺寸"))

        assertEquals("1.2.3（10203）", valueOf(4, "版本号"))
        assertEquals("com.github.u5151561.trackr.debug", valueOf(4, "应用包名"))
        assertEquals("AQ3A.240901.001", valueOf(4, "编译版本号"))
    }

    @Test
    fun emptyInfo_showsUnknownEverywhere_andNoNull() {
        val info = DeviceInfo()
        val sections = buildDeviceInfoSections(info)
        assertEquals(5, sections.size)
        assertTrue(sections.flatMap { it.rows }.all { it.value == DEVICE_INFO_UNKNOWN })
        assertEquals(DEVICE_INFO_UNKNOWN, formatAndroidVersion(null, null))
        assertEquals(DEVICE_INFO_UNKNOWN, formatOsBigVersion(-1))
        assertEquals(DEVICE_INFO_UNKNOWN, formatOsBigVersion(null))
        assertEquals(DEVICE_INFO_UNKNOWN, formatBytes(null))
        assertEquals(DEVICE_INFO_UNKNOWN, formatBytes(-1L))
        assertEquals(DEVICE_INFO_UNKNOWN, formatRefreshRate(null))
        assertEquals(DEVICE_INFO_UNKNOWN, formatRefreshRate(Float.NaN))
        assertEquals(DEVICE_INFO_UNKNOWN, formatScreenInches(null))
        assertEquals(DEVICE_INFO_UNKNOWN, formatResolution(0, 1080))
        assertEquals(DEVICE_INFO_UNKNOWN, formatCpuCores(0))
        assertEquals(DEVICE_INFO_UNKNOWN, formatAppVersion("", null))
        assertEquals(DEVICE_INFO_UNKNOWN, formatMemory(null, 123L))
        assertEquals(DEVICE_INFO_UNKNOWN, formatDensity(null, null))

        val text = formatDeviceInfoText(info)
        assertFalse(text.contains("null"), "剪贴板文本不应出现 null：$text")
        assertTrue(text.contains("市场名称：未知"))
    }

    @Test
    fun byteFormatting_handlesBoundariesAndUnitRollover() {
        assertEquals("0 B", formatBytes(0L))
        assertEquals("1023 B", formatBytes(1023L))
        assertEquals("1.0 KB", formatBytes(1024L))
        assertEquals("1.5 KB", formatBytes(1536L))
        assertEquals("1.0 MB", formatBytes(1024L * 1024L))
        // 1024*1024 - 1 四舍五入后顶到 1024.0 KB，必须升到 MB，不能输出 1024.0 KB
        assertEquals("1.0 MB", formatBytes(1024L * 1024L - 1L))
        assertEquals("2.5 GB", formatBytes((2.5 * 1024 * 1024 * 1024).toLong()))
        assertEquals("1.0 TB", formatBytes(1024L * 1024L * 1024L * 1024L))
    }

    @Test
    fun scalarFormatting_keepsExpectedPrecision() {
        assertEquals("15", formatAndroidVersion("15", null))
        assertEquals("API 35", formatAndroidVersion(null, 35))
        assertEquals(DEVICE_INFO_UNKNOWN, formatOsBigVersion(-1))
        assertEquals("3", formatOsBigVersion(3))
        assertEquals("8.0 GB", formatMemory(8L * 1024 * 1024 * 1024, null))
        // 小数位去掉多余的 0
        assertEquals("60 Hz", formatRefreshRate(60f))
        assertEquals("59.95 Hz", formatRefreshRate(59.95f))
        assertEquals("6.7 英寸", formatScreenInches(6.74f))
        assertEquals("420 dpi", formatDensity(420, null))
        assertEquals("2.63x", formatDensity(null, 2.625f))
    }

    @Test
    fun clipboardText_containsAllSectionsAndRowsAsLabelColonValue() {
        val text = formatDeviceInfoText(full)
        val sections = buildDeviceInfoSections(full)
        sections.forEach { section ->
            assertTrue(text.contains("【${section.title}】"), "缺少分组标题：${section.title}")
            section.rows.forEach { row ->
                assertTrue(text.contains("${row.label}：${row.value}"), "缺少字段行：${row.label}")
            }
        }
        assertFalse(text.endsWith("\n"))
    }
}
