package com.trackr.core.domain.privacy

import com.trackr.core.domain.math.NearbyLocationPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * M1 坐标脱敏核心规则：
 * - 未同意 / 关闭定位 → 所有用途一律城市中心，绝不返回真实 GPS 或由它派生的模糊坐标；
 * - 城市级用途（天气 / 搜索 / 站点详情）→ 即使同意也只用城市中心；
 * - 位置类用途 → 按「精准 / 街区模糊(3 位小数) / 仅城市中心」档位收敛。
 */
class LocationSanitizerTest {

    private val preciseLat = 31.2212345
    private val preciseLng = 121.4739876
    private val shanghai = 31.2304 to 121.4737

    private fun sanitizer(state: LocationPrivacyState, cityCenter: Pair<Double, Double>? = shanghai): LocationSanitizer {
        val flow = MutableStateFlow(state)
        return LocationSanitizer(flow) { cityCenter }
    }

    @Test
    fun neverConsented_returnsCityCenter_forEveryPurpose() {
        val s = sanitizer(LocationPrivacyDefaults.INITIAL)
        LocationPurpose.entries.forEach { purpose ->
            val out = s.sanitize(preciseLat, preciseLng, purpose)
            assertEquals(shanghai.first, out.lat, "purpose=$purpose")
            assertEquals(shanghai.second, out.lng, "purpose=$purpose")
            assertEquals(LocationPrecision.CITY_CENTER, out.precision, "purpose=$purpose")
            assertNotEquals(preciseLat, out.lat)
        }
        assertFalse(s.canLocate())
        assertFalse(s.isAutoLocateEnabled())
    }

    @Test
    fun deniedOrOff_returnsCityCenter_evenWithPrecisePolicy() {
        val denied = LocationPrivacyState(
            consent = false,
            consentVersion = 1,
            mode = NearbyLocateMode.OFF,
            policy = NearbyLocationPolicy.PRECISE,
        )
        val off = LocationPrivacyState(
            consent = true,
            consentVersion = 1,
            mode = NearbyLocateMode.OFF,
            policy = NearbyLocationPolicy.PRECISE,
        )
        listOf(denied, off).forEach { state ->
            val s = sanitizer(state)
            val out = s.sanitize(preciseLat, preciseLng, LocationPurpose.NEARBY_QUERY)
            assertEquals(shanghai.first, out.lat)
            assertEquals(shanghai.second, out.lng)
            assertEquals(LocationPrecision.CITY_CENTER, out.precision)
            assertFalse(s.canLocate())
        }
    }

    @Test
    fun neighborhoodPolicy_fuzzesLocationPurposes_andUsesCityCenterForCityPurposes() {
        val s = sanitizer(
            LocationPrivacyState(
                consent = true,
                consentVersion = 1,
                mode = NearbyLocateMode.AUTO,
                policy = NearbyLocationPolicy.NEIGHBORHOOD,
            )
        )
        val (gridLat, gridLng) = NearbyLocationPolicy.snapToGrid(preciseLat, preciseLng)

        listOf(
            LocationPurpose.NEARBY_QUERY,
            LocationPurpose.LOCATION_LABEL,
            LocationPurpose.CITY_RESOLVE,
        ).forEach { purpose ->
            val out = s.sanitize(preciseLat, preciseLng, purpose)
            assertEquals(gridLat, out.lat, "purpose=$purpose")
            assertEquals(gridLng, out.lng, "purpose=$purpose")
            assertEquals(LocationPrecision.FUZZED, out.precision, "purpose=$purpose")
            assertNotEquals(preciseLat, out.lat)
        }

        listOf(
            LocationPurpose.WEATHER,
            LocationPurpose.TRANSIT_SEARCH,
            LocationPurpose.STOP_DETAIL,
        ).forEach { purpose ->
            val out = s.sanitize(preciseLat, preciseLng, purpose)
            assertEquals(shanghai.first, out.lat, "purpose=$purpose")
            assertEquals(shanghai.second, out.lng, "purpose=$purpose")
            assertEquals(LocationPrecision.CITY_CENTER, out.precision, "purpose=$purpose")
        }
        assertTrue(s.canLocate())
        assertTrue(s.isAutoLocateEnabled())
    }

    @Test
    fun precisePolicy_sendsExactOnlyForLocationPurposes() {
        val s = sanitizer(
            LocationPrivacyState(
                consent = true,
                consentVersion = 1,
                mode = NearbyLocateMode.MANUAL,
                policy = NearbyLocationPolicy.PRECISE,
            )
        )
        val nearby = s.sanitize(preciseLat, preciseLng, LocationPurpose.NEARBY_QUERY)
        assertEquals(preciseLat, nearby.lat)
        assertEquals(preciseLng, nearby.lng)
        assertEquals(LocationPrecision.EXACT, nearby.precision)

        // 城市级用途仍只发城市中心，不看用户档位
        val weather = s.sanitize(preciseLat, preciseLng, LocationPurpose.WEATHER)
        assertEquals(shanghai.first, weather.lat)
        assertEquals(LocationPrecision.CITY_CENTER, weather.precision)
        assertTrue(s.canLocate())
        assertFalse(s.isAutoLocateEnabled())
    }

    @Test
    fun cityCenterPolicy_neverSendsDeviceCoordinates() {
        val s = sanitizer(
            LocationPrivacyState(
                consent = true,
                consentVersion = 1,
                mode = NearbyLocateMode.AUTO,
                policy = NearbyLocationPolicy.CITY_CENTER,
            )
        )
        LocationPurpose.entries.forEach { purpose ->
            val out = s.sanitize(preciseLat, preciseLng, purpose)
            assertEquals(LocationPrecision.CITY_CENTER, out.precision, "purpose=$purpose")
            assertEquals(shanghai.first, out.lat)
            assertEquals(shanghai.second, out.lng)
        }
    }

    @Test
    fun explicitCityCenter_overridesProvider_andFallsBackWhenProviderMissing() {
        val s = sanitizer(LocationPrivacyDefaults.INITIAL, cityCenter = null)
        val out = s.sanitize(preciseLat, preciseLng, LocationPurpose.NEARBY_QUERY, cityCenter = 39.9042 to 116.4074)
        assertEquals(39.9042, out.lat)
        assertEquals(116.4074, out.lng)

        val fallback = s.sanitize(preciseLat, preciseLng, LocationPurpose.NEARBY_QUERY)
        assertEquals(LocationSanitizer.DEFAULT_CITY_CENTER.first, fallback.lat)
        assertEquals(LocationSanitizer.DEFAULT_CITY_CENTER.second, fallback.lng)
    }

    @Test
    fun missingCoordinates_areReturnedAsIs_neverSynthesized() {
        val s = sanitizer(LocationPrivacyDefaults.INITIAL)
        val out = s.sanitize(0.0, 0.0, LocationPurpose.NEARBY_QUERY)
        assertEquals(0.0, out.lat)
        assertEquals(0.0, out.lng)
        assertEquals(LocationPrecision.EXACT, out.precision)
    }

    @Test
    fun needsConsentRenewal_onlyForGrantedUsersOnOlderVersion() {
        assertTrue(
            LocationPrivacyState(consent = true, consentVersion = 0).needsConsentRenewal
        )
        assertFalse(
            LocationPrivacyState(
                consent = true,
                consentVersion = LocationPrivacyDefaults.CONSENT_VERSION
            ).needsConsentRenewal
        )
        assertFalse(LocationPrivacyState(consent = false, consentVersion = 0).needsConsentRenewal)
        assertFalse(LocationPrivacyState(consent = null).needsConsentRenewal)
    }

    @Test
    fun distanceMeters_matchesKnownScale() {
        // 纬度 1 度约 111.2 km
        val oneDegree = LocationDistance.meters(31.0, 121.0, 32.0, 121.0)
        assertTrue(oneDegree in 110_000.0..112_500.0, "oneDegree=$oneDegree")
        // 约 110 米（0.001 度纬度量级）刚好跨过/接近阈值
        assertTrue(LocationDistance.meters(31.0, 121.0, 31.0005, 121.0) < 100.0)
        assertTrue(LocationDistance.meters(31.0, 121.0, 31.0020, 121.0) >= 100.0)
        assertEquals(0.0, LocationDistance.meters(31.0, 121.0, 31.0, 121.0))
    }
}
