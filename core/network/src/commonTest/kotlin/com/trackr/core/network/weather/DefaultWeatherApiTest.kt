package com.trackr.core.network.weather

import com.trackr.core.network.testing.MockReply
import com.trackr.core.network.testing.mockHttpClient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 等价接口层：方法到上游请求的映射、高德配置开关与回退。 */
class DefaultWeatherApiTest {

    private val weatherJson = """{"status":"ok","api_version":"v2.5","api_status":"ok","timezone":"Asia/Shanghai","tzshift":28800,"server_time":1797351077,"result":{"realtime":{"temperature":1.2,"skycon":"CLOUDY"}}}"""
    private val lifeJson = """{"status":"ok","result":{"SportIndex":[{"datetime":"2026-12-16T00:00+08:00","level":3,"desc":"较适宜","detail":"适量运动"}]}}"""
    private val vehicleJson = """{"status":"ok","result":[{"cityName":"西安","date":"2026-12-16","limits":[]}]}"""
    private val coordJson = """{"status":"ok","address":"长安区"}"""
    private val amapRegeoJson = """{"status":"1","info":"OK","infocode":"10000","regeocode":{"formatted_address":"陕西省西安市长安区","addressComponent":{"province":"陕西省","city":"西安市","district":"长安区"}}}"""
    private val amapConvertJson = """{"status":"1","info":"OK","infocode":"10000","locations":"108.970713,34.075428"}"""

    private fun targetOf(body: String): String =
        Json.parseToJsonElement(body).jsonObject.getValue("url").jsonPrimitive.content

    @Test
    fun report_vehicleLimit_and_coord2text_routeToCaiyun() = runBlocking {
        val targets = mutableListOf<String>()
        val api = DefaultWeatherApi(
            http = mockHttpClient { request ->
                when {
                    request.url == "https://h5.caiyunapp.com/api/ticket" -> MockReply("""{"ticket":"t"}""")
                    request.url.startsWith("https://h5.caiyunapp.com/api/?ticket=") -> {
                        val target = targetOf(request.body)
                        targets += target
                        when {
                            "v2.5/" in target && "/weather" in target -> MockReply(weatherJson)
                            "lifeindex" in target -> MockReply(lifeJson)
                            "vehicle_limit" in target -> MockReply(vehicleJson)
                            else -> error("unexpected target: $target")
                        }
                    }
                    request.url.startsWith("https://caiyunapp.com/fcgi-bin/v1/coord2text.py") -> {
                        targets += request.url
                        MockReply(coordJson)
                    }
                    else -> error("unexpected request: ${request.url}")
                }
            },
            config = WeatherConfig.NONE,
            cityCatalog = CityCatalog.EMPTY,
        )

        val report = api.report(108.96799, 34.073274)
        assertEquals(1.2, report.weather.result.realtime.temperature)
        assertEquals("较适宜", report.lifeIndices.result.entriesOf("SportIndex").single().desc)

        val vehicle = api.vehicleLimit(108.96799, 34.073274)
        assertEquals("西安", vehicle.result.single().cityName)

        val address = api.coord2text(108.96799, 34.073274)
        assertEquals("长安区", address)

        assertTrue(targets.any { it.contains("v2.5/<t2.5>/108.96799,34.073274/weather") })
        assertTrue(targets.any { it.contains("v1/lifeindex") })
        assertTrue(targets.any { it.contains("https://api.caiyunapp.com/v1/vehicle_limit?lng=108.96799&lat=34.073274&token=<t1>") })
        assertTrue(targets.any { it.endsWith("coord2text.py?latlng=34.073274,108.96799") })
        assertFalse(api.isAmapConfigured)
    }

    @Test
    fun locationName_withoutAmapKey_usesCoord2textOnly() = runBlocking {
        val urls = mutableListOf<String>()
        val api = DefaultWeatherApi(
            http = mockHttpClient { request ->
                urls += request.url
                MockReply(coordJson)
            },
            config = WeatherConfig.NONE,
            cityCatalog = CityCatalog.EMPTY,
        )

        val resolved = api.locationName(108.96799, 34.073274)

        assertEquals("caiyun", resolved.source)
        assertEquals("长安区", resolved.address)
        assertEquals(1, urls.size)
        assertTrue(urls.single().startsWith("https://caiyunapp.com/fcgi-bin/v1/coord2text.py"))
    }

    @Test
    fun locationName_withAmapKey_convertsThenRegeos_andFallsBackWhenAmapFails() = runBlocking {
        val urls = mutableListOf<String>()
        var amapStatus = "1"
        val api = DefaultWeatherApi(
            http = mockHttpClient { request ->
                when {
                    request.url.startsWith("https://restapi.amap.com/v3/assistant/coordinate/convert") -> {
                        urls += request.url
                        if (amapStatus == "1") MockReply(amapConvertJson) else MockReply("""{"status":"0","info":"INVALID_USER_SCODE","infocode":"10008"}""")
                    }
                    request.url.startsWith("https://restapi.amap.com/v3/geocode/regeo") -> {
                        urls += request.url
                        MockReply(amapRegeoJson)
                    }
                    request.url.startsWith("https://caiyunapp.com/fcgi-bin/v1/coord2text.py") -> {
                        urls += request.url
                        MockReply(coordJson)
                    }
                    else -> error("unexpected request: ${request.url}")
                }
            },
            config = WeatherConfig(amapKey = "test-key", amapJscode = "test-jscode"),
            cityCatalog = CityCatalog.EMPTY,
        )

        assertTrue(api.isAmapConfigured)
        val ok = api.locationName(108.96799, 34.073274)
        assertEquals("amap", ok.source)
        assertEquals("长安区", ok.address)
        assertEquals("陕西省西安市长安区", ok.fullAddress)
        assertTrue(urls[0].contains("key=test-key"))
        assertTrue(urls[0].contains("jscode=test-jscode"))
        assertTrue(urls[1].contains("location=108.970713%2C34.075428") || urls[1].contains("location=108.970713,34.075428"))

        urls.clear()
        amapStatus = "0"
        val fallback = api.locationName(108.96799, 34.073274)
        assertEquals("caiyun", fallback.source)
        assertEquals("长安区", fallback.address)
        assertTrue(urls.any { it.contains("restapi.amap.com") })
        assertTrue(urls.last().startsWith("https://caiyunapp.com/fcgi-bin/v1/coord2text.py"))
    }

    @Test
    fun amapDirectEndpoints_workWhenConfigured_andThrowConfigurationWhenMissing() = runBlocking {
        val api = DefaultWeatherApi(
            http = mockHttpClient { request ->
                when {
                    request.url.startsWith("https://restapi.amap.com/v3/geocode/regeo") -> MockReply(amapRegeoJson)
                    request.url.startsWith("https://restapi.amap.com/v3/assistant/coordinate/convert") -> MockReply(amapConvertJson)
                    else -> error("unexpected request: ${request.url}")
                }
            },
            config = WeatherConfig(amapKey = "k"),
            cityCatalog = CityCatalog.EMPTY,
        )
        val regeo = api.amapRegeo(108.96799, 34.073274, extensions = "all")
        assertEquals("长安区", regeo.address)
        assertEquals(listOf(AmapCoordinate(108.970713, 34.075428)), api.amapConvert(108.96799, 34.073274, "baidu"))

        val unconfigured = DefaultWeatherApi(
            http = mockHttpClient { error("no request expected") },
            config = WeatherConfig.NONE,
            cityCatalog = CityCatalog.EMPTY,
        )
        assertFailsWith<WeatherException.Configuration> { unconfigured.amapRegeo(108.9, 34.0) }
        assertFailsWith<WeatherException.Configuration> { unconfigured.amapConvert(108.9, 34.0) }
        Unit
    }

    @Test
    fun weatherAndLifeIndices_routeSeparatelyToCaiyun() = runBlocking {
        val targets = mutableListOf<String>()
        val api = DefaultWeatherApi(
            http = mockHttpClient { request ->
                when {
                    request.url == "https://h5.caiyunapp.com/api/ticket" -> MockReply("""{"ticket":"t"}""")
                    request.url.startsWith("https://h5.caiyunapp.com/api/?ticket=") -> {
                        val target = targetOf(request.body)
                        targets += target
                        when {
                            "v2.5/" in target && "/weather" in target -> MockReply(weatherJson)
                            "lifeindex" in target -> MockReply(lifeJson)
                            else -> error("unexpected target: $target")
                        }
                    }
                    else -> error("unexpected request: ${request.url}")
                }
            },
            config = WeatherConfig.NONE,
            cityCatalog = CityCatalog.EMPTY,
        )

        val weather = api.weather(108.96799, 34.073274)
        assertEquals(1.2, weather.result.realtime.temperature)

        val life = api.lifeIndices(108.96799, 34.073274)
        assertEquals("较适宜", life.result.entriesOf("SportIndex").single().desc)
        assertEquals(2, targets.size)
        assertTrue(targets.any { it.contains("v2.5/<t2.5>/108.96799,34.073274/weather") })
        assertTrue(targets.any { it.contains("v1/lifeindex/?token=<t1>&lng=108.96799&lat=34.073274") })
    }

    @Test
    fun starpluckerGeo_endpointsRouteToHttpsReadonlyHost() = runBlocking {
        val urls = mutableListOf<String>()
        val api = DefaultWeatherApi(
            http = mockHttpClient { request ->
                urls += request.url
                when (request.encodedPath) {
                    "/v3/geo/geocode" -> MockReply(
                        """{"items":[{"name":"滴道区","latitude":45.349068,"longitude":130.844193}]}""",
                    )
                    "/v3/geo/reverse" -> MockReply("""{"name":"滴道区","address":"黑龙江省 鸡西市 滴道区"}""")
                    else -> error("unexpected request: ${request.url}")
                }
            },
            config = WeatherConfig.NONE,
            cityCatalog = CityCatalog.EMPTY,
        )

        val places = api.searchGeo("滴道", limit = 5)
        val reverse = api.reverseGeo(130.844193, 45.349068)

        assertEquals("滴道区", places.single().name)
        assertEquals(45.349068, places.single().latitude)
        assertEquals("滴道区", reverse?.name)
        assertEquals("黑龙江省 鸡西市 滴道区", reverse?.address)
        assertEquals(2, urls.size)
        assertTrue(urls.all { it.startsWith("https://starplucker.cyapi.cn/v3/geo/") })
    }

    @Test
    fun cities_returnsBundledCatalogWithoutNetwork() = runBlocking {
        val catalog = CityCatalog(
            listOf(
                WeatherCity("027", "北京", "BeiJing", "北京", 39.9223, 116.383027, true),
                WeatherCity("076", "西安", "XiAn", "陕西", 34.341574, 108.93977, true),
            )
        )
        val api = DefaultWeatherApi(
            http = mockHttpClient { error("no request expected") },
            config = WeatherConfig.NONE,
            cityCatalog = catalog,
        )
        assertEquals(2, api.cities().size)
        assertEquals("西安", api.cities()[1].name)
    }
}
