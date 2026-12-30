package com.trackr.core.data.route

import com.trackr.core.data.repository.AmapRouteGateway
import com.trackr.core.model.DepartureTimeOption
import com.trackr.core.network.remote.amap.AmapTransitApiClient
import com.trackr.core.network.remote.common.createTrackrHttpClient
import com.trackr.core.testing.FakeAmapKeyRepository
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.*

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
class WebAmapRouteGatewayTest {
    @Test
    fun missingKeyOrConsentNeverSendsRequest() = runTest {
        val http = createTrackrHttpClient(engine = MockEngine { error("Unexpected network request") })
        try {
            val keys = FakeAmapKeyRepository()
            val gateway: AmapRouteGateway = WebAmapRouteGateway(AmapTransitApiClient(http), keys)
            assertFalse(gateway.isConfigured())
            assertTrue(gateway.searchTips("人民广场", "上海", null).isFailure)
            keys.setPrivacyConsent(true)
            assertTrue(gateway.planTransit("121,31", "122,32", "A", "B", "上海", null).isFailure)
            keys.setWebKey("test-web-key")
            keys.setPrivacyConsent(false)
            assertTrue(gateway.isConfigured())
            assertTrue(gateway.searchTips("人民广场", "上海", null).isFailure)
        } finally { http.close() }
    }

    @Test
    fun configuredGatewayPassesCityAndLocationToWebClient() = runTest {
        val http = createTrackrHttpClient(engine = MockEngine { request ->
            assertEquals("restapi.amap.com", request.url.host)
            assertEquals("test-web-key", request.url.parameters["key"])
            assertEquals("上海", request.url.parameters["city"])
            assertEquals("人民广场", request.url.parameters["keywords"])
            assertEquals("121.470000,31.230000", request.url.parameters["location"])
            respond("""{"status":"1","tips":[]}""", headers = headersOf(HttpHeaders.ContentType, "application/json"))
        })
        try {
            val keys = FakeAmapKeyRepository(webKey = "test-web-key").also { it.setPrivacyConsent(true) }
            val gateway: AmapRouteGateway = WebAmapRouteGateway(AmapTransitApiClient(http), keys)
            assertEquals(emptyList(), gateway.searchTips("人民广场", "上海", "121.47,31.23").getOrThrow())
        } finally { http.close() }
    }

    @Test
    fun configuredGatewayPlanTransit_scheduledInjectsDateAndTime_withWebKeyOnly() = runTest {
        val http = createTrackrHttpClient(engine = MockEngine { request ->
            assertEquals("restapi.amap.com", request.url.host)
            assertEquals("test-web-key", request.url.parameters["key"])
            assertEquals("2026-12-25", request.url.parameters["date"])
            assertEquals("08:30", request.url.parameters["time"])
            assertEquals("0", request.url.parameters["nightflag"])
            respond(
                """{"status":"1","route":{"transits":[]}}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json")
            )
        })
        try {
            val keys = FakeAmapKeyRepository(webKey = "test-web-key").also { it.setPrivacyConsent(true) }
            val gateway: AmapRouteGateway = WebAmapRouteGateway(AmapTransitApiClient(http), keys)
            val epoch = LocalDateTime(2026, 12, 25, 8, 30)
                .toInstant(TimeZone.of("Asia/Shanghai"))
                .toEpochMilliseconds()
            val result = gateway.planTransit(
                originLngLat = "121.1,31.1",
                destinationLngLat = "121.2,31.2",
                originName = "A",
                destName = "B",
                cityName = "上海",
                cityd = null,
                departureTime = DepartureTimeOption.Scheduled(epoch)
            )
            assertTrue(result.isSuccess)
        } finally { http.close() }
    }

    @Test
    fun configuredGatewayPlanTransit_nowOmitsDateAndTime() = runTest {
        val http = createTrackrHttpClient(engine = MockEngine { request ->
            assertNull(request.url.parameters["date"])
            assertNull(request.url.parameters["time"])
            assertEquals("test-web-key", request.url.parameters["key"])
            respond(
                """{"status":"1","route":{"transits":[]}}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json")
            )
        })
        try {
            val keys = FakeAmapKeyRepository(webKey = "test-web-key").also { it.setPrivacyConsent(true) }
            val gateway: AmapRouteGateway = WebAmapRouteGateway(AmapTransitApiClient(http), keys)
            val result = gateway.planTransit(
                originLngLat = "121.1,31.1",
                destinationLngLat = "121.2,31.2",
                originName = "A",
                destName = "B",
                cityName = "上海",
                cityd = null,
                departureTime = DepartureTimeOption.Now
            )
            assertTrue(result.isSuccess)
        } finally { http.close() }
    }
}
