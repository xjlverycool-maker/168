package com.trackr.core.network.provider.rule

import com.trackr.core.model.CustomSourceConfig
import com.trackr.core.model.CustomSourceMode
import com.trackr.core.network.remote.common.createRuleHttpClient
import com.trackr.core.network.testing.MockHandler
import com.trackr.core.network.testing.MockReply
import com.trackr.core.network.testing.MockRequest
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CityLogoAssetTest {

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

    private fun approvedConfig(ruleJson: String): CustomSourceConfig {
        val valid = RuleValidator.inspect(ruleJson) as RuleValidationResult.Valid
        return CustomSourceConfig(
            mode = CustomSourceMode.LOCAL_RULE,
            ruleJson = ruleJson,
            ruleName = valid.inspection.ruleName,
            ruleDigest = valid.inspection.digest,
            approvedHostsCsv = valid.inspection.approvedHostsCsv,
            privacyConfirmed = true
        )
    }

    private val ruleJson = """
        {
          "schemaVersion": 1,
          "name": "图标测试",
          "baseUrl": "https://api.example.org/api",
          "assetHosts": ["img.example.org"],
          "endpoints": {
            "cities": {
              "request": { "method": "GET", "url": "{{baseUrl}}/cities" },
              "itemsPath": "$.cities[*]",
              "cityId": "$.id",
              "cityName": "$.name",
              "isHot": "$.hot",
              "logoUrl": "$.logo"
            },
            "search": {
              "request": { "method": "GET", "url": "{{baseUrl}}/lines?q={{keyword|url}}" },
              "lines": { "mode": "flat", "itemsPath": "$.data[*]", "lineId": "$.id", "name": "$.name" }
            },
            "line": {
              "request": { "method": "GET", "url": "{{baseUrl}}/lines/{{lineId|url}}" },
              "line": { "lineId": "$.route.id", "name": "$.route.name" },
              "stops": { "itemsPath": "$.route.stops[*]", "stopId": "$.id", "name": "$.name" }
            },
            "stop": {
              "request": { "method": "GET", "url": "{{baseUrl}}/stops/{{stopId|url}}" },
              "stops": {
                "itemsPath": "$",
                "stopId": "$.stop.id",
                "name": "$.stop.name",
                "lat": "$.stop.lat",
                "lng": "$.stop.lng"
              }
            }
          }
        }
    """.trimIndent()

    private fun client() = ruleHttpClient { req ->
        when (req.encodedPath) {
            "/api/cities" -> MockReply(
                """
                {
                  "cities": [
                    { "id": "1", "name": "北京", "hot": true, "logo": "https://img.example.org/beijing" },
                    { "id": "2", "name": "上海", "hot": false, "logo": "https://evil.example.com/shanghai" }
                  ]
                }
                """.trimIndent()
            )
            "/beijing" -> MockReply("PNGDATA")
            else -> MockReply("{}", 404)
        }
    }

    @Test
    fun keepsLogoOnlyForApprovedAssetHosts() = runTest {
        val config = approvedConfig(ruleJson)
        val provider = RuleBasedTransitProvider(client()) { config }
        val cities = provider.getSupportedCities()
        assertEquals("https://img.example.org/beijing", cities[0].logoUrl)
        assertNull(cities[1].logoUrl)
    }

    @Test
    fun fetchAssetReturnsBytesForApprovedHost() = runTest {
        val config = approvedConfig(ruleJson)
        val provider = RuleBasedTransitProvider(client()) { config }
        val bytes = provider.fetchAsset("https://img.example.org/beijing")
        assertEquals("PNGDATA", bytes?.decodeToString())
    }

    @Test
    fun fetchAssetRejectsUnapprovedOrInsecureUrls() = runTest {
        val config = approvedConfig(ruleJson)
        val provider = RuleBasedTransitProvider(client()) { config }
        assertNull(provider.fetchAsset("https://evil.example.com/shanghai"))
        assertNull(provider.fetchAsset("http://img.example.org/beijing"))
    }
}
