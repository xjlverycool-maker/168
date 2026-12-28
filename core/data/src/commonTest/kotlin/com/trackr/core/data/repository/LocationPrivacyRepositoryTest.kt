package com.trackr.core.data.repository

import com.trackr.core.domain.math.NearbyLocationPolicy
import com.trackr.core.domain.privacy.LocationPrivacyDefaults
import com.trackr.core.domain.privacy.NearbyLocateMode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocationPrivacyRepositoryTest {

    @Test
    fun initial_isUndecidedOff_withNeighborhoodPolicy() = runTest {
        val repo = InMemoryLocationPrivacyRepository()
        val state = repo.state.value
        assertNull(state.consent)
        assertEquals(NearbyLocateMode.OFF, state.mode)
        assertEquals(NearbyLocationPolicy.NEIGHBORHOOD, state.policy)
        assertFalse(state.isLocationEnabled)
        assertFalse(state.isAutoLocateEnabled)
        assertNull(state.trackingConsent)
    }

    @Test
    fun setMode_withoutConsent_isIgnored() = runTest {
        val repo = InMemoryLocationPrivacyRepository()
        repo.setMode(NearbyLocateMode.AUTO)
        repo.setMode(NearbyLocateMode.MANUAL)
        assertEquals(NearbyLocateMode.OFF, repo.state.value.mode)
        assertFalse(repo.state.value.isLocationEnabled)
    }

    @Test
    fun grantConsent_activatesAutoWithCurrentConsentVersion() = runTest {
        val repo = InMemoryLocationPrivacyRepository()
        repo.setConsent(true)
        val state = repo.state.value
        assertEquals(true, state.consent)
        assertEquals(LocationPrivacyDefaults.CONSENT_VERSION, state.consentVersion)
        assertEquals(NearbyLocateMode.AUTO, state.mode)
        assertTrue(state.isLocationEnabled)
        assertTrue(state.isAutoLocateEnabled)
    }

    @Test
    fun grantConsent_keepsPreviouslyChosenManualMode() = runTest {
        val repo = grantedLocationPrivacyRepository(mode = NearbyLocateMode.MANUAL)
        repo.setConsent(true)
        assertEquals(NearbyLocateMode.MANUAL, repo.state.value.mode)
        assertTrue(repo.state.value.isLocationEnabled)
        assertFalse(repo.state.value.isAutoLocateEnabled)
    }

    @Test
    fun declineConsent_forcesOff_andBlocksLocation() = runTest {
        val repo = grantedLocationPrivacyRepository(mode = NearbyLocateMode.AUTO)
        repo.setConsent(false)
        val state = repo.state.value
        assertEquals(false, state.consent)
        assertEquals(NearbyLocateMode.OFF, state.mode)
        assertFalse(state.isLocationEnabled)
    }

    @Test
    fun modeSwitch_autoManualOff_updatesEnabledFlags() = runTest {
        val repo = grantedLocationPrivacyRepository(mode = NearbyLocateMode.AUTO)
        repo.setMode(NearbyLocateMode.MANUAL)
        assertTrue(repo.state.value.isLocationEnabled)
        assertFalse(repo.state.value.isAutoLocateEnabled)

        repo.setMode(NearbyLocateMode.OFF)
        assertFalse(repo.state.value.isLocationEnabled)
        assertFalse(repo.state.value.isAutoLocateEnabled)

        // 关闭后重新切回 AUTO（仍需已同意）
        repo.setMode(NearbyLocateMode.AUTO)
        assertTrue(repo.state.value.isAutoLocateEnabled)
    }

    @Test
    fun revokeConsent_disablesLocationAndKeepsModeOff() = runTest {
        val repo = grantedLocationPrivacyRepository(mode = NearbyLocateMode.AUTO)
        repo.revokeConsent()
        val state = repo.state.value
        assertEquals(false, state.consent)
        assertEquals(NearbyLocateMode.OFF, state.mode)
        assertFalse(state.isLocationEnabled)

        repo.setMode(NearbyLocateMode.AUTO)
        assertEquals(NearbyLocateMode.OFF, repo.state.value.mode, "撤回后未同意不能再开定位")
    }

    @Test
    fun setPolicy_updatesPrecisionTier() = runTest {
        val repo = InMemoryLocationPrivacyRepository()
        assertEquals(NearbyLocationPolicy.NEIGHBORHOOD, repo.state.value.policy)
        repo.setPolicy(NearbyLocationPolicy.PRECISE)
        assertEquals(NearbyLocationPolicy.PRECISE, repo.state.value.policy)
        repo.setPolicy(NearbyLocationPolicy.CITY_CENTER)
        assertEquals(NearbyLocationPolicy.CITY_CENTER, repo.state.value.policy)
    }

    @Test
    fun trackingConsent_isIndependentFromNearbyLocateMode() = runTest {
        val repo = InMemoryLocationPrivacyRepository(LocationPrivacyDefaults.INITIAL)
        repo.setTrackingConsent(true)
        assertEquals(true, repo.state.value.trackingConsent)
        assertTrue(repo.state.value.isTrackingConsentGranted)
        // 追踪告知不影响附近站点定位同意 / 模式
        assertNull(repo.state.value.consent)
        assertEquals(NearbyLocateMode.OFF, repo.state.value.mode)
        assertFalse(repo.state.value.isLocationEnabled)

        // 反之，撤回附近站点同意也不清除追踪告知本身
        val granted = grantedLocationPrivacyRepository(mode = NearbyLocateMode.AUTO)
        granted.setTrackingConsent(true)
        granted.revokeConsent()
        assertEquals(true, granted.state.value.trackingConsent)
        assertFalse(granted.state.value.isLocationEnabled)
    }
}
