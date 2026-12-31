package com.trackr.core.network.provider.rule

import com.trackr.core.domain.math.CoordTransform
import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.CustomSourceConfig
import com.trackr.core.model.CustomSourceMode
import com.trackr.core.model.LineOperatingState
import com.trackr.core.model.TimetableSummary
import com.trackr.core.model.TransitCity
import com.trackr.core.network.provider.custom.CustomTransitProvider
import com.trackr.core.network.provider.custom.DataSourceNotConfiguredException
import com.trackr.core.network.provider.model.LineDetailRequest
import com.trackr.core.network.provider.model.StopDetailRequest
import com.trackr.core.network.remote.common.createRuleHttpClient
import com.trackr.core.network.testing.MockHandler
import com.trackr.core.network.testing.MockReply
import com.trackr.core.network.testing.MockRequest
import com.trackr.core.network.testing.mockHttpClient
import com.trackr.core.network.testing.unusedHttpClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RuleBasedTransitProviderTest {

    private val shanghai = TransitCity(cityId = "310100", cityName = "上海", cityCode = "310100")

    private fun ruleHttpClient(handler: MockHandler): HttpClient = createRuleHttpClient(
        engine = MockEngine { data ->
            val reply = handler.handle(MockRequest(data))
            respond(
                content = reply.body,
                status = HttpStatusCode.fromValue(reply.code),
                headers = headersOf(HttpHeaders.ContentType, "application/json; charset=utf-8")
            )
        }
    )

    private fun approvedConfig(ruleJson: String, token: String = ""): CustomSourceConfig {
        val inspected = RuleValidator.inspect(ruleJson)
        if (inspected !is RuleValidationResult.Valid) {
            throw IllegalArgumentException("invalid rule: ${(inspected as RuleValidationResult.Invalid).errors}")
        }
        val valid = inspected
        return CustomSourceConfig(
            mode = CustomSourceMode.LOCAL_RULE,
            token = token,
            ruleJson = ruleJson,
            ruleName = valid.inspection.ruleName,
            ruleDigest = valid.inspection.digest,
            approvedHostsCsv = valid.inspection.approvedHostsCsv,
            privacyConfirmed = true
        )
    }

    private val fullRuleJson = """
        {
          "schemaVersion": 1,
          "name": "测试开放公交",
          "baseUrl": "https://open-transit.example.org/api",
          "coordSystem": { "request": "GCJ02", "response": "GCJ02" },
          "defaultHeaders": { "X-Api-Key": "{{token}}" },
          "endpoints": {
            "cities": {
              "static": ["310100", { "adcode": "450981", "cityId": "beiliu" }]
            },
            "search": {
              "request": {
                "method": "GET",
                "url": "{{baseUrl}}/lines?city={{city.adcode|url}}&q={{keyword|url}}",
                "successCheck": { "path": "$.code", "equals": "0", "messagePath": "$.msg" }
              },
              "lines": {
                "mode": "flat",
                "itemsPath": "$.data[*]",
                "lineId": "$.id",
                "name": "$.name",
                "lineNo": "$.no",
                "direction": "$.dir",
                "startStop": "$.from",
                "endStop": "$.to"
              }
            },
            "line": {
              "request": { "method": "GET", "url": "{{baseUrl}}/lines/{{lineId|url}}" },
              "extractVars": { "rtCode": "$.route.rtCode" },
              "line": {
                "lineId": "$.route.id",
                "name": "$.route.name",
                "startStop": "$.route.stops[0].name",
                "endStop": "$.route.stops[-1].name"
              },
              "operatingState": { "path": "$.route.state", "valueMap": { "1": "RUNNING", "2": "ENDED" } },
              "stops": {
                "itemsPath": "$.route.stops[*]",
                "stopId": "$.id",
                "name": "$.name",
                "order": { "path": "$.idx", "offset": 1 },
                "lat": { "path": "$.loc", "split": ",", "index": 1 },
                "lng": { "path": "$.loc", "split": ",", "index": 0 }
              },
              "busesRequest": {
                "request": {
                  "method": "GET",
                  "url": "{{baseUrl}}/realtime?rt={{detail.rtCode|url}}"
                },
                "orderResolve": "byStopId",
                "buses": {
                  "itemsPath": "$.vehicles[*]",
                  "busId": "$.vid",
                  "plateOrFleetNo": "$.plate",
                  "currentStopId": "$.nextStopId",
                  "isArrived": { "path": "$.status", "equals": "ARRIVED" },
                  "etaSeconds": { "path": "$.etaMin", "scale": 60, "default": -1 },
                  "lat": "$.lat",
                  "lng": "$.lng"
                }
              }
            },
            "stop": {
              "request": { "method": "GET", "url": "{{baseUrl}}/stops/{{stopId|url}}" },
              "stops": {
                "itemsPath": "$",
                "stopId": "$.stop.id",
                "name": "$.stop.name",
                "lat": "$.stop.lat",
                "lng": "$.stop.lng",
                "lines": {
                  "itemsPath": "$.lines[*]",
                  "line": {
                    "lineId": "$.lid",
                    "name": "$.lname",
                    "startStop": "$.from",
                    "endStop": "$.to"
                  },
                  "targetOrder": "$.order",
                  "statusText": "$.tip"
                }
              }
            },
            "nearby": {
              "request": { "method": "GET", "url": "{{baseUrl}}/nearby?lat={{lat}}&lng={{lng}}&limit={{limit}}" },
              "stops": {
                "itemsPath": "$.stops[*]",
                "stopId": "$.id",
                "name": "$.name",
                "lat": "$.lat",
                "lng": "$.lng"
              }
            },
            "geocode": {
              "request": { "method": "GET", "url": "{{baseUrl}}/geo?lat={{lat}}&lng={{lng}}" },
              "city": "$.city",
              "district": "$.district"
            },
            "timetable": {
              "request": { "method": "GET", "url": "{{baseUrl}}/timetable?line={{line.lineId|url}}" },
              "nextDeparture": "$.next",
              "todayDeparturesPath": "$.today[*]",
              "summaries": {
                "itemsPath": "$.info[*]",
                "title": "$.label",
                "content": "$.text",
                "details": {
                  "itemsPath": "$.periods[*]",
                  "title": "$.season",
                  "content": "$.range"
                }
              },
              "depDesc": "$.desc"
            }
          }
        }
    """.trimIndent()

    @Test
    fun `静态城市与完整端到端搜索、双请求线路详情、附近站、逆地理、时刻表`() = runTest {
        val (gcjLat, gcjLng) = CoordTransform.wgs84ToGcj02(31.2304, 121.4737)
        var capturedToken: String? = null
        var capturedNearbyLat: Double? = null

        val client = ruleHttpClient { req ->
            capturedToken = req.header("X-Api-Key")
            when (req.encodedPath) {
                "/api/lines" -> MockReply(
                    """
                    {
                      "code": 0,
                      "data": [
                        { "id": "49-0", "name": "49路", "no": "49", "dir": 0, "from": "北站", "to": "南站" },
                        { "id": "49-1", "name": "49路", "no": "49", "dir": 1, "from": "南站", "to": "北站" }
                      ]
                    }
                    """.trimIndent()
                )
                "/api/lines/49-0" -> MockReply(
                    """
                    {
                      "route": {
                        "id": "49-0",
                        "name": "49路",
                        "rtCode": "RT_49_UP",
                        "state": "1",
                        "stops": [
                          { "id": "s1", "name": "北站", "idx": 0, "loc": "$gcjLng,$gcjLat" },
                          { "id": "s2", "name": "中心广场", "idx": 1, "loc": "${gcjLng + 0.005},$gcjLat" },
                          { "id": "s3", "name": "南站", "idx": 2, "loc": "${gcjLng + 0.010},$gcjLat" }
                        ]
                      }
                    }
                    """.trimIndent()
                )
                "/api/realtime" -> {
                    assertEquals("RT_49_UP", req.queryParameter("rt"))
                    MockReply(
                        """
                        {
                          "vehicles": [
                            { "vid": "b1", "plate": "沪A·1234", "nextStopId": "s2", "status": "ARRIVED", "etaMin": 0, "lat": $gcjLat, "lng": ${gcjLng + 0.005} }
                          ]
                        }
                        """.trimIndent()
                    )
                }
                "/api/stops/s2" -> MockReply(
                    """
                    {
                      "stop": { "id": "s2", "name": "中心广场", "lat": $gcjLat, "lng": $gcjLng },
                      "lines": [
                        { "lid": "49-0", "lname": "49路", "from": "北站", "to": "南站", "order": 2, "tip": "即将到站" }
                      ]
                    }
                    """.trimIndent()
                )
                "/api/nearby" -> {
                    capturedNearbyLat = req.queryParameter("lat")?.toDouble()
                    MockReply("""{ "stops": [{ "id": "s1", "name": "北站", "lat": $gcjLat, "lng": $gcjLng }] }""")
                }
                "/api/geo" -> MockReply("""{ "city": "上海", "district": "黄浦区" }""")
                "/api/timetable" -> MockReply(
                    """
                    {
                      "next": "08:15",
                      "today": ["08:00", "08:15"],
                      "info": [
                        { "label": "票价", "text": "2元" },
                        { "label": "运营时间", "periods": [
                          { "season": "冬季", "range": "06:00~20:00" },
                          { "season": "夏季", "range": "06:00~21:00" }
                        ] },
                        { "label": "发车时间", "link": "https://example.org/forecast" }
                      ],
                      "desc": "间隔15分钟"
                    }
                    """.trimIndent()
                )
                else -> error("unexpected path: ${req.encodedPath}")
            }
        }

        val config = approvedConfig(fullRuleJson, token = "my-secret")
        val provider = RuleBasedTransitProvider(client) { config }

        // 1. 静态城市表（含标准 6 位国标码补全）
        val cities = provider.getSupportedCities()
        assertEquals(2, cities.size)
        assertEquals("上海", cities[0].cityName)
        assertEquals("beiliu", cities[1].cityId)
        assertEquals("玉林", cities[1].parentCity)

        // 2. 搜索（flat 模式自动按线路名聚合正反方向）
        val search = provider.search(shanghai, "49")
        assertEquals("my-secret", capturedToken)
        assertEquals(1, search.lines.size)
        assertEquals(2, search.lines[0].directions.size)

        // 3. 双请求线路详情（主请求站表 + extractVars + busesRequest + byStopId + GCJ02→WGS84）
        val detail = provider.getLineDetail(shanghai, LineDetailRequest(lineId = "49-0", targetOrder = 3))
        assertEquals(LineOperatingState.RUNNING, detail.operatingState)
        assertEquals(3, detail.stops.size)
        assertEquals(1, detail.stops[0].order)
        assertEquals(31.2304, detail.stops[0].wgsLat, 1e-4)
        assertEquals(1, detail.buses.size)
        assertEquals(2, detail.buses[0].order)
        assertTrue(detail.buses[0].isArrived)
        assertEquals("沪A·1234", detail.buses[0].plateOrFleetNo)

        // 4. 站点详情
        val stops = provider.getStopDetail(shanghai, StopDetailRequest(stopId = "s2"))
        assertEquals(1, stops.size)
        assertEquals("中心广场", stops[0].name)
        assertEquals(1, stops[0].lines.size)

        // 5. 附近站（请求坐标已按 GCJ02 偏移，响应坐标已转回 WGS84）
        val nearby = provider.getNearbyStops(shanghai, 31.2304, 121.4737, limit = 4)
        assertEquals(gcjLat, capturedNearbyLat!!, 1e-5)
        assertEquals(31.2304, nearby[0].wgsLat, 1e-4)

        // 6. 逆地理与时刻表
        assertEquals("上海", provider.resolveCityByLocation(31.2304, 121.4737))
        assertEquals("黄浦区", provider.resolveDistrictByLocation(31.2304, 121.4737))
        val tt = provider.getTimetable(shanghai, BusLineDirection("49-0", "49路", startStop = "北站", endStop = "南站"))
        assertEquals("08:15", tt.nextDeparture)
        assertEquals(listOf("08:00", "08:15"), tt.todayDepartures)
        // 只有链接、没有正文的条目被过滤掉；运营时间的子条目拼成多行
        assertEquals(
            listOf(
                TimetableSummary("票价", "2元"),
                TimetableSummary("运营时间", "冬季 06:00~20:00\n夏季 06:00~21:00")
            ),
            tt.summaries
        )
    }

    @Test
    fun `byCoord 投影可将仅有坐标的车辆映射到对应站序与进度`() = runTest {
        val byCoordRule = """
            {
              "schemaVersion": 1,
              "name": "坐标投影规则",
              "baseUrl": "https://coord.example.org",
              "endpoints": {
                "cities": { "static": ["310100"] },
                "search": {
                  "request": { "url": "{{baseUrl}}/s" },
                  "lines": { "itemsPath": "$[*]", "lineId": "$.id", "name": "$.name" }
                },
                "line": {
                  "request": { "url": "{{baseUrl}}/line" },
                  "stops": {
                    "itemsPath": "$.stops[*]",
                    "name": "$.name",
                    "lat": "$.lat",
                    "lng": "$.lng"
                  },
                  "busesOrderResolve": "byCoord",
                  "buses": {
                    "itemsPath": "$.buses[*]",
                    "busId": "$.id",
                    "lat": "$.lat",
                    "lng": "$.lng"
                  }
                },
                "stop": {
                  "request": { "url": "{{baseUrl}}/stop" },
                  "stops": { "itemsPath": "$", "name": "$.name" }
                }
              }
            }
        """.trimIndent()
        val client = ruleHttpClient {
            MockReply(
                """
                {
                  "stops": [
                    { "name": "A站", "lat": 31.2000, "lng": 121.4000 },
                    { "name": "B站", "lat": 31.2100, "lng": 121.4000 },
                    { "name": "C站", "lat": 31.2200, "lng": 121.4000 }
                  ],
                  "buses": [
                    { "id": "bus-mid", "lat": 31.2150, "lng": 121.4000 }
                  ]
                }
                """.trimIndent()
            )
        }
        val provider = RuleBasedTransitProvider(client) { approvedConfig(byCoordRule) }
        val detail = provider.getLineDetail(shanghai, LineDetailRequest("1"))
        assertEquals(1, detail.buses.size)
        // 车辆在 B(2) 与 C(3) 正中，驶向第 3 站，进度约 0.5
        assertEquals(3, detail.buses[0].order)
        assertEquals(0.5f, detail.buses[0].segmentProgress, 0.05f)
    }

    @Test
    fun `响应包装剥离、AES 解密实时数据、计算变量签名与本地关键字过滤`() = runTest {
        // 测试向量都是合成的（openssl 生成），不对应任何真实服务
        val ecbKey = "0123456789abcdef0123456789abcdef"
        val encrypted =
            "OBOGSVRC6Lp31mJHSv5pTyreqh6QCTGYbToGxH4ztiiwxqqqTosRc/LSdnBvKwQr4JydcKiccCGEkPbNh/N52M58WrnSldgM9tPuSQeAnrUtJCAwIOmCioYyxSfga05x"
        val rule = """
            {
              "schemaVersion": 1,
              "name": "包装加密规则",
              "baseUrl": "https://wrapped.example.org",
              "endpoints": {
                "cities": { "static": ["310100"] },
                "search": {
                  "request": {
                    "url": "{{baseUrl}}/all?city={{city.adcode}}",
                    "response": [ { "extract": { "after": "**YG", "beforeLast": "YG##" } } ],
                    "successCheck": { "path": "$.jsonr.status", "equals": "00" }
                  },
                  "lines": {
                    "itemsPath": "$.jsonr.data.lines[*]",
                    "lineId": "$.id", "name": "$.name", "startStop": "$.from", "endStop": "$.to"
                  },
                  "keywordFilter": ["name", "startStop", "endStop"]
                },
                "line": {
                  "request": { "url": "{{baseUrl}}/line?id={{lineId|url}}" },
                  "stops": { "itemsPath": "$.stops[*]", "name": "$.name" },
                  "busesRequest": {
                    "request": {
                      "url": "{{baseUrl}}/rt?lineId={{lineId|url}}&cryptoSign={{signSrc|md5}}",
                      "vars": { "signSrc": "lineId={{lineId}}&salt=k3y" },
                      "response": [
                        { "extract": { "after": "**YG", "beforeLast": "YG##" } },
                        { "decode": {
                            "path": "$.jsonr.data.encryptResult",
                            "steps": ["base64", { "aes": { "mode": "ECB", "key": "{{token}}" } }, "json"]
                        } }
                      ],
                      "successCheck": { "path": "$.jsonr.status", "equals": "00" }
                    },
                    "buses": {
                      "itemsPath": "$.buses[*]",
                      "busId": "$.vid",
                      "plateOrFleetNo": "$.plate",
                      "order": "$.order",
                      "etaSeconds": "$.eta"
                    }
                  }
                },
                "stop": {
                  "request": { "url": "{{baseUrl}}/stop" },
                  "stops": { "itemsPath": "$", "name": "$.name" }
                }
              }
            }
        """.trimIndent()
        var sign: String? = null
        val client = ruleHttpClient { req ->
            when (req.encodedPath) {
                "/all" -> MockReply(
                    "**YG" + """{"jsonr":{"status":"00","data":{"lines":[
                        {"id":"1-0","name":"1路","from":"火车站","to":"新区"},
                        {"id":"2-0","name":"2路","from":"东站","to":"西站"},
                        {"id":"K3-0","name":"K3路","from":"机场","to":"火车站北"}
                    ]}}}""" + "YG##"
                )
                "/line" -> MockReply("""{"stops":[{"name":"A"},{"name":"B"},{"name":"C"}]}""")
                "/rt" -> {
                    sign = req.queryParameter("cryptoSign")
                    MockReply("**YG{\"jsonr\":{\"status\":\"00\",\"data\":{\"encryptResult\":\"$encrypted\"}}}YG##")
                }
                else -> MockReply("{}", 404)
            }
        }

        val provider = RuleBasedTransitProvider(client) { approvedConfig(rule, token = ecbKey) }
        val hits = provider.search(shanghai, "火车", null, null)
        assertEquals(listOf("1路", "K3路"), hits.lines.map { it.name })
        assertEquals(3, provider.search(shanghai, " ", null, null).lines.size)

        val detail = provider.getLineDetail(shanghai, LineDetailRequest("49-0"))
        assertEquals("a738caca530f2ea6e8b94d2d9778db9f", sign)
        assertEquals(1, detail.buses.size)
        assertEquals("测A·0001", detail.buses[0].plateOrFleetNo)
        assertEquals(2, detail.buses[0].order)

        // 密钥不对：解密失败按请求失败处理，不把乱码当数据
        val wrongKey = RuleBasedTransitProvider(client) { approvedConfig(rule, token = "ffffffffffffffffffffffffffffffff") }
        val err = assertFailsWith<IOException> { wrongKey.getLineDetail(shanghai, LineDetailRequest("49-0")) }
        assertTrue(err.message.orEmpty().contains("AES"), err.message)
    }

    @Test
    fun `安全护栏：未确认配置、302 重定向、超大响应体、业务失败均被拦截`() = runTest {
        // 1. 未经隐私确认直接拒绝
        val unconfirmed = approvedConfig(fullRuleJson).copy(privacyConfirmed = false)
        val p1 = RuleBasedTransitProvider(unusedHttpClient()) { unconfirmed }
        assertFailsWith<DataSourceNotConfiguredException> { p1.search(shanghai, "49") }

        // 2. 摘要被篡改直接拦截，不发请求
        val tampered = approvedConfig(fullRuleJson).copy(ruleDigest = "deadbeef")
        val p2 = RuleBasedTransitProvider(unusedHttpClient()) { tampered }
        assertFailsWith<IOException> { p2.search(shanghai, "49") }

        // 3. 302 重定向被拦截
        val redirectClient = ruleHttpClient { MockReply("", code = 302) }
        val p3 = RuleBasedTransitProvider(redirectClient) { approvedConfig(fullRuleJson) }
        val redirectErr = assertFailsWith<IOException> { p3.search(shanghai, "49") }
        assertTrue(redirectErr.message!!.contains("重定向"))

        // 4. 超过 2 MB 的响应体在流式读取中被截断报错
        val oversizedBody = " ".repeat(RuleValidator.MAX_RESPONSE_BYTES + 1024)
        val hugeClient = ruleHttpClient { MockReply(oversizedBody, code = 200) }
        val p4 = RuleBasedTransitProvider(hugeClient) { approvedConfig(fullRuleJson) }
        val sizeErr = assertFailsWith<IOException> { p4.search(shanghai, "49") }
        assertTrue(sizeErr.message!!.contains("上限"))

        // 5. successCheck 业务码非 0 抛出可读错误
        val bizErrClient = ruleHttpClient { MockReply("""{"code": 500, "msg": "服务限流"}""") }
        val p5 = RuleBasedTransitProvider(bizErrClient) { approvedConfig(fullRuleJson) }
        val bizErr = assertFailsWith<IOException> { p5.search(shanghai, "49") }
        assertTrue(bizErr.message!!.contains("服务限流"))
    }

    @Test
    fun `只配逆地理不配附近站时仍能按定位解析城市`() = runTest {
        val geocodeOnly = """
            {
              "schemaVersion": 1,
              "name": "只有逆地理",
              "baseUrl": "https://geo-only.example.org",
              "endpoints": {
                "cities": { "static": ["310100"] },
                "search": {
                  "request": { "url": "{{baseUrl}}/search?q={{keyword|url}}" },
                  "lines": { "itemsPath": "$.lines[*]", "lineId": "$.id", "name": "$.name" }
                },
                "line": {
                  "request": { "url": "{{baseUrl}}/line/{{lineId|url}}" },
                  "stops": { "itemsPath": "$.stops[*]", "name": "$.name" }
                },
                "stop": {
                  "request": { "url": "{{baseUrl}}/stop/{{stopId|url}}" },
                  "stops": { "itemsPath": "$", "name": "$.name" }
                },
                "geocode": {
                  "request": { "url": "{{baseUrl}}/geo?lat={{lat}}&lng={{lng}}" },
                  "city": "$.city",
                  "district": "$.district"
                }
              }
            }
        """.trimIndent()
        val client = ruleHttpClient { req ->
            assertEquals("/geo", req.encodedPath)
            MockReply("""{ "city": "上海", "district": "黄浦区" }""")
        }
        val provider = RuleBasedTransitProvider(client) { approvedConfig(geocodeOnly) }
        assertFalse(provider.supportsLocationRadar())
        assertEquals("上海", provider.resolveCityByLocation(31.2304, 121.4737))
        assertEquals("黄浦区", provider.resolveDistrictByLocation(31.2304, 121.4737))
    }

    @Test
    fun `DelegatingCustomTransitProvider 按配置模式动态切换并隔离 cacheKey`() = runTest {
        var current = CustomSourceConfig(mode = CustomSourceMode.PROTOCOL_V1, baseUrl = "https://v1.example.org")
        val v1Client = mockHttpClient { MockReply("""["310100"]""") }
        val rClient = ruleHttpClient { error("should not hit network for static cities") }

        val delegating = DelegatingCustomTransitProvider(
            protocolProvider = CustomTransitProvider(v1Client) { current },
            ruleProvider = RuleBasedTransitProvider(rClient) { current },
            configProvider = { current }
        )

        assertTrue(delegating.cacheKey.startsWith("v1:"))
        assertEquals(1, delegating.getSupportedCities().size)

        current = approvedConfig(fullRuleJson)
        assertTrue(delegating.cacheKey.startsWith("rule:"))
        assertEquals(2, delegating.getSupportedCities().size)
        assertFalse(delegating.stopDetailIncludesBuses())
    }

    /** 线路详情：主请求给站表，busesRequest 给车；[extract] 为 true 时车辆请求要用主请求响应里的 detail.code */
    private fun twoRequestLineRule(extract: Boolean): String {
        val extractVars = if (extract) """"extractVars": { "code": "$.code" },""" else ""
        val busesUrl = if (extract) "{{baseUrl}}/rt?code={{detail.code|url}}" else "{{baseUrl}}/rt?lineId={{lineId|url}}"
        return """
            {
              "schemaVersion": 1,
              "name": "两段请求",
              "baseUrl": "https://two.example.org",
              "endpoints": {
                "cities": { "static": ["310100"] },
                "search": {
                  "request": { "url": "{{baseUrl}}/all" },
                  "lines": { "itemsPath": "$.lines[*]", "lineId": "$.id", "name": "$.name" }
                },
                "line": {
                  "request": { "url": "{{baseUrl}}/line?id={{lineId|url}}" },
                  $extractVars
                  "stops": { "itemsPath": "$.stops[*]", "name": "$.name" },
                  "busesRequest": {
                    "request": { "url": "$busesUrl" },
                    "buses": { "itemsPath": "$.buses[*]", "busId": "$.vid", "order": "$.order" }
                  }
                },
                "stop": {
                  "request": { "url": "{{baseUrl}}/stop" },
                  "stops": { "itemsPath": "$", "name": "$.name" }
                }
              }
            }
        """.trimIndent()
    }

    /**
     * /line 在回应前等 /rt 到达：两段同时发时 /rt 会先到，串行时等不到（超时后照常回应，记成没并发）。
     * @return (detail, /line 回应前 /rt 有没有到)
     */
    private suspend fun fetchTwoRequestLine(extract: Boolean): Pair<com.trackr.core.model.BusLineDetail, Boolean> {
        val rtArrived = CompletableDeferred<Unit>()
        var overlapped = false
        val client = ruleHttpClient { req ->
            when (req.encodedPath) {
                "/line" -> {
                    overlapped = withTimeoutOrNull(1_000) { rtArrived.await() } != null
                    MockReply("""{"code":"C9","stops":[{"name":"A"},{"name":"B"},{"name":"C"}]}""")
                }
                "/rt" -> {
                    rtArrived.complete(Unit)
                    if (extract) assertEquals("C9", req.queryParameter("code"))
                    MockReply("""{"buses":[{"vid":"v1","order":2}]}""")
                }
                else -> MockReply("{}", 404)
            }
        }
        val provider = RuleBasedTransitProvider(client) { approvedConfig(twoRequestLineRule(extract)) }
        return provider.getLineDetail(shanghai, LineDetailRequest("L1")) to overlapped
    }

    @Test
    fun `busesRequest 不依赖主请求响应时两段同时发`() = runTest {
        val (detail, overlapped) = fetchTwoRequestLine(extract = false)
        assertTrue(overlapped, "没有 extractVars 时车辆请求应和主请求同时发出")
        assertEquals(listOf("A", "B", "C"), detail.stops.map { it.name })
        assertEquals(listOf("v1"), detail.buses.map { it.busId })
        assertEquals(2, detail.buses.single().order)
    }

    @Test
    fun `busesRequest 引用 detail 变量时等主请求回来再发`() = runTest {
        val (detail, overlapped) = fetchTwoRequestLine(extract = true)
        assertFalse(overlapped)
        assertEquals(listOf("v1"), detail.buses.map { it.busId })
    }

    private fun retryRuleJson() = """
        {
          "schemaVersion": 1,
          "name": "重试测试规则",
          "baseUrl": "https://retry.example.org",
          "defaultRequest": {
            "successCheck": { "path": "$.jsonr.status", "equals": "00", "messagePath": "$.jsonr.errmsg" }
          },
          "endpoints": {
            "cities": { "static": ["310100"] },
            "search": {
              "request": { "url": "{{baseUrl}}/search" },
              "lines": { "itemsPath": "$.lines[*]", "lineId": "$.id", "name": "$.name" }
            },
            "stop": {
              "request": { "url": "{{baseUrl}}/stop" },
              "stops": { "itemsPath": "$", "name": "$.name" }
            },
            "line": {
              "request": { "url": "{{baseUrl}}/line?id={{lineId|url}}" },
              "line": {
                "lineId": "$.jsonr.data.lineId",
                "name": "$.jsonr.data.name",
                "startStop": "$.jsonr.data.startSn",
                "endStop": "$.jsonr.data.endSn"
              },
              "stops": { "itemsPath": "$.jsonr.data.stops[*]", "name": "$.name" },
              "buses": { "itemsPath": "$.jsonr.data.buses[*]", "busId": "$.id", "order": "$.order" }
            }
          }
        }
    """.trimIndent()

    @Test
    fun `上游提示请重试的业务错误自动退避并重发`() = runTest {
        var calls = 0
        val client = ruleHttpClient { _ ->
            calls++
            if (calls == 1) {
                MockReply("""{"jsonr":{"status":"-1","errmsg":"异常信息，请重试"}}""")
            } else {
                MockReply("""{"jsonr":{"status":"00","data":{"lineId":"L1","name":"740路","startSn":"A","endSn":"B","stops":[{"name":"A"}],"buses":[]}}}""")
            }
        }
        val provider = RuleBasedTransitProvider(client) { approvedConfig(retryRuleJson()) }
        val detail = provider.getLineDetail(shanghai, LineDetailRequest("L1"))
        assertEquals(2, calls)
        assertEquals("740路", detail.line.name)
    }

    @Test
    fun `确定性业务错误不重试`() = runTest {
        var calls = 0
        val client = ruleHttpClient { _ ->
            calls++
            MockReply("""{"jsonr":{"status":"100016","errmsg":"参数错误"}}""")
        }
        val provider = RuleBasedTransitProvider(client) { approvedConfig(retryRuleJson()) }
        val error = assertFailsWith<IOException> {
            provider.getLineDetail(shanghai, LineDetailRequest("L1"))
        }
        assertEquals(1, calls)
        assertTrue(error.message.orEmpty().contains("参数错误"))
    }

    @Test
    fun `路线规划传入标准adcode时映射为规则城市编号`() = runTest {
        val ruleJson = """
            {
              "schemaVersion": 1,
              "name": "城市编号映射测试规则",
              "baseUrl": "https://citymap.example.org",
              "defaultRequest": {
                "successCheck": { "path": "$.jsonr.status", "equals": "00", "messagePath": "$.jsonr.errmsg" }
              },
              "endpoints": {
                "cities": {
                  "request": { "url": "{{baseUrl}}/cities" },
                  "itemsPath": "$.jsonr.data.cities[*]",
                  "cityId": "$.cityId",
                  "cityName": "$.cityName",
                  "pinyin": "$.pinyin",
                  "province": "$.cityProvince"
                },
                "search": {
                  "request": { "url": "{{baseUrl}}/search" },
                  "lines": { "itemsPath": "$.lines[*]", "lineId": "$.id", "name": "$.name" }
                },
                "stop": {
                  "request": { "url": "{{baseUrl}}/stop" },
                  "stops": { "itemsPath": "$", "name": "$.name" }
                },
                "line": {
                  "request": { "url": "{{baseUrl}}/line?city={{city.cityId}}&id={{lineId|url}}" },
                  "line": {
                    "lineId": "$.jsonr.data.lineId",
                    "name": "$.jsonr.data.name",
                    "startStop": "$.jsonr.data.startSn",
                    "endStop": "$.jsonr.data.endSn"
                  },
                  "stops": { "itemsPath": "$.jsonr.data.stops[*]", "name": "$.name" },
                  "buses": { "itemsPath": "$.jsonr.data.buses[*]", "busId": "$.id", "order": "$.order" }
                }
              }
            }
        """.trimIndent()
        var sentCity: String? = null
        val client = ruleHttpClient { req ->
            when (req.encodedPath) {
                "/cities" -> MockReply(
                    """{"jsonr":{"status":"00","data":{"cities":[{"cityId":"076","cityName":"西安","pinyin":"XiAn","cityProvince":"陕西"}]}}}"""
                )
                "/line" -> {
                    sentCity = req.queryParameter("city")
                    MockReply("""{"jsonr":{"status":"00","data":{"lineId":"L1","name":"740路","startSn":"A","endSn":"B","stops":[{"name":"A"}],"buses":[]}}}""")
                }
                else -> MockReply("{}", 404)
            }
        }
        val provider = RuleBasedTransitProvider(client) { approvedConfig(ruleJson) }
        val catalog = provider.getSupportedCities()
        assertEquals("076", catalog.single().cityId)
        assertEquals("610100", catalog.single().cityCode)
        val xianAdcode = TransitCity(cityId = "610100", cityName = "西安", cityCode = "610100")
        val detail = provider.getLineDetail(xianAdcode, LineDetailRequest("L1"))
        assertEquals("076", sentCity)
        assertEquals("740路", detail.line.name)
    }

    @Test
    fun `路线规划线路名带路后缀时仍能匹配数据源纯编号线路`() = runTest {
        val ruleJson = """
            {
              "schemaVersion": 1,
              "name": "线路名后缀匹配测试规则",
              "baseUrl": "https://linename.example.org",
              "defaultRequest": {
                "successCheck": { "path": "$.jsonr.status", "equals": "00", "messagePath": "$.jsonr.errmsg" }
              },
              "endpoints": {
                "cities": { "static": ["076"] },
                "search": {
                  "request": { "url": "{{baseUrl}}/cityLineList?city={{city.cityId}}" },
                  "keywordFilter": ["name", "lineNo", "startStop", "endStop"],
                  "lines": {
                    "mode": "flat",
                    "itemsPath": "$.jsonr.data.allLines.all[*]",
                    "lineId": "$.lineId",
                    "name": "$.lineName",
                    "lineNo": "$.lineName",
                    "startStop": "$.startStopName",
                    "endStop": "$.endStopName"
                  }
                },
                "stop": { "request": { "url": "{{baseUrl}}/stop" }, "stops": { "itemsPath": "$", "name": "$.name" } },
                "line": {
                  "request": { "url": "{{baseUrl}}/line?id={{lineId}}" },
                  "line": { "lineId": "$.lineId", "name": "$.name", "startStop": "$.startSn", "endStop": "$.endSn" },
                  "stops": { "itemsPath": "$.stops[*]", "name": "$.name" },
                  "buses": { "itemsPath": "$.buses[*]", "busId": "$.id", "order": "$.order" }
                }
              }
            }
        """.trimIndent()
        val catalogJson = """
            {"jsonr":{"status":"00","data":{"allLines":{"all":[
              {"lineId":"L740","lineName":"740","startStopName":"樊家十字","endStopName":"太乙小学"},
              {"lineId":"L7","lineName":"7","startStopName":"A","endStopName":"B"},
              {"lineId":"L74","lineName":"74","startStopName":"C","endStopName":"D"},
              {"lineId":"L901","lineName":"901区间","startStopName":"E","endStopName":"F"}
            ]}}}}
        """.trimIndent()
        val client = ruleHttpClient { _ -> MockReply(catalogJson) }
        val provider = RuleBasedTransitProvider(client) { approvedConfig(ruleJson) }
        val city = TransitCity(cityId = "076", cityName = "西安", cityCode = "610100")

        // 高德路线规划给出「740路」，数据源线路名是纯编号「740」
        val byRoadSuffix = provider.search(city, "740路")
        assertEquals(listOf("740"), byRoadSuffix.lines.map { it.name })

        // 区间/纯编号同样可命中，且不误命中短编号
        assertEquals(listOf("901区间"), provider.search(city, "901").lines.map { it.name })
        assertEquals(listOf("7"), provider.search(city, "7路").lines.map { it.name })
        // 站名关键字仍走原有子串匹配
        assertEquals(listOf("740"), provider.search(city, "樊家十字").lines.map { it.name })
    }

    @Test
    fun `真实站距数组解析并修正车辆段内进度`() = runTest {
        val rule = """
            {
              "schemaVersion": 1,
              "name": "真实站距规则",
              "baseUrl": "https://stopdist.example.org",
              "endpoints": {
                "cities": { "static": ["310100"] },
                "search": {
                  "request": { "url": "{{baseUrl}}/search" },
                  "lines": { "mode": "flat", "itemsPath": "$.lines[*]", "lineId": "$.lineId", "name": "$.name" }
                },
                "stop": { "request": { "url": "{{baseUrl}}/stop" }, "stops": { "itemsPath": "$", "name": "$.name" } },
                "line": {
                  "request": { "url": "{{baseUrl}}/line" },
                  "line": {
                    "lineId": "$.line.lineId", "name": "$.line.name",
                    "startStop": "$.line.startStop", "endStop": "$.line.endStop"
                  },
                  "stops": { "itemsPath": "$.stops[*]", "name": "$.name" },
                  "targetOrder": "$.targetOrder",
                  "busesRequest": {
                    "request": { "url": "{{baseUrl}}/buses" },
                    "stopDistances": { "itemsPath": "$.stopDistances[*]", "value": {} },
                    "buses": {
                      "itemsPath": "$.buses[*]",
                      "busId": "$.id",
                      "order": "$.order",
                      "distanceToTargetMeters": "$.distanceToTgt"
                    }
                  }
                }
              }
            }
        """.trimIndent()
        val lineJson = """
            {
              "line": { "lineId": "L1", "name": "1路", "startStop": "A", "endStop": "D" },
              "stops": [ { "name": "A" }, { "name": "B" }, { "name": "C" }, { "name": "D" } ],
              "targetOrder": 3
            }
        """.trimIndent()
        val busesJson = """
            {
              "stopDistances": [0.0, 1000.0, 800.0, 500.0],
              "buses": [
                { "id": "b_eq", "order": 3, "distanceToTgt": 200 },
                { "id": "b_lt", "order": 2, "distanceToTgt": 1000 }
              ]
            }
        """.trimIndent()
        val client = ruleHttpClient { req ->
            when {
                req.url.endsWith("/buses") -> MockReply(busesJson)
                req.url.endsWith("/line") -> MockReply(lineJson)
                else -> MockReply("""{"lines":[]}""")
            }
        }
        val provider = RuleBasedTransitProvider(client) { approvedConfig(rule) }
        val detail = provider.getLineDetail(shanghai, LineDetailRequest("L1"))

        assertEquals(listOf(0.0, 1000.0, 800.0, 500.0), detail.stopDistancesMeters)
        assertEquals(2, detail.buses.size)
        val byId = detail.buses.associateBy { it.busId }
        // b_eq 在 2→3 段（长 800m），距第 3 站 200m → 0.75
        assertEquals(0.75f, byId.getValue("b_eq").segmentProgress, 0.001f)
        // b_lt 在 1→2 段（长 1000m），距第 3 站 = 800 + 200 = 1000m → 0.8
        assertEquals(0.8f, byId.getValue("b_lt").segmentProgress, 0.001f)
    }

    @Test
    fun `规则未提供站距时由站表坐标推算供走向条使用`() = runTest {
        val rule = """
            {
              "schemaVersion": 1,
              "name": "坐标兜底站距规则",
              "baseUrl": "https://stopdist.example.org",
              "endpoints": {
                "cities": { "static": ["310100"] },
                "search": {
                  "request": { "url": "{{baseUrl}}/search" },
                  "lines": { "mode": "flat", "itemsPath": "$.lines[*]", "lineId": "$.lineId", "name": "$.name" }
                },
                "stop": { "request": { "url": "{{baseUrl}}/stop" }, "stops": { "itemsPath": "$", "name": "$.name" } },
                "line": {
                  "request": { "url": "{{baseUrl}}/line" },
                  "line": { "lineId": "$.line.lineId", "name": "$.line.name" },
                  "stops": {
                    "itemsPath": "$.stops[*]", "name": "$.name", "order": "$.order",
                    "lat": "$.lat", "lng": "$.lng"
                  }
                }
              }
            }
        """.trimIndent()
        val lineJson = """
            {
              "line": { "lineId": "L1", "name": "1路" },
              "stops": [
                { "name": "A", "order": 1, "lat": 31.23000, "lng": 121.47000 },
                { "name": "B", "order": 2, "lat": 31.23000, "lng": 121.47100 },
                { "name": "C", "order": 3, "lat": 31.23000, "lng": 121.47300 },
                { "name": "D", "order": 4, "lat": 31.23200, "lng": 121.47300 }
              ]
            }
        """.trimIndent()
        val client = ruleHttpClient { req ->
            when {
                req.url.endsWith("/line") -> MockReply(lineJson)
                else -> MockReply("""{"lines":[]}""")
            }
        }
        val provider = RuleBasedTransitProvider(client) { approvedConfig(rule) }
        val detail = provider.getLineDetail(shanghai, LineDetailRequest("L1"))

        assertEquals(4, detail.stops.size)
        assertEquals(4, detail.stopDistancesMeters.size)
        assertEquals(0.0, detail.stopDistancesMeters[0])
        assertEquals(95.2, detail.stopDistancesMeters[1], 3.0)
        assertEquals(190.4, detail.stopDistancesMeters[2], 5.0)
        assertEquals(222.4, detail.stopDistancesMeters[3], 5.0)
    }

    @Test
    fun `方向隔离 两个方向各自解析自己的站距数组`() = runTest {
        val rule = """
            {
              "schemaVersion": 1,
              "name": "方向隔离站距规则",
              "baseUrl": "https://direction.example.org",
              "endpoints": {
                "cities": { "static": ["310100"] },
                "search": {
                  "request": { "url": "{{baseUrl}}/search" },
                  "lines": { "mode": "flat", "itemsPath": "$.lines[*]", "lineId": "$.lineId", "name": "$.name" }
                },
                "stop": { "request": { "url": "{{baseUrl}}/stop" }, "stops": { "itemsPath": "$", "name": "$.name" } },
                "line": {
                  "request": { "url": "{{baseUrl}}/line?lineId={{lineId}}" },
                  "line": { "lineId": "$.line.lineId", "name": "$.line.name" },
                  "stops": { "itemsPath": "$.stops[*]", "name": "$.name", "order": "$.order" },
                  "targetOrder": "$.targetOrder",
                  "busesRequest": {
                    "request": { "url": "{{baseUrl}}/buses?lineId={{lineId}}" },
                    "stopDistances": { "itemsPath": "$.stopDistances[*]", "value": {} },
                    "buses": {
                      "itemsPath": "$.buses[*]",
                      "busId": "$.id",
                      "order": "$.order",
                      "distanceToTargetMeters": "$.distanceToTgt"
                    }
                  }
                }
              }
            }
        """.trimIndent()
        fun lineJson(id: String) = """
            {
              "line": { "lineId": "$id", "name": "1路" },
              "stops": [
                {"name":"A","order":1}, {"name":"B","order":2},
                {"name":"C","order":3}, {"name":"D","order":4}
              ],
              "targetOrder": 3
            }
        """.trimIndent()
        fun busesJson(distances: String) = """
            {
              "stopDistances": $distances,
              "buses": [ { "id": "b1", "order": 3, "distanceToTgt": 200 } ]
            }
        """.trimIndent()
        val client = ruleHttpClient { req ->
            when {
                req.url.contains("/buses?lineId=L1") -> MockReply(busesJson("[0.0, 1000.0, 800.0, 500.0]"))
                req.url.contains("/buses?lineId=L2") -> MockReply(busesJson("[0.0, 500.0, 400.0, 300.0]"))
                req.url.contains("/line?lineId=L1") -> MockReply(lineJson("L1"))
                req.url.contains("/line?lineId=L2") -> MockReply(lineJson("L2"))
                else -> MockReply("""{"lines":[]}""")
            }
        }
        val provider = RuleBasedTransitProvider(client) { approvedConfig(rule) }
        val a = provider.getLineDetail(shanghai, LineDetailRequest("L1"))
        val b = provider.getLineDetail(shanghai, LineDetailRequest("L2"))

        assertEquals(listOf(0.0, 1000.0, 800.0, 500.0), a.stopDistancesMeters)
        assertEquals(listOf(0.0, 500.0, 400.0, 300.0), b.stopDistancesMeters)
        assertEquals(0.75f, a.buses.single().segmentProgress, 0.001f)
        assertEquals(0.50f, b.buses.single().segmentProgress, 0.001f)
    }

    @Test
    fun `数组对齐 站表 order 跳号时拒绝真实站距`() = runTest {
        val rule = """
            {
              "schemaVersion": 1,
              "name": "数组对齐站距规则",
              "baseUrl": "https://align.example.org",
              "endpoints": {
                "cities": { "static": ["310100"] },
                "search": {
                  "request": { "url": "{{baseUrl}}/search" },
                  "lines": { "mode": "flat", "itemsPath": "$.lines[*]", "lineId": "$.lineId", "name": "$.name" }
                },
                "stop": { "request": { "url": "{{baseUrl}}/stop" }, "stops": { "itemsPath": "$", "name": "$.name" } },
                "line": {
                  "request": { "url": "{{baseUrl}}/line" },
                  "line": { "lineId": "$.line.lineId", "name": "$.line.name" },
                  "stops": { "itemsPath": "$.stops[*]", "name": "$.name", "order": "$.order" },
                  "targetOrder": "$.targetOrder",
                  "busesRequest": {
                    "request": { "url": "{{baseUrl}}/buses" },
                    "stopDistances": { "itemsPath": "$.stopDistances[*]", "value": {} },
                    "buses": {
                      "itemsPath": "$.buses[*]",
                      "busId": "$.id",
                      "order": "$.order",
                      "distanceToTargetMeters": "$.distanceToTgt"
                    }
                  }
                }
              }
            }
        """.trimIndent()
        val lineJson = """
            {
              "line": { "lineId": "L1", "name": "1路" },
              "stops": [
                {"name":"A","order":1}, {"name":"B","order":2},
                {"name":"D","order":4}, {"name":"E","order":5}
              ],
              "targetOrder": 4
            }
        """.trimIndent()
        val busesJson = """
            {
              "stopDistances": [0.0, 1000.0, 800.0, 500.0],
              "buses": [ { "id": "b1", "order": 4, "distanceToTgt": 200 } ]
            }
        """.trimIndent()
        val client = ruleHttpClient { req ->
            when {
                req.url.endsWith("/buses") -> MockReply(busesJson)
                req.url.endsWith("/line") -> MockReply(lineJson)
                else -> MockReply("""{"lines":[]}""")
            }
        }
        val provider = RuleBasedTransitProvider(client) { approvedConfig(rule) }
        val detail = provider.getLineDetail(shanghai, LineDetailRequest("L1"))

        assertTrue(detail.stopDistancesMeters.isEmpty())
        assertEquals(1.0f, detail.buses.single().segmentProgress, 0.001f)
    }
}
