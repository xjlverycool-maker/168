package com.trackr.core.network.provider.rule

import com.trackr.core.network.discover.DiscoveryRuleFixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** schemaVersion 2 的 `endpoints.discovery` 静态校验与隐私审计测试 */
class DiscoveryRuleValidationTest {

    @Test
    fun v2RuleWithDiscovery_validates_andListsDiscoveryHostInPrivacyAudit() {
        val valid = assertIs<RuleValidationResult.Valid>(
            RuleValidator.inspect(DiscoveryRuleFixtures.V2_MINIMAL_RULE)
        )
        val inspection = valid.inspection
        assertTrue(inspection.capabilities.discovery)
        val discoveryHost = DiscoveryRuleFixtures.expectedHosts.first()
        val host = inspection.hosts.firstOrNull { it.host == discoveryHost }
            ?: error("应审计到发现接口域名：${inspection.hosts}")
        assertTrue("discovery" in host.endpoints)
        // 配置了 assetHosts 的图片域名也会进入确认清单
        assertEquals(
            DiscoveryRuleFixtures.expectedHosts,
            inspection.hosts.map { it.host }.toSet()
        )
        assertTrue(inspection.hosts.none { it.receivesLocation }, "发现页请求不携带用户定位")
    }

    @Test
    fun schemaV1WithDiscoveryEndpoint_isRejected() {
        val json = DiscoveryRuleFixtures.V2_MINIMAL_RULE.replace("\"schemaVersion\": 2", "\"schemaVersion\": 1")
        val invalid = assertIs<RuleValidationResult.Invalid>(RuleValidator.inspect(json))
        assertTrue(invalid.errors.any { it.contains("endpoints.discovery 需要 schemaVersion 2") }, invalid.errors.toString())
    }

    @Test
    fun declaredDiscoveryCapability_withoutEndpoint_isRejected() {
        val json = DiscoveryRuleFixtures.V2_MINIMAL_RULE.replaceFirst(
            "\"discovery\": {",
            "\"__disabled_discovery\": {"
        )
        val invalid = assertIs<RuleValidationResult.Invalid>(RuleValidator.inspect(json))
        assertTrue(
            invalid.errors.any { it.contains("capabilities.discovery 声明为 true，但未配置 endpoints.discovery") },
            invalid.errors.toString()
        )
    }

    @Test
    fun invalidDiscoveryJsonPath_isRejectedWithFieldLocation() {
        val json = DiscoveryRuleFixtures.V2_MINIMAL_RULE.replace(
            "\"itemsPath\": \"$.jsonr.data.hots[*]\"",
            "\"itemsPath\": \"jsonr.data.hots\""
        )
        val invalid = assertIs<RuleValidationResult.Invalid>(RuleValidator.inspect(json))
        assertTrue(
            invalid.errors.any { it.contains("endpoints.discovery.hots.itemsPath") && it.contains("必须以 $ 开头") },
            invalid.errors.toString()
        )
    }

    @Test
    fun v2WithoutDiscovery_stillValidatesAndReportsCapabilityFalse() {
        val root = RuleValidator.ruleJson.parseToJsonElement(DiscoveryRuleFixtures.V2_MINIMAL_RULE)
            as kotlinx.serialization.json.JsonObject
        val eps = root["endpoints"] as kotlinx.serialization.json.JsonObject
        val slim = kotlinx.serialization.json.JsonObject(
            root + mapOf(
                "endpoints" to kotlinx.serialization.json.JsonObject(eps - "discovery"),
                "capabilities" to kotlinx.serialization.json.JsonObject(emptyMap())
            )
        )
        val valid = assertIs<RuleValidationResult.Valid>(RuleValidator.inspect(slim.toString()))
        assertTrue(!valid.inspection.capabilities.discovery)
    }
}
