package com.trackr.core.network.weather

import com.trackr.core.network.testing.MockReply
import com.trackr.core.network.testing.mockHttpClient
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Starplucker 只读地理编码客户端：正向 / 逆向 URL、抓包载荷解析与白名单 / 异常处理。 */
class StarpluckerGeoClientTest {

    // 真实抓包载荷：正向候选区县 + 逆向区县名
    private val geocodeJson = """{"items":[{"name":"滴道区","latitude":45.349068,"longitude":130.844193}]}"""
    private val reverseJson = """{"name":"滴道区","address":"黑龙江省 鸡西市 滴道区"}"""

    @Test
    fun geocode_requestsHttpsReadonlyPathWithKeywordLimitAndLang_andParsesItems() = runBlocking {
        val urls = mutableListOf<String>()
        val client = StarpluckerGeoClient(
            http = mockHttpClient { request ->
                urls += request.url
                assertEquals("GET", request.data.method.value)
                assertEquals("/v3/geo/geocode", request.encodedPath)
                MockReply(geocodeJson)
            },
        )

        val places = client.geocode("鸡西 滴道")

        val parsed = io.ktor.http.Url(urls.single())
        assertEquals("https", parsed.protocol.name)
        assertEquals("starplucker.cyapi.cn", parsed.host)
        assertEquals("/v3/geo/geocode", parsed.encodedPath)
        assertEquals("鸡西 滴道", parsed.parameters["keyword"])
        assertEquals("5", parsed.parameters["limit"])
        assertEquals("zh_CN", parsed.parameters["lang"])
        val place = places.single()
        assertEquals("滴道区", place.name)
        assertEquals(45.349068, place.latitude)
        assertEquals(130.844193, place.longitude)
        assertTrue(place.hasCoordinates)
    }

    @Test
    fun reverse_requestsLatitudeBeforeLongitude_andParsesDistrictNameAndAddress() = runBlocking {
        val urls = mutableListOf<String>()
        val client = StarpluckerGeoClient(
            http = mockHttpClient { request ->
                urls += request.url
                assertEquals("GET", request.data.method.value)
                assertEquals("/v3/geo/reverse", request.encodedPath)
                MockReply(reverseJson)
            },
        )

        val place = client.reverse(longitude = 130.844193, latitude = 45.349068)

        val parsed = io.ktor.http.Url(urls.single())
        assertEquals("https", parsed.protocol.name)
        assertEquals("starplucker.cyapi.cn", parsed.host)
        assertEquals("/v3/geo/reverse", parsed.encodedPath)
        assertEquals("45.349068", parsed.parameters["latitude"])
        assertEquals("130.844193", parsed.parameters["longitude"])
        assertEquals("zh_CN", parsed.parameters["lang"])
        assertTrue(urls.single().contains("latitude=45.349068&longitude=130.844193&lang=zh_CN"))
        assertEquals("滴道区", place?.name)
        assertEquals("黑龙江省 鸡西市 滴道区", place?.address)
    }

    @Test
    fun emptyItemsAndBlankReverse_degradeToEmptyOrNull() = runBlocking {
        val emptyClient = StarpluckerGeoClient(
            http = mockHttpClient { request ->
                if (request.encodedPath == "/v3/geo/geocode") MockReply("""{"items":[]}""")
                else MockReply("""{"name":"","address":""}""")
            },
        )
        assertTrue(emptyClient.geocode("滴道").isEmpty())
        assertNull(emptyClient.reverse(130.84, 45.34))
    }

    @Test
    fun invalidItems_areFilteredOut() = runBlocking {
        val client = StarpluckerGeoClient(
            http = mockHttpClient {
                MockReply(
                    """{"items":[
                        {"name":"滴道区","latitude":45.349068,"longitude":130.844193},
                        {"name":"","latitude":45.0,"longitude":130.0},
                        {"name":"缺坐标"},
                        {"name":"越界","latitude":999.0,"longitude":130.0}
                    ]}""",
                )
            },
        )
        assertEquals(listOf("滴道区"), client.geocode("滴道").map { it.name })
    }

    @Test
    fun httpError_throwsHttpException_andNonJsonThrowsApiException() = runBlocking {
        val httpError = StarpluckerGeoClient(http = mockHttpClient { MockReply("gateway", 503) })
        val error = assertFailsWith<WeatherException.Http> { httpError.geocode("滴道") }
        assertEquals(503, error.status)

        val nonJson = StarpluckerGeoClient(http = mockHttpClient { MockReply("<html>bad gateway</html>") })
        val apiError = assertFailsWith<WeatherException.Api> { nonJson.geocode("滴道") }
        assertEquals("invalid_json", apiError.status)
    }

    @Test
    fun invalidCoordinatesOrBlankKeyword_throwBeforeAnyRequest() = runBlocking {
        var requested = false
        val client = StarpluckerGeoClient(
            http = mockHttpClient {
                requested = true
                MockReply("{}")
            },
        )
        assertFailsWith<IllegalArgumentException> { client.geocode("  ") }
        assertFailsWith<IllegalArgumentException> { client.geocode("滴道", limit = 0) }
        assertFailsWith<IllegalArgumentException> { client.reverse(181.0, 45.0) }
        assertFailsWith<IllegalArgumentException> { client.reverse(130.0, -91.0) }
        assertEquals(false, requested)
    }

    @Test
    fun nonWhitelistedBaseUrl_isRejectedBeforeSending() = runBlocking {
        var requested = false
        val evil = StarpluckerGeoClient(
            http = mockHttpClient {
                requested = true
                MockReply(geocodeJson)
            },
            baseUrl = "https://gather.colorfulclouds.net",
        )
        val error = assertFailsWith<WeatherException.Api> { evil.geocode("滴道") }
        assertEquals("host_not_allowed", error.status)
        assertEquals(false, requested)

        val otherPath = StarpluckerGeoClient(
            http = mockHttpClient {
                requested = true
                MockReply(geocodeJson)
            },
            baseUrl = "https://starplucker.cyapi.cn/v3/user",
        )
        assertEquals(
            "host_not_allowed",
            assertFailsWith<WeatherException.Api> { otherPath.geocode("滴道") }.status,
        )
        assertEquals(false, requested)
    }
}
