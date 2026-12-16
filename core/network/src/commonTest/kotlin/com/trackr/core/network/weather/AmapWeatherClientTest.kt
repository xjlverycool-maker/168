package com.trackr.core.network.weather

import com.trackr.core.network.testing.MockReply
import com.trackr.core.network.testing.mockHttpClient
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 高德 Web 服务客户端：参数、key/jscode、数组字段解析、status=0 错误与未配置保护。 */
class AmapWeatherClientTest {

    private val regeoJson = """
        {"status":"1","info":"OK","infocode":"10000","regeocode":{
          "formatted_address":"陕西省西安市长安区韦曲街道",
          "addressComponent":{"province":"陕西省","city":"西安市","district":"长安区","adcode":"610116"}}}
    """.trimIndent()

    private val convertJson = """{"status":"1","info":"OK","infocode":"10000","locations":"108.970713,34.075428;108.9,34.0"}"""

    @Test
    fun regeo_sendsKeyJscodeAndCoordinates_andReturnsDistrictLabel() = runBlocking {
        var requested: String? = null
        val client = AmapWeatherClient(
            http = mockHttpClient { request ->
                requested = request.url
                assertEquals("GET", request.data.method.value)
                MockReply(regeoJson)
            },
            keyProvider = { "test-amap-key" },
            jscodeProvider = { "test-jscode" },
        )

        assertTrue(client.isConfigured)
        val result = client.regeo(108.96799, 34.073274, extensions = "all")

        val url = requested!!
        assertTrue(url.startsWith("https://restapi.amap.com/v3/geocode/regeo?"), url)
        assertTrue("key=test-amap-key" in url)
        assertTrue("jscode=test-jscode" in url)
        assertTrue("location=108.96799%2C34.073274" in url || "location=108.96799,34.073274" in url, url)
        assertTrue("extensions=all" in url)
        assertTrue("s=rsv3" in url)
        assertTrue("language=zh_cn" in url)
        assertTrue("output=json" in url)
        assertEquals("长安区", result.address)
        assertEquals("陕西省西安市长安区韦曲街道", result.formattedAddress)
    }

    @Test
    fun regeo_cityAsArray_fallsBackToFormattedAddress() = runBlocking {
        val json = """{"status":"1","regeocode":{"formatted_address":"北京市东城区","addressComponent":{"province":"北京市","city":[],"district":""}}}"""
        val client = AmapWeatherClient(
            http = mockHttpClient { MockReply(json) },
            keyProvider = { "key" },
        )
        val result = client.regeo(116.4, 39.9)
        assertEquals("北京市", result.address)
    }

    @Test
    fun convertCoordinates_defaultsToGps_andParsesLocations() = runBlocking {
        var requested: String? = null
        val client = AmapWeatherClient(
            http = mockHttpClient { request ->
                requested = request.url
                MockReply(convertJson)
            },
            keyProvider = { "test-amap-key" },
        )

        val coordinates = client.convertCoordinates(108.96799, 34.073274)

        assertTrue(requested!!.startsWith("https://restapi.amap.com/v3/assistant/coordinate/convert?"))
        assertTrue("coordsys=gps" in requested!!)
        assertTrue("locations=108.96799%2C34.073274" in requested!! || "locations=108.96799,34.073274" in requested!!)
        assertTrue("jscode=" !in requested!!)
        assertEquals(listOf(AmapCoordinate(108.970713, 34.075428), AmapCoordinate(108.9, 34.0)), coordinates)
    }

    @Test
    fun parseAmapLocations_skipsMalformedParts() {
        assertEquals(emptyList(), AmapWeatherClient.parseAmapLocations(null))
        assertEquals(emptyList(), AmapWeatherClient.parseAmapLocations(""))
        assertEquals(
            listOf(AmapCoordinate(108.97, 34.07)),
            AmapWeatherClient.parseAmapLocations("108.97,34.07;bad;1,2,3;,"),
        )
    }

    @Test
    fun notConfigured_throwsConfiguration_withoutRequest() = runBlocking {
        var called = false
        val client = AmapWeatherClient(
            http = mockHttpClient { called = true; MockReply("{}") },
            keyProvider = { "   " },
        )
        assertFalse(client.isConfigured)
        assertFailsWith<WeatherException.Configuration> { client.regeo(108.9, 34.0) }
        assertFailsWith<WeatherException.Configuration> { client.convertCoordinates(108.9, 34.0) }
        assertFalse(called)
    }

    @Test
    fun statusZero_throwsApiException_withInfoAndInfocode() = runBlocking {
        val client = AmapWeatherClient(
            http = mockHttpClient { MockReply("""{"status":"0","info":"INVALID_USER_SCODE","infocode":"10008"}""") },
            keyProvider = { "bad-key" },
        )
        val error = assertFailsWith<WeatherException.Api> { client.regeo(108.9, 34.0) }
        assertEquals("INVALID_USER_SCODE", error.status)
        assertTrue(error.message!!.contains("10008"))
    }

    @Test
    fun httpError_throwsHttpException() = runBlocking {
        val client = AmapWeatherClient(
            http = mockHttpClient { MockReply("bad gateway", 502) },
            keyProvider = { "key" },
        )
        val error = assertFailsWith<WeatherException.Http> { client.convertCoordinates(108.9, 34.0) }
        assertEquals(502, error.status)
    }

    @Test
    fun nonJsonResponse_throwsApiException() = runBlocking {
        val client = AmapWeatherClient(
            http = mockHttpClient { MockReply("<html>oops</html>") },
            keyProvider = { "key" },
        )
        val error = assertFailsWith<WeatherException.Api> { client.regeo(108.9, 34.0) }
        assertEquals("invalid_json", error.status)
    }
}
