package com.trackr.core.network.weather

import com.trackr.core.network.testing.MockReply
import com.trackr.core.network.testing.mockHttpClient
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 定位名称解析：高德优先，失败 / 未配置时回退彩云 coord2text。 */
class WeatherLocationResolverTest {

    private val convertJson = """{"status":"1","locations":"108.970713,34.075428"}"""
    private val regeoJson = """
        {"status":"1","regeocode":{"formatted_address":"陕西省西安市长安区韦曲街道",
          "addressComponent":{"province":"陕西省","city":"西安市","district":"长安区"}}}
    """.trimIndent()


    @Test
    fun amapConfigured_success_returnsAmapLabelWithoutCaiyunFallback() = runBlocking {
        var caiyunCalled = false
        val http = mockHttpClient { request ->
            when {
                "coordinate/convert" in request.url -> MockReply(convertJson)
                "/v3/geocode/regeo" in request.url -> {
                    assertEquals("108.970713,34.075428", request.queryParameter("location"))
                    MockReply(regeoJson)
                }
                "coord2text" in request.url -> {
                    caiyunCalled = true
                    MockReply("""{"status":"ok","address":"不应使用"}""")
                }
                else -> error("unexpected: ${request.url}")
            }
        }
        val amap = AmapWeatherClient(http, keyProvider = { "key" })
        val caiyun = CaiyunWeatherClient(http, nowSeconds = { 0 })
        var fallbackCalls = 0
        val resolver = WeatherLocationResolver(caiyun, amap) { fallbackCalls += 1 }

        val result = resolver.resolve(108.96799, 34.073274)

        assertEquals("长安区", result.address)
        assertEquals("amap", result.source)
        assertEquals("陕西省西安市长安区韦曲街道", result.fullAddress)
        assertFalse(caiyunCalled)
        assertEquals(0, fallbackCalls)
    }

    @Test
    fun amapFailure_fallsBackToCaiyunCoord2Text() = runBlocking {
        val http = mockHttpClient { request ->
            when {
                "coordinate/convert" in request.url -> MockReply("""{"status":"0","info":"INVALID_USER_SCODE","infocode":"10008"}""")
                "coord2text" in request.url -> {
                    assertEquals("34.073274,108.96799", request.queryParameter("latlng"))
                    MockReply("""{"status":"ok","address":"长安区"}""")
                }
                else -> error("unexpected: ${request.url}")
            }
        }
        val resolver = WeatherLocationResolver(
            caiyun = CaiyunWeatherClient(http, nowSeconds = { 0 }),
            amap = AmapWeatherClient(http, keyProvider = { "bad-key" }),
            onAmapFallback = { assertTrue(it is WeatherException.Api) },
        )

        val result = resolver.resolve(108.96799, 34.073274)

        assertEquals("长安区", result.address)
        assertEquals("caiyun", result.source)
        assertEquals(null, result.fullAddress)
    }

    @Test
    fun amapRegeoEmptyAddress_fallsBackToCaiyun() = runBlocking {
        var caiyunCalled = false
        val http = mockHttpClient { request ->
            when {
                "coordinate/convert" in request.url -> MockReply(convertJson)
                "/v3/geocode/regeo" in request.url -> MockReply("""{"status":"1","regeocode":{"formatted_address":"","addressComponent":{}}}""")
                "coord2text" in request.url -> {
                    caiyunCalled = true
                    MockReply("""{"status":"ok","address":"碑林区"}""")
                }
                else -> error("unexpected: ${request.url}")
            }
        }
        val resolver = WeatherLocationResolver(
            caiyun = CaiyunWeatherClient(http, nowSeconds = { 0 }),
            amap = AmapWeatherClient(http, keyProvider = { "key" }),
        )

        val result = resolver.resolve(108.96799, 34.073274)

        assertEquals("碑林区", result.address)
        assertEquals("caiyun", result.source)
        assertTrue(caiyunCalled)
    }

    @Test
    fun amapNotConfigured_goesStraightToCaiyun() = runBlocking {
        var amapCalled = false
        val http = mockHttpClient { request ->
            when {
                "restapi.amap.com" in request.url -> {
                    amapCalled = true
                    error("should not call amap")
                }
                "coord2text" in request.url -> MockReply("""{"status":"ok","address":"雁塔区"}""")
                else -> error("unexpected: ${request.url}")
            }
        }
        val resolver = WeatherLocationResolver(
            caiyun = CaiyunWeatherClient(http, nowSeconds = { 0 }),
            amap = AmapWeatherClient(http, keyProvider = { "" }),
        )

        val result = resolver.resolve(108.96799, 34.073274)

        assertEquals("雁塔区", result.address)
        assertEquals("caiyun", result.source)
        assertFalse(amapCalled)
    }
}
