package com.trackr.platform.device

import android.app.Application
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import com.trackr.ui.screens.me.DeviceInfoSection
import com.trackr.ui.screens.me.DEVICE_INFO_SECTION_APP
import com.trackr.ui.screens.me.DEVICE_INFO_SECTION_DEVICE
import com.trackr.ui.screens.me.DEVICE_INFO_SECTION_HARDWARE
import com.trackr.ui.screens.me.DEVICE_INFO_SECTION_SCREEN
import com.trackr.ui.screens.me.DEVICE_INFO_SECTION_SYSTEM
import com.trackr.ui.screens.me.buildDeviceInfoSections
import com.trackr.ui.screens.me.formatDeviceInfoText
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 「关于本机」的 Android 采集实现：真映射字段、空值不崩、文本不含 null */
@RunWith(RobolectricTestRunner::class)
class AndroidDeviceInfoProviderTest {

    private val context: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun collect_readsPlatformFields_andNeverExposesNullText() = runTest {
        val info = AndroidDeviceInfoProvider(context).collect()

        assertEquals(context.packageName, info.packageName)
        assertEquals(Build.VERSION.SDK_INT, info.sdkInt)
        assertEquals(Build.MODEL.trim().takeIf { it.isNotEmpty() }, info.model)
        assertNotNull(info.deviceName)
        assertTrue(info.cpuCores != null && info.cpuCores!! > 0)
        assertTrue(info.supportedAbis.isNotEmpty())
        assertTrue(info.screenWidthPx != null && info.screenWidthPx!! > 0)
        assertTrue(info.screenHeightPx != null && info.screenHeightPx!! > 0)
        assertTrue(info.densityDpi != null && info.densityDpi!! > 0)
        // Robolectric 的 StatFs 可能拿不到真实分区大小（provider 降级为 null）；真机上为正数
        assertTrue(info.storageTotalBytes == null || info.storageTotalBytes!! > 0)
        // 厂商系统字段来自 DeviceCompat，可能为空但不应是 "null" 之类的脏字符串
        assertFalse(info.osName == "null")
        assertFalse(info.marketName == "null")

        val text = formatDeviceInfoText(info)
        assertFalse("复制文本不应包含 null：$text", text.contains("null"))
        assertTrue(text.contains("应用包名：${context.packageName}"))

        val sections = buildDeviceInfoSections(info)
        assertEquals(
            listOf(
                DEVICE_INFO_SECTION_DEVICE,
                DEVICE_INFO_SECTION_SYSTEM,
                DEVICE_INFO_SECTION_HARDWARE,
                DEVICE_INFO_SECTION_SCREEN,
                DEVICE_INFO_SECTION_APP,
            ),
            sections.map(DeviceInfoSection::title)
        )
        // 每个值都必须是非空文本（读不到时是「未知」）
        assertTrue(sections.flatMap { it.rows }.all { it.value.isNotBlank() })
    }

    @Test
    @Config(sdk = [26])
    fun collect_worksOnMinSdk26() = runTest {
        val info = AndroidDeviceInfoProvider(context).collect()

        assertEquals(context.packageName, info.packageName)
        assertEquals(26, info.sdkInt)
        assertNotNull(info.deviceName)
        assertFalse(formatDeviceInfoText(info).contains("null"))
        assertTrue(info.screenWidthPx == null || info.screenWidthPx!! > 0)
    }
}
