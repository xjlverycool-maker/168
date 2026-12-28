package com.trackr.core.network.weather

import com.trackr.core.network.testing.HitCounter
import com.trackr.core.network.testing.MockReply
import com.trackr.core.network.testing.MockRequest
import com.trackr.core.network.testing.mockHttpClient
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 彩云 H5 客户端：ticket 缓存、401 刷新重试、天气/生活指数/限行/coord2text 的请求与错误处理。 */
class CaiyunWeatherClientTest {

    private val weatherJson = """
        {"status":"ok","api_version":"v2.5","api_status":"ok","tzshift":28800,"timezone":"Asia/Shanghai",
        "server_time":1797351077,"location":[108.96799,34.073274],
        "result":{
          "alert":{"status":"ok","content":[{"title":"长安区气象台发布道路结冰黄色预警","description":"注意道路结冰","source":"长安区气象台","status":"黄色"}]},
          "realtime":{"temperature":-0.83,"apparent_temperature":-3.3,"humidity":0.83,"skycon":"LIGHT_SNOW","visibility":9.54,
            "wind":{"speed":3.83,"direction":310.43},
            "air_quality":{"aqi":{"chn":102,"usa":153},"description":{"chn":"轻度污染","usa":"中度污染"}}},
          "hourly":{"description":"今天有雪",
            "temperature":[{"datetime":"2026-12-15T23:00+08:00","value":-0.15},{"datetime":"2026-12-16T00:00+08:00","value":-0.55}],
            "skycon":[{"datetime":"2026-12-15T23:00+08:00","value":"LIGHT_SNOW"}],
            "precipitation":[{"datetime":"2026-12-15T23:00+08:00","value":0.3}]},
          "daily":{"temperature":[{"date":"2026-12-15T00:00+08:00","max":0.05,"min":-2.3,"avg":-0.98},
            {"date":"2026-12-16T00:00+08:00","max":1.0,"min":-3.0,"avg":-1.0}],
            "skycon":[{"date":"2026-12-15T00:00+08:00","value":"LIGHT_SNOW"},{"date":"2026-12-16T00:00+08:00","value":"CLOUDY"}]},
          "forecast_keypoint":"空气不太好，在室内休息休息吧"}}
    """.trimIndent()

    private val lifeJson = """
        {"status":"ok","result":{
          "SportIndex":[{"datetime":"2026-12-16T00:00+08:00","level":6,"desc":"不建议","detail":"空气轻度污染"}],
          "UltravioletIndex":[{"datetime":"2026-12-16T00:00+08:00","level":1,"desc":"最弱","detail":"不需要采取防护措施"}],
          "CarWashingIndex":[{"datetime":"2026-12-16T00:00+08:00","level":3,"desc":"较不适宜","detail":"天气较差"}],
          "meta":{"created_at":1797350628}}}
    """.trimIndent()

    private val vehicleJson = """
        {"status":"ok","result":[
          {"cityName":"西安","date":"2026-12-16","limits":[{"limitType":"1","limitArea":"绕城高速以内","limitTime":"工作日7:00—20:00","limitRule":"详细规则","limitNumber":"3,8"}]},
          {"cityName":"西安","date":"2026-12-17","limits":[]}]}
    """.trimIndent()

    private class Recorder {
        private val lock = SynchronizedObject()
        private val items = mutableListOf<Pair<MockRequest, String>>()
        fun add(request: MockRequest) = synchronized(lock) { items += request to request.body }
        fun snapshot(): List<Pair<MockRequest, String>> = synchronized(lock) { items.toList() }
    }

    private fun targetOf(body: String): String =
        Json.parseToJsonElement(body).jsonObject.getValue("url").jsonPrimitive.content

    private fun recordedTargets(recorder: Recorder): List<String> =
        recorder.snapshot().mapNotNull { (request, body) ->
            if (request.encodedPath == "/api/") targetOf(body) else null
        }

    private fun assertTicketRequest(request: MockRequest) {
        assertEquals("POST", request.data.method.value)
        assertEquals("https://caiyunapp.com", request.header("origin"))
        assertEquals("https://caiyunapp.com/", request.header("referer"))
        assertEquals("com.trackr.app", request.header("x-requested-with"))
        assertTrue(request.header("user-agent")?.contains("Trackr") != true)
    }

    @Test
    fun getWeatherReport_fetchesTicketOnce_thenWeatherAndLifeIndicesInParallel() = runBlocking {
        val calls = HitCounter()
        val recorder = Recorder()
        val client = CaiyunWeatherClient(
            http = mockHttpClient { request ->
                recorder.add(request)
                when {
                    request.url == "https://h5.caiyunapp.com/api/ticket" -> {
                        calls.hit("ticket")
                        assertTicketRequest(request)
                        MockReply("""{"ticket":"test-ticket"}""")
                    }
                    request.url.startsWith("https://h5.caiyunapp.com/api/?ticket=") -> {
                        calls.hit("proxy")
                        assertEquals("test-ticket", request.queryParameter("ticket"))
                        assertEquals("ticket=test-ticket", request.header("cookie"))
                        assertEquals("https://h5.caiyunapp.com", request.header("origin"))
                        assertEquals("https://h5.caiyunapp.com/h5?source=trackr", request.header("referer"))
                        when (targetOf(request.body)) {
                            "https://api.caiyunapp.com/v2.5/<t2.5>/108.96799,34.073274/weather?dailysteps=16&hourlysteps=120&alert=true&begin=1797264677" -> MockReply(weatherJson)
                            "https://api.caiyunapp.com/v1/lifeindex/?token=<t1>&lng=108.96799&lat=34.073274&fields=SportIndex,RoadConditionIndex,UltravioletIndex,DressingIndex,ColdRiskIndex,TravelIndex,AnglingIndex,CarWashingIndex" -> MockReply(lifeJson)
                            else -> error("unexpected target: ${targetOf(request.body)}")
                        }
                    }
                    else -> error("unexpected request: ${request.url}")
                }
            },
            nowSeconds = { 1797351077L },
        )

        val report = client.getWeatherReport(108.96799, 34.073274)

        assertEquals("ok", report.weather.status)
        assertEquals(-0.83, report.weather.result.realtime.temperature)
        assertEquals("长安区气象台发布道路结冰黄色预警", report.weather.result.alert.content.single().title)
        assertEquals(1, calls.count("ticket"))
        assertEquals(2, calls.count("proxy"))
        assertEquals(2, recordedTargets(recorder).size)
        assertEquals("不建议", report.lifeIndices.result.entriesOf("SportIndex").single().desc)
        assertEquals(3, report.lifeIndices.result.entriesOf("CarWashingIndex").single().level)
        assertTrue(report.lifeIndices.result.entriesOf("TravelIndex").isEmpty())
    }

    @Test
    fun ticket401_refreshesOnceAndRetriesWithFreshTicket() = runBlocking {
        val tickets = HitCounter()
        val proxyTickets = mutableListOf<String>()
        val client = CaiyunWeatherClient(
            http = mockHttpClient { request ->
                when {
                    request.url == "https://h5.caiyunapp.com/api/ticket" -> {
                        tickets.hit("ticket")
                        if (tickets.count("ticket") == 1) MockReply("""{"ticket":"old-ticket"}""")
                        else MockReply("""{"ticket":"new-ticket"}""")
                    }
                    request.encodedPath == "/api/" -> {
                        proxyTickets += request.queryParameter("ticket").orEmpty()
                        if (request.queryParameter("ticket") == "old-ticket") {
                            MockReply("""{"error":"expired"}""", 401)
                        } else {
                            MockReply(weatherJson)
                        }
                    }
                    else -> error("unexpected: ${request.url}")
                }
            },
            nowSeconds = { 1797351077L },
        )

        val weather = client.getWeather(108.96799, 34.073274)

        assertEquals("ok", weather.status)
        assertEquals(2, tickets.count("ticket"))
        assertEquals(listOf("old-ticket", "new-ticket"), proxyTickets)
    }

    @Test
    fun http403_alsoRefreshesTicket() = runBlocking {
        var ticketSeq = 0
        var proxySeq = 0
        val client = CaiyunWeatherClient(
            http = mockHttpClient { request ->
                when {
                    request.url.endsWith("/api/ticket") -> {
                        ticketSeq += 1
                        MockReply("""{"ticket":"t$ticketSeq"}""")
                    }
                    request.encodedPath == "/api/" -> {
                        proxySeq += 1
                        if (proxySeq == 1) MockReply("forbidden", 403) else MockReply(lifeJson)
                    }
                    else -> error("unexpected: ${request.url}")
                }
            },
            nowSeconds = { 1797351077L },
        )

        val life = client.getLifeIndices(108.96799, 34.073274)
        assertEquals("ok", life.status)
        assertEquals(2, ticketSeq)
        assertEquals(2, proxySeq)
    }

    @Test
    fun nonAuthHttpError_doesNotRefreshTicket() = runBlocking {
        var ticketCount = 0
        var proxyCount = 0
        val client = CaiyunWeatherClient(
            http = mockHttpClient { request ->
                when {
                    request.url.endsWith("/api/ticket") -> {
                        ticketCount += 1
                        MockReply("""{"ticket":"test-ticket"}""")
                    }
                    request.encodedPath == "/api/" -> {
                        proxyCount += 1
                        MockReply("server error", 500)
                    }
                    else -> error("unexpected: ${request.url}")
                }
            },
            nowSeconds = { 1797351077L },
        )

        val error = assertFailsWith<WeatherException.Http> { client.getWeather(108.96799, 34.073274) }
        assertEquals(500, error.status)
        assertEquals(1, ticketCount)
        assertEquals(1, proxyCount)
    }

    @Test
    fun apiStatusNotOk_throwsApiException_withoutRetry() = runBlocking {
        var proxyCount = 0
        val client = CaiyunWeatherClient(
            http = mockHttpClient { request ->
                when {
                    request.url.endsWith("/api/ticket") -> MockReply("""{"ticket":"test-ticket"}""")
                    request.encodedPath == "/api/" -> {
                        proxyCount += 1
                        MockReply("""{"status":"error","message":"bad"}""")
                    }
                    else -> error("unexpected: ${request.url}")
                }
            },
            nowSeconds = { 1797351077L },
        )

        val error = assertFailsWith<WeatherException.Api> { client.getVehicleLimit(108.96799, 34.073274) }
        assertEquals("error", error.status)
        assertEquals(1, proxyCount)
    }

    @Test
    fun ticketHttpError_throwsHttpException() = runBlocking {
        val client = CaiyunWeatherClient(
            http = mockHttpClient { MockReply("upstream down", 502) },
            nowSeconds = { 1797351077L },
        )
        val error = assertFailsWith<WeatherException.Http> { client.getWeather(108.96799, 34.073274) }
        assertEquals(502, error.status)
    }

    @Test
    fun ticketMissingField_throwsApiException() = runBlocking {
        val client = CaiyunWeatherClient(
            http = mockHttpClient { MockReply("""{"message":"Ticket is available"}""") },
            nowSeconds = { 1797351077L },
        )
        val error = assertFailsWith<WeatherException.Api> { client.getWeather(108.96799, 34.073274) }
        assertEquals("invalid_ticket", error.status)
    }

    @Test
    fun nonJsonTicketResponse_throwsInvalidJson() = runBlocking {
        val client = CaiyunWeatherClient(
            http = mockHttpClient { MockReply("<html>gateway</html>") },
            nowSeconds = { 1797351077L },
        )
        val error = assertFailsWith<WeatherException.Api> { client.getWeather(108.96799, 34.073274) }
        assertEquals("invalid_json", error.status)
    }

    @Test
    fun getVehicleLimit_usesHttpsTarget_andParsesRules() = runBlocking {
        val recorder = Recorder()
        val client = CaiyunWeatherClient(
            http = mockHttpClient { request ->
                recorder.add(request)
                when {
                    request.url.endsWith("/api/ticket") -> MockReply("""{"ticket":"test-ticket"}""")
                    request.encodedPath == "/api/" -> MockReply(vehicleJson)
                    else -> error("unexpected: ${request.url}")
                }
            },
            nowSeconds = { 1797351077L },
        )

        val payload = client.getVehicleLimit(108.96799, 34.073274)
        assertEquals(
            "https://api.caiyunapp.com/v1/vehicle_limit?lng=108.96799&lat=34.073274&token=<t1>",
            recordedTargets(recorder).single(),
        )
        assertEquals("3,8", payload.result.first().limits.single().limitNumber)
        assertEquals("绕城高速以内", payload.result.first().limits.single().limitArea)
        assertTrue(payload.result[1].limits.isEmpty())
    }

    @Test
    fun reverseGeocode_usesLatLngOrder_andParsesAddress() = runBlocking {
        val urls = mutableListOf<String>()
        val client = CaiyunWeatherClient(
            http = mockHttpClient { request ->
                urls += request.url
                assertEquals("GET", request.data.method.value)
                MockReply("""{"status":"ok","address":" 长安区 "}""")
            },
            nowSeconds = { 1797351077L },
        )

        val address = client.reverseGeocode(108.96799, 34.073274)

        assertEquals("长安区", address)
        assertEquals("https://caiyunapp.com/fcgi-bin/v1/coord2text.py?latlng=34.073274,108.96799", urls.single())
    }

    @Test
    fun reverseGeocode_statusNotOk_throwsApiException() = runBlocking {
        val client = CaiyunWeatherClient(
            http = mockHttpClient { MockReply("""{"status":"failed"}""") },
            nowSeconds = { 1797351077L },
        )
        val error = assertFailsWith<WeatherException.Api> { client.reverseGeocode(108.96799, 34.073274) }
        assertEquals("failed", error.status)
    }

    @Test
    fun invalidCoordinates_throwBeforeAnyRequest() = runBlocking {
        var requested = false
        val client = CaiyunWeatherClient(
            http = mockHttpClient { requested = true; MockReply("{}") },
            nowSeconds = { 1797351077L },
        )
        assertFailsWith<IllegalArgumentException> { client.getWeather(181.0, 34.0) }
        assertFailsWith<IllegalArgumentException> { client.getWeather(108.0, -91.0) }
        assertFailsWith<IllegalArgumentException> { client.reverseGeocode(Double.NaN, 34.0) }
        assertEquals(false, requested)
    }

    @Test
    fun getLifeIndices_parsesFifteenDayEntriesForAllFields() = runBlocking {
        val dates = (16..30).map { day ->
            "2026-12-${day.toString().padStart(2, '0')}T00:00+08:00"
        }
        val sportEntries = dates.joinToString(",") { date ->
            """{"datetime":"$date","level":5,"desc":"适宜","detail":"适度运动"}"""
        }
        val dressingEntries = dates.joinToString(",") { date ->
            """{"datetime":"$date","level":4,"desc":"较冷","detail":"建议穿外套"}"""
        }
        val json = """{"status":"ok","result":{"SportIndex":[$sportEntries],"DressingIndex":[$dressingEntries]}}"""
        var target = ""
        val client = CaiyunWeatherClient(
            http = mockHttpClient { request ->
                when {
                    request.url.endsWith("/api/ticket") -> MockReply("""{"ticket":"t1"}""")
                    request.encodedPath == "/api/" -> {
                        target = targetOf(request.body)
                        MockReply(json)
                    }
                    else -> error("unexpected: ${request.url}")
                }
            },
            nowSeconds = { 0 },
        )

        val life = client.getLifeIndices(108.94, 34.27)

        assertTrue(target.contains("/v1/lifeindex/?token=<t1>"))
        assertTrue(target.contains("lng=108.94&lat=34.27"))
        assertTrue(
            target.contains(
                "fields=SportIndex,RoadConditionIndex,UltravioletIndex,DressingIndex," +
                    "ColdRiskIndex,TravelIndex,AnglingIndex,CarWashingIndex",
            ),
        )
        assertEquals(15, life.result.SportIndex.size)
        assertEquals(15, life.result.DressingIndex.size)
        assertEquals(15, life.result.entriesOf("DressingIndex").size)
        assertEquals("2026-12-16", life.result.SportIndex.first().datetime.take(10))
        assertEquals("2026-12-30", life.result.SportIndex.last().datetime.take(10))
        assertEquals(4, life.result.entriesOf("DressingIndex").first().level)
    }

    @Test
    fun getWeatherReport_lifeIndexFailure_degradesWithoutFailingWeather() = runBlocking {
        val client = CaiyunWeatherClient(
            http = mockHttpClient { request ->
                when {
                    request.url.endsWith("/api/ticket") -> MockReply("""{"ticket":"t1"}""")
                    request.encodedPath == "/api/" -> {
                        val target = targetOf(request.body)
                        if ("lifeindex" in target) {
                            MockReply("""{"status":"error","message":"life index unavailable"}""")
                        } else {
                            MockReply(weatherJson)
                        }
                    }
                    else -> error("unexpected: ${request.url}")
                }
            },
            nowSeconds = { 1797351077L },
        )

        val report = client.getWeatherReport(108.96799, 34.073274)

        assertEquals("ok", report.weather.status)
        assertEquals(-0.83, report.weather.result.realtime.temperature)
        assertEquals("unavailable", report.lifeIndices.status)
        assertTrue(report.lifeIndices.result.entriesOf("SportIndex").isEmpty())
    }

    @Test
    fun coordinateFormatting_matchesJsNumberToString() {
        assertEquals("108.96799", CaiyunWeatherClient.coordinate(108.96799))
        assertEquals("108", CaiyunWeatherClient.coordinate(108.0))
        assertEquals("34.073274", CaiyunWeatherClient.coordinate(34.073274))
    }
}
