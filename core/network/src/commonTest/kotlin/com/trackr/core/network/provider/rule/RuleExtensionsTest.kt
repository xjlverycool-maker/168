package com.trackr.core.network.provider.rule

import com.trackr.core.domain.math.CoordTransform
import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.CustomSourceConfig
import com.trackr.core.model.CustomSourceMode
import com.trackr.core.model.TimetableDepartureStatus
import com.trackr.core.model.TransitCity
import com.trackr.core.network.remote.common.createRuleHttpClient
import com.trackr.core.network.testing.HitCounter
import com.trackr.core.network.testing.MockRequest
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HeadersBuilder
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 通用规则扩展：会话预热与自愈重试、分组时刻表、拟合轨迹与站间路况 */
class RuleExtensionsTest {

    private val city = TransitCity(cityId = "450900", cityName = "测试市", cityCode = "450900")

    private val baseUrl = "https://ext.example.org"

    private val baseRule = """
        {
          "schemaVersion": 2,
          "name": "扩展规则",
          "baseUrl": "$baseUrl",
          "coordSystem": { "request": "GCJ02", "response": "GCJ02" },
          "defaultRequest": {
            "method": "POST",
            "url": "{{baseUrl}}/api",
            "warmupUrl": "{{baseUrl}}/",
            "successCheck": { "path": "$.status", "equals": "1" }
          },
          "endpoints": {
            "cities": { "static": ["450900"] },
            "search": {
              "request": { "form": { "op": "search", "key": "{{keyword}}" } },
              "lines": {
                "itemsPath": "$.lines[*]",
                "lineId": "$.id",
                "name": "$.name"
              }
            },
            "line": {
              "request": { "form": { "op": "line", "line": "{{lineId}}" } },
              "line": {
                "lineId": "$.id",
                "name": "$.name",
                "lineNo": "$.routeNo",
                "direction": "$.dir"
              },
              "stops": {
                "itemsPath": "$.stops[*]",
                "stopId": "$.id",
                "name": "$.n",
                "order": "$.o",
                "lat": "$.la",
                "lng": "$.lo",
                "polylineIndex": "$.pi"
              },
              "polyline": {
                "itemsPath": "$.path[*]",
                "lat": "$.la",
                "lng": "$.lo"
              },
              "busesRequest": {
                "request": { "form": { "op": "buses", "line": "{{lineId}}" } },
                "trafficSegments": {
                  "itemsPath": "$.traffic[*]",
                  "congestionLevel": "$.level",
                  "speedMetersPerMin": "$.speed"
                },
                "buses": {
                  "itemsPath": "$.buses[*]",
                  "busId": "$.id",
                  "plateOrFleetNo": "$.plate",
                  "order": "$.o",
                  "lat": "$.la",
                  "lng": "$.lo",
                  "etaSeconds": "$.eta",
                  "angle": "$.angle",
                  "polylineIndex": "$.pi"
                }
              }
            },
            "stop": {
              "request": { "form": { "op": "stop" } },
              "stops": { "itemsPath": "$.stops[*]", "name": "$.n" }
            },
            "timetable": {
              "request": { "form": { "op": "tt", "route": "{{routeId}}", "dir": "{{direction}}" } },
              "nextDepartureTime": "$.next",
              "isPlannedSchedule": "$.planned",
              "groups": {
                "itemsPath": "$.groups[*]",
                "title": "$.name",
                "peakLabel": "$.peak",
                "isCurrentGroup": "$.now",
                "departures": {
                  "itemsPath": "$.items[*]",
                  "time": "$.t",
                  "status": "$.s",
                  "isCancelled": "$.cancel",
                  "badgeText": "$.badge",
                  "noteDetail": "$.note"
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

    @Test
    fun `预热先于首次数据请求，非 JSON 响应会重置会话重新预热并重试一次`() = runTest {
        val seen = ArrayList<String>()
        var dataPosts = 0
        val client = clientWithHeaders { data ->
            val path = data.encodedPath
            val cookie = data.header("Cookie").orEmpty()
            val method = data.data.method.value
            seen.add("$method $path cookie=${if (cookie.isEmpty()) "无" else cookie}")
            when {
                data.data.method.value == "GET" && path == "/" ->
                    Triple("<html>session ready</html>", 200, "sid=abc; Path=/")
                path == "/api" -> {
                    dataPosts += 1
                    if (dataPosts == 1) {
                        Triple("<html>SESSION_EXPIRED</html>", 200, null)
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
        assertEquals(
            listOf(
                "GET / cookie=无",
                "POST /api cookie=sid=abc",
                "GET / cookie=sid=abc",
                "POST /api cookie=sid=abc"
            ),
            seen
        )
    }

    @Test
    fun `并发首次请求只预热一次，后续请求复用已预热状态`() = runTest {
        val warmups = HitCounter()
        val client = clientWithHeaders { data ->
            when {
                data.data.method.value == "GET" && data.encodedPath == "/" -> {
                    warmups.hit("warmup")
                    Triple("ok", 200, "sid=abc; Path=/")
                }
                data.encodedPath == "/api" -> {
                    Triple("""{"status":1,"lines":[{"id":"L1","name":"1路"}]}""", 200, null)
                }
                else -> Triple("{}", 404, null)
            }
        }
        val provider = RuleBasedTransitProvider(client) { approvedConfig(baseRule) }

        coroutineScope {
            List(4) { async { provider.search(city, "1", null, null) } }.awaitAll()
        }
        provider.search(city, "2", null, null)

        assertEquals(1, warmups.count("warmup"))
    }

    @Test
    fun `预热地址同样纳入 HTTPS 与域名安全校验`() {
        val insecure = baseRule.replace("\"warmupUrl\": \"{{baseUrl}}/\"", "\"warmupUrl\": \"http://insecure.example.org/\"")
        val insecureErrors = assertIs<RuleValidationResult.Invalid>(RuleValidator.inspect(insecure)).errors
        assertTrue(insecureErrors.any { it.contains("warmup") }, insecureErrors.toString())

        val badTemplate = baseRule.replace("\"warmupUrl\": \"{{baseUrl}}/\"", "\"warmupUrl\": \"{{baseUrl}}/{{}}\"")
        val badErrors = assertIs<RuleValidationResult.Invalid>(RuleValidator.inspect(badTemplate)).errors
        assertTrue(badErrors.any { it.contains("warmup") }, badErrors.toString())
    }

    @Test
    fun `轨迹与站间路况按响应坐标系换算并映射到站点、车辆`() = runTest {
        val client = clientWithHeaders { data ->
            when {
                data.encodedPath == "/" -> Triple("ok", 200, null)
                data.encodedPath == "/api" && data.body.contains("op=line") -> Triple(
                    """{"status":1,"id":"L1","name":"1路","routeNo":"R1","dir":1,
                        "stops":[{"id":"S1","n":"起点","o":1,"la":22.6000,"lo":108.3000,"pi":0},
                                 {"id":"S2","n":"终点","o":2,"la":22.6100,"lo":108.3100,"pi":2}],
                        "path":[{"la":22.6000,"lo":108.3000},{"la":22.6050,"lo":108.3050},{"la":22.6100,"lo":108.3100}]}""",
                    200,
                    null
                )
                data.encodedPath == "/api" && data.body.contains("op=buses") -> Triple(
                    """{"status":1,
                        "traffic":[{"level":"green","speed":300},{"level":"orange","speed":180},{"level":"red"}],
                        "buses":[{"id":"B1","plate":"测A00001","o":1,"la":22.6010,"lo":108.3010,"eta":120,"angle":450,"pi":1}]}""",
                    200,
                    null
                )
                else -> Triple("{}", 404, null)
            }
        }
        val provider = RuleBasedTransitProvider(client) { approvedConfig(baseRule) }
        val valid = assertIs<RuleValidationResult.Valid>(RuleValidator.inspect(baseRule))
        assertTrue(valid.inspection.capabilities.polyline)
        assertTrue(valid.inspection.capabilities.trafficSegments)

        val detail = provider.getLineDetail(city, com.trackr.core.network.provider.model.LineDetailRequest("L1"))

        assertEquals(3, detail.polyline.size)
        val expected = CoordTransform.gcj02ToWgs84(22.6050, 108.3050)
        assertEquals(expected.first, detail.polyline[1].lat, 1e-9)
        assertEquals(expected.second, detail.polyline[1].lng, 1e-9)
        assertEquals(listOf(0, 2), detail.stops.map { it.polylineIndex })
        assertEquals(listOf("green", "orange", "red"), detail.trafficSegments.map { it.congestionLevel })
        assertEquals(listOf(300.0, 180.0, null), detail.trafficSegments.map { it.speedMetersPerMin })
        val bus = detail.buses.single()
        assertEquals(90f, bus.angle)
        assertEquals(1, bus.polylineIndex)
    }

    private val separatePolylineRule = """
        {
          "schemaVersion": 2,
          "name": "轨迹分离请求规则",
          "baseUrl": "https://line.example.org",
          "defaultRequest": {
            "method": "GET",
            "successCheck": { "path": "$.status", "equals": "1" }
          },
          "endpoints": {
            "cities": { "static": ["450900"] },
            "search": {
              "request": { "url": "{{baseUrl}}/api", "query": { "op": "search", "key": "{{keyword}}" } },
              "lines": { "itemsPath": "$.lines[*]", "lineId": "$.id", "name": "$.name" }
            },
            "line": {
              "request": { "url": "{{baseUrl}}/api", "query": { "op": "line", "line": "{{lineId}}" } },
              "line": { "lineId": "$.id", "name": "$.name" },
              "stops": { "itemsPath": "$.stops[*]", "name": "$.n", "order": "$.o" },
              "polylineRequest": {
                "request": { "url": "{{baseUrl}}/api", "query": { "op": "route", "line": "{{lineId}}" } },
                "polyline": { "itemsPath": "$.points[*]", "lat": "$.la", "lng": "$.lo" }
              }
            },
            "stop": {
              "request": { "url": "{{baseUrl}}/api", "query": { "op": "stop" } },
              "stops": { "itemsPath": "$.stops[*]", "name": "$.n" }
            }
          }
        }
    """.trimIndent()

    private val polylineFromDetailVarRule = """
        {
          "schemaVersion": 2,
          "name": "轨迹引用主请求变量规则",
          "baseUrl": "https://line.example.org",
          "defaultRequest": {
            "method": "GET",
            "successCheck": { "path": "$.status", "equals": "1" }
          },
          "endpoints": {
            "cities": { "static": ["450900"] },
            "search": {
              "request": { "url": "{{baseUrl}}/api", "query": { "op": "search", "key": "{{keyword}}" } },
              "lines": { "itemsPath": "$.lines[*]", "lineId": "$.id", "name": "$.name" }
            },
            "line": {
              "request": { "url": "{{baseUrl}}/api", "query": { "op": "line", "line": "{{lineId}}" } },
              "extractVars": { "rid": "$.rid" },
              "line": { "lineId": "$.id", "name": "$.name" },
              "stops": { "itemsPath": "$.stops[*]", "name": "$.n", "order": "$.o" },
              "polylineRequest": {
                "request": {
                  "url": "{{baseUrl}}/api",
                  "query": { "op": "route", "rid": "{{detail.rid}}" }
                },
                "polyline": { "itemsPath": "$.points[*]", "lat": "$.la", "lng": "$.lo" }
              }
            },
            "stop": {
              "request": { "url": "{{baseUrl}}/api", "query": { "op": "stop" } },
              "stops": { "itemsPath": "$.stops[*]", "name": "$.n" }
            }
          }
        }
    """.trimIndent()

    @Test
    fun `轨迹来自额外请求时与主请求并发映射，轨迹请求失败只丢轨迹`() = runTest {
        val seen = ArrayList<String>()
        val client = clientWithHeaders { data ->
            val op = data.queryParameter("op").orEmpty()
            seen += op
            when (op) {
                "line" -> Triple(
                    """{"status":1,"id":"L1","name":"1路","stops":[{"n":"起点","o":1},{"n":"终点","o":2}]}""",
                    200,
                    null
                )
                "route" -> Triple(
                    """{"status":1,"points":[{"la":22.6000,"lo":108.3000},{"la":22.6050,"lo":108.3050}]}""",
                    200,
                    null
                )
                else -> Triple("{}", 404, null)
            }
        }
        val provider = RuleBasedTransitProvider(client) { approvedConfig(separatePolylineRule) }
        val valid = assertIs<RuleValidationResult.Valid>(RuleValidator.inspect(separatePolylineRule))
        assertTrue(valid.inspection.capabilities.polyline)

        val detail = provider.getLineDetail(city, com.trackr.core.network.provider.model.LineDetailRequest("L1"))

        assertEquals(listOf("line", "route"), seen.sorted())
        assertEquals(listOf("起点", "终点"), detail.stops.map { it.name })
        assertEquals(2, detail.polyline.size)
        assertEquals(22.6050, detail.polyline[1].lat, 1e-9)
        assertEquals(108.3050, detail.polyline[1].lng, 1e-9)

        // 轨迹请求失败：线路、站表照常返回，轨迹为空
        val failingClient = clientWithHeaders { data ->
            when (data.queryParameter("op")) {
                "line" -> Triple(
                    """{"status":1,"id":"L1","name":"1路","stops":[{"n":"起点","o":1},{"n":"终点","o":2}]}""",
                    200,
                    null
                )
                else -> Triple("""{"errmsg":"route down"}""", 500, null)
            }
        }
        val failingProvider = RuleBasedTransitProvider(failingClient) { approvedConfig(separatePolylineRule) }
        val fallback = failingProvider.getLineDetail(city, com.trackr.core.network.provider.model.LineDetailRequest("L1"))
        assertEquals(listOf("起点", "终点"), fallback.stops.map { it.name })
        assertTrue(fallback.polyline.isEmpty())
    }

    @Test
    fun `轨迹请求可引用主请求 extractVars，且 polyline 与 polylineRequest 只能写一个`() = runTest {
        val seenRid = ArrayList<String>()
        val client = clientWithHeaders { data ->
            when (data.queryParameter("op")) {
                "line" -> Triple(
                    """{"status":1,"id":"L1","name":"1路","rid":"R9","stops":[{"n":"起点","o":1}]}""",
                    200,
                    null
                )
                "route" -> {
                    seenRid += data.queryParameter("rid").orEmpty()
                    Triple("""{"status":1,"points":[{"la":22.6,"lo":108.3}]}""", 200, null)
                }
                else -> Triple("{}", 404, null)
            }
        }
        val provider = RuleBasedTransitProvider(client) { approvedConfig(polylineFromDetailVarRule) }
        val detail = provider.getLineDetail(city, com.trackr.core.network.provider.model.LineDetailRequest("L1"))

        assertEquals(listOf("R9"), seenRid)
        assertEquals(1, detail.polyline.size)

        val both = polylineFromDetailVarRule.replaceFirst(
            "\"polylineRequest\"",
            "\"polyline\": { \"itemsPath\": \"\$.points[*]\", \"lat\": \"\$.la\", \"lng\": \"\$.lo\" },\n\"polylineRequest\""
        )
        val errors = assertIs<RuleValidationResult.Invalid>(RuleValidator.inspect(both)).errors
        assertTrue(errors.any { it.contains("polylineRequest") && it.contains("只能写一个") }, errors.toString())
    }

    @Test
    fun `分组时刻表解析下一班、计划标记、高峰标签、停发与备注`() = runTest {
        val bodies = ArrayList<String>()
        val client = clientWithHeaders { data ->
            when {
                data.encodedPath == "/" -> Triple("ok", 200, null)
                data.encodedPath == "/api" -> {
                    bodies.add(data.body)
                    Triple(
                        """{"status":1,"next":"08:15","planned":"1","groups":[
                            {"name":"工作日","peak":"1","now":"0","items":[
                              {"t":"07:30","s":"1","cancel":"0"},
                              {"t":"08:15","s":"2","cancel":"1","badge":"停发","note":"车辆检修"},
                              {"t":"09:00","s":"3","cancel":"0"}
                            ]},
                            {"name":"周末","peak":"0","now":"1","items":[{"t":"10:00","s":"3","cancel":"0"}]}
                        ]}""",
                        200,
                        null
                    )
                }
                else -> Triple("{}", 404, null)
            }
        }
        val provider = RuleBasedTransitProvider(client) { approvedConfig(baseRule) }
        val line = BusLineDirection(lineId = "L1", name = "1路", lineNo = "R1", direction = 1, startStop = "起点", endStop = "终点")

        val timetable = provider.getTimetable(city, line, null)

        assertEquals("08:15", timetable.nextDepartureTime)
        assertTrue(timetable.isPlannedSchedule)
        assertEquals(2, timetable.groups.size)
        assertTrue(timetable.hasGroupedSchedule)
        val workday = timetable.groups[0]
        assertEquals("工作日", workday.title)
        assertEquals("早高峰", workday.peakLabel)
        assertFalse(workday.isCurrentGroup)
        assertEquals(
            listOf(TimetableDepartureStatus.PAST, TimetableDepartureStatus.CURRENT, TimetableDepartureStatus.UPCOMING),
            workday.departures.map { it.status }
        )
        val cancelled = workday.departures[1]
        assertTrue(cancelled.isCancelled)
        assertEquals("停发", cancelled.badgeText)
        assertEquals("车辆检修", cancelled.noteDetail)
        assertNull(workday.departures[0].badgeText)
        assertNull(workday.departures[0].noteDetail)

        val weekend = timetable.groups[1]
        assertEquals("周末", weekend.title)
        assertNull(weekend.peakLabel)
        assertTrue(weekend.isCurrentGroup)

        val requestBody = bodies.single { it.contains("op=tt") }
        assertEquals("op=tt&route=R1&dir=1", requestBody)
    }

    @Test
    fun `规则兼容别名写法：niheIndex、nihePointIndex、congestionColor、isSpecialPlan、peakType、isDeleted、notes`() = runTest {
        val aliasRule = baseRule
            .replaceFirst("\"polylineIndex\": \"$.pi\"", "\"niheIndex\": \"$.pi\"")
            .replace("\"polylineIndex\": \"$.pi\"", "\"nihePointIndex\": \"$.pi\"")
            .replace("\"congestionLevel\": \"$.level\"", "\"congestionColor\": \"$.level\"")
            .replace("\"isPlannedSchedule\": \"$.planned\"", "\"isSpecialPlan\": \"$.planned\"")
            .replace("\"peakLabel\": \"$.peak\"", "\"peakType\": \"$.peak\"")
            .replace("\"departures\": {", "\"times\": {")
            .replace("\"isCancelled\": \"$.cancel\"", "\"isDeleted\": \"$.cancel\"")
            .replace("\"noteDetail\": \"$.note\"", "\"notes\": \"$.note\"")
        assertTrue(aliasRule != baseRule)
        assertTrue(aliasRule.contains("niheIndex"))
        assertTrue(aliasRule.contains("nihePointIndex"))
        assertTrue(aliasRule.contains("congestionColor"))
        assertTrue(aliasRule.contains("isSpecialPlan"))
        assertTrue(aliasRule.contains("times"))

        val client = clientWithHeaders { data ->
            when {
                data.encodedPath == "/" -> Triple("ok", 200, null)
                data.encodedPath == "/api" && data.body.contains("op=line") -> Triple(
                    """{"status":1,"id":"L1","name":"1路","routeNo":"R1","dir":2,
                        "stops":[{"id":"S1","n":"A","o":1,"la":22.6,"lo":108.3,"pi":0}],
                        "path":[{"la":22.6,"lo":108.3},{"la":22.61,"lo":108.31}]}""",
                    200,
                    null
                )
                data.encodedPath == "/api" && data.body.contains("op=buses") -> Triple(
                    """{"status":1,"traffic":[{"level":"red","speed":90}],
                        "buses":[{"id":"B1","plate":"测A00001","o":1,"la":22.6,"lo":108.3,"eta":60,"angle":-30,"pi":1}]}""",
                    200,
                    null
                )
                data.encodedPath == "/api" && data.body.contains("op=tt") -> Triple(
                    """{"status":1,"next":"07:00","planned":"0","groups":[
                        {"name":"全天","peak":"2","now":"1","items":[
                          {"t":"07:00","s":"1","cancel":"1","badge":"停开","note":"临时调整"}
                        ]}
                    ]}""",
                    200,
                    null
                )
                else -> Triple("{}", 404, null)
            }
        }
        val provider = RuleBasedTransitProvider(client) { approvedConfig(aliasRule) }

        val detail = provider.getLineDetail(city, com.trackr.core.network.provider.model.LineDetailRequest("L1"))
        assertEquals(0, detail.stops.single().polylineIndex)
        assertEquals(2, detail.polyline.size)
        assertEquals("red", detail.trafficSegments.single().congestionLevel)
        assertEquals(90.0, detail.trafficSegments.single().speedMetersPerMin)
        assertEquals(330f, detail.buses.single().angle)
        assertEquals(1, detail.buses.single().polylineIndex)

        val timetable = provider.getTimetable(city, BusLineDirection(lineId = "L1", name = "1路", lineNo = "R1", direction = 2, startStop = "起点", endStop = "终点"), null)
        assertEquals("07:00", timetable.nextDepartureTime)
        assertFalse(timetable.isPlannedSchedule)
        val group = timetable.groups.single()
        assertEquals("晚高峰", group.peakLabel)
        assertTrue(group.isCurrentGroup)
        val dep = group.departures.single()
        assertEquals(TimetableDepartureStatus.PAST, dep.status)
        assertTrue(dep.isCancelled)
        assertEquals("停开", dep.badgeText)
        assertEquals("临时调整", dep.noteDetail)
        assertNotNull(timetable.groups.firstOrNull())
    }
}
