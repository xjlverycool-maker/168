package com.trackr.platform.device

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DeviceCompatCenterTest {

    private lateinit var context: Application

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        DeviceCompatCenter.resetForTests()
    }

    @After
    fun tearDown() {
        DeviceCompatCenter.resetForTests()
    }

    @Test
    fun osFamily_mapsKnownVendorOsNames() {
        assertEquals(DeviceOsFamily.XIAOMI, DeviceOsFamily.fromOsName("HyperOS"))
        assertEquals(DeviceOsFamily.XIAOMI, DeviceOsFamily.fromOsName("MIUI"))
        assertEquals(DeviceOsFamily.OPPO, DeviceOsFamily.fromOsName("ColorOS"))
        assertEquals(DeviceOsFamily.OPPO, DeviceOsFamily.fromOsName("realmeUI"))
        assertEquals(DeviceOsFamily.OPPO, DeviceOsFamily.fromOsName("OxygenOS"))
        assertEquals(DeviceOsFamily.VIVO, DeviceOsFamily.fromOsName("OriginOS"))
        assertEquals(DeviceOsFamily.VIVO, DeviceOsFamily.fromOsName("FuntouchOS"))
        assertEquals(DeviceOsFamily.HONOR, DeviceOsFamily.fromOsName("MagicOS"))
        assertEquals(DeviceOsFamily.HUAWEI, DeviceOsFamily.fromOsName("HarmonyOS"))
        assertEquals(DeviceOsFamily.HUAWEI, DeviceOsFamily.fromOsName("HarmonyOS NEXT AndroidCompatible"))
        assertEquals(DeviceOsFamily.HUAWEI, DeviceOsFamily.fromOsName("EMUI"))
        assertEquals(DeviceOsFamily.SAMSUNG, DeviceOsFamily.fromOsName("OneUI"))
        assertEquals(DeviceOsFamily.MEIZU, DeviceOsFamily.fromOsName("Flyme"))
        assertEquals(DeviceOsFamily.OTHER, DeviceOsFamily.fromOsName(""))
        assertEquals(DeviceOsFamily.OTHER, DeviceOsFamily.fromOsName("Android"))
    }

    @Test
    fun info_readsDeviceCompatOnceAndIsStable() {
        val first = DeviceCompatCenter.info(context)
        val second = DeviceCompatCenter.info(context)
        assertEquals(first, second)
        assertEquals(DeviceOsFamily.fromOsName(first.osName), first.osFamily)
        assertEquals(first.osName.isNotBlank(), first.hasKnownOs)
        assertTrue(first.osBigVersionCode >= -1)
        assertEquals(first.marketName, DeviceCompatCenter.marketName(context))
    }

    @Test
    fun currentFamily_isConsistentWithCurrentOsName() {
        val osName = DeviceCompatCenter.currentOsName()
        assertEquals(DeviceOsFamily.fromOsName(osName), DeviceCompatCenter.currentFamily())
    }
}
