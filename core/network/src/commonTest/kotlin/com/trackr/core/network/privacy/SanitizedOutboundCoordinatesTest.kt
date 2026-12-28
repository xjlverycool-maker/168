package com.trackr.core.network.privacy

import com.trackr.core.domain.math.NearbyLocationPolicy
import com.trackr.core.domain.privacy.LocationPrivacyState
import com.trackr.core.domain.privacy.LocationPurpose
import com.trackr.core.domain.privacy.LocationSanitizer
import com.trackr.core.domain.privacy.NearbyLocateMode
import com.trackr.core.network.remote.common.BaseTransitApiClient
import com.trackr.core.network.testing.mockHttpClient
import com.trackr.core.network.testing.mockResponse
import io.ktor.http.decodeURLPart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * M1 重点回归：**关闭定位 / 拒绝同意后绝不外发任何真实 GPS 坐标**。
 *
 * 覆盖三层：
 * 1. [LocationSanitizer] 状态门控（未告知 / 拒绝 / OFF / 授权后各档位）；
 * 2. [BaseTransitApiClient.outboundUserLatLng] 的所有 [LocationPurpose] 分支；
 * 3. 关闭定位时仓库层出网前坐标已退化为城市中心。
 */
class SanitizedOutboundCoordinatesTest {

    private val gpsLat = 22.6365123
    private val gpsLng = 110.1723456
    private val cityCenter = 31.2304 to 121.4737
    private val cityLat = cityCenter.first
    private val cityLng = cityCenter.second

    private fun sanitizerFor(
        consent: Boolean?,
        mode: NearbyLocateMode,
        policy: NearbyLocationPolicy = NearbyLocationPolicy.NEIGHBORHOOD,
    ): Pair<MutableStateFlow<LocationPrivacyState>, LocationSanitizer> {
        val state = MutableStateFlow(
            LocationPrivacyState(
                consent = consent,
                consentVersion = 1,
                mode = mode,
                policy = policy,
            )
        )
        return state to LocationSanitizer(state) { cityCenter }
    }

    private class ProbeClient(sanitizer: LocationSanitizer?) : BaseTransitApiClient(
        httpClient = mockHttpClient { request -> mockResponse(request, "{}") },
        locationSanitizer = sanitizer,
    ) {
        fun outbound(lat: Double, lng: Double, purpose: LocationPurpose): Pair<Double, Double> =
            outboundUserLatLng(lat, lng, purpose)
    }

    // ---------- 状态门控 ----------

    @Test
    fun consentDeniedUndecidedOrModeOff_returnsCityCenterForEveryPurpose() {
        val blockedStates = listOf(
            null to NearbyLocateMode.OFF,   // 从未告知
            false to NearbyLocateMode.OFF,  // 首次告知点拒绝
            true to NearbyLocateMode.OFF,   // 已同意但用户关闭了定位
        )
        blockedStates.forEach { (consent, mode) ->
            val (_, sanitizer) = sanitizerFor(consent, mode, NearbyLocationPolicy.PRECISE)
            val probe = ProbeClient(sanitizer)
            LocationPurpose.entries.forEach { purpose ->
                val (lat, lng) = probe.outbound(gpsLat, gpsLng, purpose)
                assertEquals(cityLat, lat, "consent=$consent mode=$mode purpose=$purpose 纬度为城市中心")
                assertEquals(cityLng, lng, "consent=$consent mode=$mode purpose=$purpose 经度为城市中心")
                assertNotEquals(gpsLat, lat, "真实 GPS 纬度泄露：consent=$consent mode=$mode purpose=$purpose")
                assertNotEquals(gpsLng, lng, "真实 GPS 经度泄露：consent=$consent mode=$mode purpose=$purpose")
            }
        }
    }

    @Test
    fun authorizedLocation_respectsPolicyAndPurpose() {
        // 精准档：位置类用途原样（仅本地距离计算用），城市级用途仍只发城市中心
        val (_, precise) = sanitizerFor(true, NearbyLocateMode.AUTO, NearbyLocationPolicy.PRECISE)
        val preciseProbe = ProbeClient(precise)
        assertEquals(gpsLat to gpsLng, preciseProbe.outbound(gpsLat, gpsLng, LocationPurpose.NEARBY_QUERY))
        assertEquals(gpsLat to gpsLng, preciseProbe.outbound(gpsLat, gpsLng, LocationPurpose.LOCATION_LABEL))
        assertEquals(gpsLat to gpsLng, preciseProbe.outbound(gpsLat, gpsLng, LocationPurpose.CITY_RESOLVE))
        listOf(LocationPurpose.WEATHER, LocationPurpose.TRANSIT_SEARCH, LocationPurpose.STOP_DETAIL).forEach { purpose ->
            assertEquals(cityLat to cityLng, preciseProbe.outbound(gpsLat, gpsLng, purpose), "$purpose 固定城市中心")
        }

        // 默认档（街区模糊）：位置类用途收敛到 3 位小数格网（约 110m），不等于精确坐标
        val (_, fuzzed) = sanitizerFor(true, NearbyLocateMode.AUTO, NearbyLocationPolicy.NEIGHBORHOOD)
        val fuzzedProbe = ProbeClient(fuzzed)
        val (gridLat, gridLng) = fuzzedProbe.outbound(gpsLat, gpsLng, LocationPurpose.NEARBY_QUERY)
        assertEquals(NearbyLocationPolicy.snapToGrid(gpsLat, gpsLng).first, gridLat)
        assertEquals(NearbyLocationPolicy.snapToGrid(gpsLat, gpsLng).second, gridLng)
        assertNotEquals(gpsLat, gridLat)
        assertNotEquals(gpsLng, gridLng)
        assertEquals(cityLat to cityLng, fuzzedProbe.outbound(gpsLat, gpsLng, LocationPurpose.WEATHER))

        // 仅城市中心档：所有用途城市中心
        val (_, centerOnly) = sanitizerFor(true, NearbyLocateMode.MANUAL, NearbyLocationPolicy.CITY_CENTER)
        val centerProbe = ProbeClient(centerOnly)
        LocationPurpose.entries.forEach { purpose ->
            assertEquals(cityLat to cityLng, centerProbe.outbound(gpsLat, gpsLng, purpose), "$purpose 固定城市中心")
        }
    }

    @Test
    fun revokingConsent_takesEffectOnNextRequestImmediately() {
        val (state, sanitizer) = sanitizerFor(true, NearbyLocateMode.AUTO, NearbyLocationPolicy.PRECISE)
        val probe = ProbeClient(sanitizer)
        assertEquals(gpsLat to gpsLng, probe.outbound(gpsLat, gpsLng, LocationPurpose.NEARBY_QUERY))

        // 用户关闭定位：同一实例的下一次请求立即退化为城市中心
        state.value = state.value.copy(mode = NearbyLocateMode.OFF)
        assertEquals(cityLat to cityLng, probe.outbound(gpsLat, gpsLng, LocationPurpose.NEARBY_QUERY))

        // 重新开启后恢复按档位脱敏，而不是泄露精确坐标
        state.value = state.value.copy(mode = NearbyLocateMode.AUTO, policy = NearbyLocationPolicy.NEIGHBORHOOD)
        val (lat, lng) = probe.outbound(gpsLat, gpsLng, LocationPurpose.NEARBY_QUERY)
        assertEquals(NearbyLocationPolicy.snapToGrid(gpsLat, gpsLng).first, lat)
        assertEquals(NearbyLocationPolicy.snapToGrid(gpsLat, gpsLng).second, lng)

        // 撤回同意：即使模式被错误保留为 AUTO，也只发城市中心
        state.value = state.value.copy(consent = false)
        assertEquals(cityLat to cityLng, probe.outbound(gpsLat, gpsLng, LocationPurpose.NEARBY_QUERY))
    }

}
