package com.trackr.core.network.provider.rule

import com.trackr.core.model.CustomSourceConfig
import com.trackr.core.model.CustomSourceMode
import com.trackr.core.model.TransitCity
import com.trackr.core.network.provider.model.LineDetailRequest
import com.trackr.core.network.provider.model.StopDetailRequest
import com.trackr.core.network.remote.common.createRuleHttpClient
import com.trackr.core.network.testing.MockRequest
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HeadersBuilder
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 规则扩展：车辆请求里的起点预计发车时间（`busesRequest.nextDepartureFromStart`）、
 * 无服务端 ETA 时的站间数组兜底估算（`busesRequest.fallbackEstimate`）、站点名多路径回退、
 * 站点经停线路可选字段缺失，以及预热后收到 Base64 密文的自愈重试。
 */
class RuleBusFallbackTest {

    private val city = TransitCity(cityId = "450900", cityName = "测试市", cityCode = "450900")

    private val baseUrl = "https://ext.example.org"

    private val trafficSegmentsBlock = """
        "trafficSegments": {
          "itemsPath": "${'$'}.speeds[*]",
          "congestionColor": "${'$'}.co",
          "speedMetersPerMin": "${'$'}.speed"
        },
    """.trimIndent()

    private val baseRule = """
        {
          "schemaVersion": 2,
          "name": "兜底估算测试规则",
          "baseUrl": "$baseUrl",
          "coordSystem": { "request": "GCJ02", "response": "GCJ02" },
          "defaultRequest": {
            "method": "POST",
            "url": "{{baseUrl}}/api",
            "warmupUrl": "{{baseUrl}}/",
            "successCheck": { "path": "${'$'}.status", "equals": "1" }
          },
          "endpoints": {
            "cities": { "static": ["450900"] },
            "search": {
              "request": { "form": { "op": "search", "key": "{{keyword}}" } },
              "lines": {
                "itemsPath": "${'$'}.lines[*]",
                "lineId": "${'$'}.id",
                "name": "${'$'}.name"
              }
            },
            "line": {
              "request": { "form": { "op": "line", "line": "{{lineId}}" } },
              "nextDepartureFromStart": "${'$'}.firstDeparture",
              "line": { "lineId": "${'$'}.id", "name": "${'$'}.name" },
              "stops": {
                "itemsPath": "${'$'}.stops[*]",
                "stopId": "${'$'}.id",
                "name": { "path": ["${'$'}.showName", "${'$'}.stationName"] },
                "order": "${'$'}.o",
                "lat": "${'$'}.la",
                "lng": "${'$'}.lo"
              },
              "busesRequest": {
                "request": { "form": { "op": "buses", "line": "{{lineId}}", "target": "{{targetOrder}}" } },
                "nextDepartureFromStart": "${'$'}.planTime",
                $trafficSegmentsBlock
                "fallbackEstimate": {
                  "segmentDistances": { "itemsPath": "${'$'}.distances[*]", "value": "${'$'}.d" },
                  "distanceToNextStop": "${'$'}.toNext",
                  "dwellSecondsPerStop": 30
                },
                "buses": {
                  "itemsPath": "${'$'}.buses[*]",
                  "join": [
                    {
                      "itemsPath": "${'$'}.etaList[*]",
                      "key": "${'$'}.bus",
                      "on": "${'$'}.id",
                      "vars": { "etaMin": "${'$'}.min", "etaDist": "${'$'}.dist" }
                    }
                  ],
                  "busId": "${'$'}.id",
                  "order": "${'$'}.o",
                  "isArrived": { "path": "${'$'}.arrived", "equals": "1" },
                  "lat": "${'$'}.la",
                  "lng": "${'$'}.lo",
                  "distanceToTargetMeters": { "template": "{{etaDist}}" },
                  "etaSeconds": { "template": "{{etaMin}}", "scale": 60, "default": -1 }
                }
              }
            },
            "stop": {
              "request": { "form": { "op": "stop" } },
              "stops": {
                "itemsPath": "${'$'}",
                "stopId": { "template": "{{req.stopName}}" },
                "name": { "template": "{{req.stopName}}" },
                "lines": {
                  "itemsPath": "${'$'}.lines[*]",
                  "line": {
                    "lineId": "${'$'}.id",
                    "name": "${'$'}.name",
                    "firstTime": "${'$'}.beginTime",
                    "lastTime": "${'$'}.endTime",
                    "price": { "path": "${'$'}.comments", "split": "：", "index": 1 }
                  }
                }
              }
            }
          }
        }
    """.trimIndent()

    private fun approvedConfig(ruleJson: String): CustomSourceConfig {
        val result = RuleValidator.inspect(ruleJson)
        val valid = result as? RuleValidationResult.Valid
            ?: error("规则未通过校验：${(result as RuleValidationResult.Invalid).errors}")
        return CustomSourceConfig(
            mode = CustomSourceMode.LOCAL_RULE,
            ruleJson = ruleJson,
            ruleName = valid.inspection.ruleName,
            ruleDigest = valid.inspection.digest,
            approvedHostsCsv = valid.inspection.approvedHostsCsv,
            privacyConfirmed = true
        )
    }

    private fun clientWithHeaders(handler: suspend (MockRequest) -> Triple<String, Int, String?>): HttpClient =
        createRuleHttpClient(
            engine = MockEngine { data ->
                val (body, code, setCookie) = handler(MockRequest(data))
                respond(
                    content = body,
                    status = HttpStatusCode.fromValue(code),
                    headers = HeadersBuilder().apply {
                        append(HttpHeaders.ContentType, "application/json; charset=utf-8")
                        if (setCookie != null) append(HttpHeaders.SetCookie, setCookie)
                    }.build()
                )
            }
        )

    private fun lineBody(firstDeparture: String? = "06:00", showNameStops: Boolean = false): String {
        val stops = (1..12).joinToString(",") { o ->
            val alias = if (showNameStops && o == 1) """"showName":"别名站",""" else ""
            val name = if (showNameStops) "官方站" else "站$o"
            """{"id":"S$o",${alias}"stationName":"$name","o":$o,"la":${22.60 + o * 0.004},"lo":108.30}"""
        }
        val first = if (firstDeparture == null) "" else """"firstDeparture":"$firstDeparture","""
        return """{"status":1,"id":"L1","name":"1路",${first}"stops":[$stops]}"""
    }

    private fun lineHandler(lineJson: String, busesJson: String): suspend (MockRequest) -> Triple<String, Int, String?> = { data ->
        when {
            data.encodedPath == "/" -> Triple("ok", 200, null)
            data.encodedPath == "/api" && data.body.contains("op=line") -> Triple(lineJson, 200, null)
            data.encodedPath == "/api" && data.body.contains("op=buses") -> Triple(busesJson, 200, null)
            else -> Triple("{}", 404, null)
        }
    }

    @Test
    fun `车辆请求返回的起点预计发车时间覆盖主请求值`() = runTest {
        val provider = RuleBasedTransitProvider(
            clientWithHeaders(lineHandler(lineBody("06:00"), """{"status":1,"planTime":"16:50","buses":[]}"""))
        ) { approvedConfig(baseRule) }

        val detail = provider.getLineDetail(city, LineDetailRequest("L1", targetOrder = 10))

        assertEquals("16:50", detail.nextDepartureFromStart)
    }

    @Test
    fun `车辆请求没给起点发车时间时回退到主请求的值`() = runTest {
        val provider = RuleBasedTransitProvider(
            clientWithHeaders(lineHandler(lineBody("06:00"), """{"status":1,"buses":[]}"""))
        ) { approvedConfig(baseRule) }

        val detail = provider.getLineDetail(city, LineDetailRequest("L1", targetOrder = 10))

        assertEquals("06:00", detail.nextDepartureFromStart)
    }

    @Test
    fun `无服务端 ETA 时按站间距离与站间速度累加估算距离和耗时`() = runTest {
        val distances = List(10) { """{"d":480}""" }.joinToString(",")
        val speeds = List(10) { """{"co":"green","speed":240}""" }.joinToString(",")
        val buses = """
            {"status":1,
             "etaList":[{"bus":"B0","min":9,"dist":900}],
             "distances":[$distances],
             "speeds":[$speeds],
             "buses":[
               {"id":"B0","o":5,"la":22.61,"lo":108.30,"toNext":100},
               {"id":"B1","o":7,"la":22.61,"lo":108.30,"toNext":100},
               {"id":"B2","o":10,"la":22.61,"lo":108.30,"toNext":200},
               {"id":"B3","o":10,"la":22.61,"lo":108.30,"toNext":0,"arrived":"1"},
               {"id":"B4","o":16,"la":22.61,"lo":108.30,"toNext":300}
             ]}
        """.trimIndent()
        val provider = RuleBasedTransitProvider(clientWithHeaders(lineHandler(lineBody(), buses))) {
            approvedConfig(baseRule)
        }

        val detail = provider.getLineDetail(city, LineDetailRequest("L1", targetOrder = 10))
        val byId = detail.buses.associateBy { it.busId }

        assertEquals(10, detail.trafficSegments.size)
        // 服务端给了 ETA / 距离的车保持服务端值，不被兜底覆盖
        assertEquals(900, byId.getValue("B0").distanceToTargetMeters)
        assertEquals(540, byId.getValue("B0").etaSeconds)
        // o=7：里程 = 100 + 3×480 = 1540；耗时 = 100/240×60 + 3×(480/240×60 + 30) = 25 + 450 = 475 秒
        assertEquals(1540, byId.getValue("B1").distanceToTargetMeters)
        assertEquals(475, byId.getValue("B1").etaSeconds)
        // o=10 未到站：里程 = 200；耗时 = 200/240×60 = 50 秒
        assertEquals(200, byId.getValue("B2").distanceToTargetMeters)
        assertEquals(50, byId.getValue("B2").etaSeconds)
        // o=10 已到站：里程 0、耗时 0
        assertEquals(0, byId.getValue("B3").distanceToTargetMeters)
        assertEquals(0, byId.getValue("B3").etaSeconds)
        // 站序超过候车站（o=16 > 10）：不估算
        assertNull(byId.getValue("B4").distanceToTargetMeters)
        assertEquals(-1, byId.getValue("B4").etaSeconds)
    }

    @Test
    fun `显式 segmentSpeeds 不依赖路况，速度为 0 时只放弃耗时估算`() = runTest {
        val explicitSpeedRule = baseRule.replace(
            trafficSegmentsBlock,
            ""
        ).replace(
            """"segmentDistances": { "itemsPath": "${'$'}.distances[*]", "value": "${'$'}.d" },""",
            """"segmentDistances": { "itemsPath": "${'$'}.distances[*]", "value": "${'$'}.d" },
                  "segmentSpeeds": { "itemsPath": "${'$'}.speeds[*]", "value": "${'$'}.speed" },"""
        )
        assertTrue(!explicitSpeedRule.contains("trafficSegments"))
        val distances = List(10) { """{"d":480}""" }.joinToString(",")
        val speeds = List(10) { i -> if (i == 3) """{"speed":0}""" else """{"speed":240}""" }.joinToString(",")
        val buses = """
            {"status":1,
             "distances":[$distances],
             "speeds":[$speeds],
             "buses":[
               {"id":"B1","o":7,"la":22.61,"lo":108.30,"toNext":100},
               {"id":"B2","o":4,"la":22.61,"lo":108.30,"toNext":100}
             ]}
        """.trimIndent()
        val provider = RuleBasedTransitProvider(clientWithHeaders(lineHandler(lineBody(), buses))) {
            approvedConfig(explicitSpeedRule)
        }

        val detail = provider.getLineDetail(city, LineDetailRequest("L1", targetOrder = 10))
        val byId = detail.buses.associateBy { it.busId }

        assertEquals(1540, byId.getValue("B1").distanceToTargetMeters)
        assertEquals(475, byId.getValue("B1").etaSeconds)
        // B2 的路径经过第 3 段（速度为 0）：里程照算（100 + 6×480），耗时放弃
        assertEquals(2980, byId.getValue("B2").distanceToTargetMeters)
        assertEquals(-1, byId.getValue("B2").etaSeconds)
    }

    @Test
    fun `站间距离数组越界或缺失时放弃估算`() = runTest {
        val distances = List(7) { """{"d":480}""" }.joinToString(",")
        val speeds = List(7) { """{"co":"green","speed":240}""" }.joinToString(",")
        val buses = """
            {"status":1,
             "distances":[$distances],
             "speeds":[$speeds],
             "buses":[{"id":"B1","o":7,"la":22.61,"lo":108.30,"toNext":100}]}
        """.trimIndent()
        val provider = RuleBasedTransitProvider(clientWithHeaders(lineHandler(lineBody(), buses))) {
            approvedConfig(baseRule)
        }

        val bus = provider.getLineDetail(city, LineDetailRequest("L1", targetOrder = 10)).buses.single()

        assertNull(bus.distanceToTargetMeters)
        assertEquals(-1, bus.etaSeconds)
    }

    @Test
    fun `fallbackEstimate 没有速度来源时规则校验不通过`() {
        val ruleWithoutSpeeds = baseRule.replace(trafficSegmentsBlock, "")
        val errors = assertIs<RuleValidationResult.Invalid>(RuleValidator.inspect(ruleWithoutSpeeds)).errors

        assertTrue(errors.any { it.contains("fallbackEstimate") }, errors.toString())
    }

    @Test
    fun `站点名优先取 showName，缺失或为空时回退 stationName`() = runTest {
        val line = """{"status":1,"id":"L1","name":"1路","stops":[
            {"id":"S1","showName":"别名站","stationName":"官方站","o":1,"la":22.60,"lo":108.30},
            {"id":"S2","stationName":"普通站","o":2,"la":22.61,"lo":108.31},
            {"id":"S3","showName":"","stationName":"空白回退站","o":3,"la":22.62,"lo":108.32}
        ]}"""
        val provider = RuleBasedTransitProvider(
            clientWithHeaders(lineHandler(line, """{"status":1,"planTime":"16:50"}"""))
        ) { approvedConfig(baseRule) }

        val detail = provider.getLineDetail(city, LineDetailRequest("L1", targetOrder = 1))

        assertEquals(listOf("别名站", "普通站", "空白回退站"), detail.stops.map { it.name })
    }

    @Test
    fun `站点经停线路缺少首末班与票价时按空串处理`() = runTest {
        val client = clientWithHeaders { data ->
            when {
                data.encodedPath == "/" -> Triple("ok", 200, null)
                data.encodedPath == "/api" && data.body.contains("op=stop") ->
                    Triple("""{"status":1,"lines":[{"id":"L1","name":"1路"}]}""", 200, null)
                else -> Triple("{}", 404, null)
            }
        }
        val provider = RuleBasedTransitProvider(client) { approvedConfig(baseRule) }

        val stop = provider.getStopDetail(city, StopDetailRequest(stopName = "测试站")).single()
        val line = stop.lines.single()

        assertEquals("L1", line.line.lineId)
        assertEquals("", line.line.firstTime)
        assertEquals("", line.line.lastTime)
        assertEquals("", line.line.price)
        assertEquals("测试站", stop.name)
    }

    @Test
    fun `预热后收到 Base64 密文（非 JSON）会重置会话重新预热并重试一次`() = runTest {
        val seen = ArrayList<String>()
        var posts = 0
        val client = clientWithHeaders { data ->
            when {
                data.data.method.value == "GET" && data.encodedPath == "/" -> {
                    seen.add("warmup")
                    Triple("ok", 200, "sid=abc; Path=/")
                }
                data.encodedPath == "/api" -> {
                    posts += 1
                    seen.add("post$posts")
                    if (posts == 1) {
                        Triple("0vx0czK73ykwCHaLBTiKh0iCXQINzRvSZw4+b/H8FgE52U=", 200, null)
                    } else {
                        Triple("""{"status":1,"lines":[{"id":"L1","name":"1路"}]}""", 200, null)
                    }
                }
                else -> Triple("{}", 404, null)
            }
        }
        val provider = RuleBasedTransitProvider(client) { approvedConfig(baseRule) }

        val result = provider.search(city, "1", null, null)

        assertEquals("L1", result.lines.single().directions.single().lineId)
        assertEquals(listOf("warmup", "post1", "warmup", "post2"), seen)
    }
}
