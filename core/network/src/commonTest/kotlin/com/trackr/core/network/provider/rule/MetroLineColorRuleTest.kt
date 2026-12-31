package com.trackr.core.network.provider.rule

import com.trackr.core.model.CustomSourceConfig
import com.trackr.core.model.CustomSourceMode
import com.trackr.core.model.TransitCity
import com.trackr.core.network.provider.custom.CustomTransitProvider
import com.trackr.core.network.remote.common.createRuleHttpClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** 地铁线路识别色：完全由规则里的两个实时端点驱动，城市码与版本号动态取得，源码零色值常量。 */
class MetroLineColorRuleTest {

    private val ruleJson = """
        {
          "schemaVersion": 1,
          "name": "线路色规则测试",
          "baseUrl": "https://metro.example.org",
          "defaultRequest": {
            "method": "GET",
            "response": [ { "extract": { "after": "**YGKJ", "beforeLast": "YGKJ##" } } ]
          },
          "endpoints": {
            "cities": {
              "request": { "url": "{{baseUrl}}/goocity/city/moreCities" },
              "itemsPath": "$.jsonr.data.cities[*]",
              "cityId": "$.cityId",
              "cityName": "$.cityName"
            },
            "search": {
              "request": { "url": "{{baseUrl}}/search" },
              "lines": { "itemsPath": "$.lines[*]", "name": "$.name", "lineId": "$.lineId" }
            },
            "line": {
              "request": { "url": "{{baseUrl}}/line" },
              "line": { "lineId": "$.line.lineId", "name": "$.line.name" },
              "stops": { "itemsPath": "$.stops[*]", "name": "$.name", "order": "$.order" }
            },
            "stop": {
              "request": { "url": "{{baseUrl}}/stop" },
              "stops": { "itemsPath": "$", "name": "$.name" }
            },
            "metroLineColors": {
              "request": {
                "url": "{{baseUrl}}/subway-v2/mapurl.action",
                "skipDefaultSuccessCheck": true,
                "response": [],
                "query": { "cityId": "{{city.cityId}}" }
              },
              "dataUrlPath": "$.{{city.cityId}}.url",
              "dataRequest": {
                "url": "{{baseUrl}}/",
                "skipDefaultSuccessCheck": true,
                "response": [],
                "query": { "cityId": "{{city.cityId}}" }
              },
              "itemsPath": "$.l[*]",
              "name": "$.name",
              "color": "$.color"
            }
          }
        }
    """.trimIndent()

    private val config: CustomSourceConfig = run {
        val inspected = RuleValidator.inspect(ruleJson)
        require(inspected is RuleValidationResult.Valid) {
            "规则校验失败：${(inspected as RuleValidationResult.Invalid).errors}"
        }
        CustomSourceConfig(
            mode = CustomSourceMode.LOCAL_RULE,
            ruleJson = ruleJson,
            ruleName = inspected.inspection.ruleName,
            ruleDigest = inspected.inspection.digest,
            approvedHostsCsv = inspected.inspection.approvedHostsCsv,
            privacyConfirmed = true
        )
    }

    private val xian = TransitCity(cityId = "6101", cityName = "西安市", cityCode = "610100")

    private fun client(
        onMapUrl: (String) -> Unit = {},
        onData: (String) -> Unit = {}
    ): HttpClient = createRuleHttpClient(
        engine = MockEngine { data ->
            val url = data.url.toString()
            val body = when {
                url.contains("/goocity/city/moreCities") ->
                    "**YGKJ" + """{"jsonr":{"status":"00","data":{"cities":[{"cityId":"076","cityName":"西安","cityProvince":"陕西","hot":1}]}}}""" + "YGKJ##"
                url.contains("/subway-v2/mapurl.action") -> {
                    onMapUrl(url)
                    """{"076":{"url":"https://metro.example.org/subway-v2/mapdata/076/2233","v":"2233"}}"""
                }
                url.contains("/mapdata/076/2233") -> {
                    onData(url)
                    """{"l":[{"name":"2号线","color":"255,0,0"},{"name":"4号线","color":"12,195,163"},{"name":"坏值","color":"not-rgb"}]}"""
                }
                else -> """{}"""
            }
            respond(
                content = body,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "application/json; charset=utf-8")
            )
        }
    )

    @Test
    fun `实时查询把标准城市归一为规则城市码并按版本入口动态取色`() = runTest {
        val cities = mutableListOf<String>()
        val dataUrls = mutableListOf<String>()
        val provider = RuleBasedTransitProvider(client(
            onMapUrl = { cities += it },
            onData = { dataUrls += it }
        )) { config }

        val colors = provider.getMetroLineColors(xian)

        assertEquals(mapOf("2号线" to "255,0,0", "4号线" to "12,195,163"), colors)
        assertEquals(1, cities.size)
        assertEquals(true, cities.single().contains("cityId=076"))
        assertEquals(listOf("https://metro.example.org/subway-v2/mapdata/076/2233?cityId=076"), dataUrls)
    }

    @Test
    fun `代理数据源转发实时线路色而不是落到接口默认空表`() = runTest {
        var current = config
        val ruleProvider = RuleBasedTransitProvider(client()) { current }
        val delegating = DelegatingCustomTransitProvider(
            protocolProvider = CustomTransitProvider(client()) { current },
            ruleProvider = ruleProvider,
            configProvider = { current }
        )

        assertEquals("255,0,0", delegating.getMetroLineColors(xian)["2号线"])
    }

    @Test
    fun `版本入口没有当前城市地址时返回空表而不猜地址`() = runTest {
        val emptyClient = createRuleHttpClient(
            engine = MockEngine { data ->
                val body = when {
                    data.url.toString().contains("/goocity/city/moreCities") ->
                        "**YGKJ" + """{"jsonr":{"status":"00","data":{"cities":[{"cityId":"076","cityName":"西安"}]}}}""" + "YGKJ##"
                    data.url.toString().contains("/subway-v2/mapurl.action") -> """{}"""
                    else -> error("不应请求未声明的数据地址：${data.url}")
                }
                respond(
                    content = body,
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json; charset=utf-8")
                )
            }
        )
        val provider = RuleBasedTransitProvider(emptyClient) { config }
        assertEquals(emptyMap(), provider.getMetroLineColors(xian))
    }
}
