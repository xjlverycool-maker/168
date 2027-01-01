package com.trackr.app

import android.Manifest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 验证 Manifest 声明预检与权限回调后的真实状态复查 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AndroidPermissionChecksTest {

    @Test
    fun filterDeclared_keepsDeclaredAndDropsUndeclared() {
        val context = RuntimeEnvironment.getApplication()
        val result = AndroidPermissionChecks.filterDeclared(
            context,
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.POST_NOTIFICATIONS,
                Manifest.permission.READ_CONTACTS,
            ),
        )
        assertTrue(Manifest.permission.ACCESS_FINE_LOCATION in result)
        assertTrue(Manifest.permission.POST_NOTIFICATIONS in result)
        assertFalse(Manifest.permission.READ_CONTACTS in result)
    }

    @Test
    fun filterDeclared_allUndeclared_returnsEmpty() {
        val context = RuntimeEnvironment.getApplication()
        val result = AndroidPermissionChecks.filterDeclared(
            context,
            arrayOf(Manifest.permission.READ_CONTACTS),
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun isLocationActuallyGranted_reflectsRealSystemState() {
        val context = RuntimeEnvironment.getApplication()
        assertFalse(AndroidPermissionChecks.isLocationActuallyGranted(context))
        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        assertTrue(AndroidPermissionChecks.isLocationActuallyGranted(context))
    }
}
