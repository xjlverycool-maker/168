package com.trackr.app

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trackr.core.designsystem.theme.TrackrTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 首次打开时字号提示不能叠在定位说明上（第 30 步遗留）：定位说明、以及它发出的系统权限申请都结束后，
 * 「字太小看不清？」才弹出来。和 [TrackrRoot] 一样，提示放在 [LocationPermissionOnboarding] 的 afterOnboarding 里。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class OnboardingDialogOrderTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val fontPrompt = "字太小看不清？"
    private val disclosure = "位置信息使用说明"
    private val declineButton = "仅手动选城"
    private var locationGrantedCalls = 0

    private fun grant(vararg permissions: String) {
        shadowOf(composeTestRule.activity.application).grantPermissions(*permissions)
    }

    private fun setContent() {
        composeTestRule.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(1.5f)) {
                TrackrTheme {
                    LocationPermissionOnboarding(
                        onLocationGranted = { locationGrantedCalls++ },
                        afterOnboarding = {
                            FontScalePrompt(dismissed = false, onEnableElder = {}, onDismiss = {})
                        },
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    /** 把最近一次系统权限申请的结果交回去（Robolectric 不会自己弹系统窗） */
    @Suppress("DEPRECATION")
    private fun answerPermissionRequest(granted: Boolean) {
        val request = shadowOf(composeTestRule.activity).lastRequestedPermission
        assertNotNull("应该已经发出系统权限申请", request)
        val results = IntArray(request.requestedPermissions.size) {
            if (granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
        }
        composeTestRule.runOnIdle {
            composeTestRule.activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions, results)
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun locationDisclosureFirst_fontPromptAfterItCloses() {
        grant(Manifest.permission.POST_NOTIFICATIONS)
        setContent()

        composeTestRule.onNodeWithText(disclosure).assertExists()
        composeTestRule.onNodeWithText(fontPrompt).assertDoesNotExist()

        composeTestRule.onNodeWithText(declineButton).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(disclosure).assertDoesNotExist()
        composeTestRule.onNodeWithText(fontPrompt).assertExists()
    }

    @Test
    fun systemPermissionRequestPending_fontPromptWaitsForResult() {
        // 没给通知权限：点「仅手动选城」后还会申请通知权限，系统弹窗回来之前不弹字号提示
        setContent()
        composeTestRule.onNodeWithText(declineButton).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(fontPrompt).assertDoesNotExist()

        answerPermissionRequest(granted = false)
        composeTestRule.onNodeWithText(fontPrompt).assertExists()
    }

    @Test
    fun acceptLocation_fontPromptAfterGrantResult() {
        grant(Manifest.permission.POST_NOTIFICATIONS)
        setContent()
        composeTestRule.onNodeWithText("同意并授权").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(disclosure).assertDoesNotExist()
        composeTestRule.onNodeWithText(fontPrompt).assertDoesNotExist()

        // 真实系统在回调 granted 时会同时把权限写进包状态，复查依赖这一点
        grant(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        answerPermissionRequest(granted = true)
        assertEquals(1, locationGrantedCalls)
        composeTestRule.onNodeWithText(fontPrompt).assertExists()
    }

    @Test
    fun callbackGrantedButStillDenied_recheckBlocksActivationAndShowsManualPath() {
        // 模拟 ROM 假授予：回调报 granted，但系统真实权限状态仍为拒绝
        grant(Manifest.permission.POST_NOTIFICATIONS)
        setContent()
        composeTestRule.onNodeWithText("同意并授权").performClick()
        composeTestRule.waitForIdle()

        answerPermissionRequest(granted = true)
        assertEquals(0, locationGrantedCalls)
        composeTestRule.onNodeWithText("定位权限未生效").assertExists()
        composeTestRule.onNodeWithText(fontPrompt).assertDoesNotExist()
    }

    @Test
    fun allPermissionsGranted_stillNeedsConsent_firstTime_fontPromptRightAfterAgree() {
        // 即使系统权限已授予，首次使用仍必须先展示第三方定位告知；同意后无需再发系统申请
        grant(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS
        )
        setContent()
        composeTestRule.onNodeWithText(disclosure).assertExists()
        composeTestRule.onNodeWithText(fontPrompt).assertDoesNotExist()

        composeTestRule.onNodeWithText("同意并授权").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(disclosure).assertDoesNotExist()
        composeTestRule.onNodeWithText(fontPrompt).assertExists()
        assertEquals(1, locationGrantedCalls)
    }

    @Test
    fun decline_neverRequestsLocationPermission() {
        grant(Manifest.permission.POST_NOTIFICATIONS)
        setContent()
        composeTestRule.onNodeWithText(declineButton).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(fontPrompt).assertExists()
        org.junit.Assert.assertNull(shadowOf(composeTestRule.activity).lastRequestedPermission)
        assertEquals(0, locationGrantedCalls)
    }
}
