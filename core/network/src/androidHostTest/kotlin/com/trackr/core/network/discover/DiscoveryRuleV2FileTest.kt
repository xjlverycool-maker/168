package com.trackr.core.network.discover

import com.trackr.core.network.provider.rule.RuleValidationResult
import com.trackr.core.network.provider.rule.RuleValidator
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 真实规则文件与真实录制响应的端到端校验：
 * 1. `docs/rules/v2高级版规则` 下的真实 v2 规则必须通过 RuleValidator 静态审计；
 * 2. 用规则里 `endpoints.discovery` 的 JSONPath 映射解析 2026-12-19 南京真实录制响应（含包壳）。
 */
class DiscoveryRuleV2FileTest {

    private fun ruleFile(): File {
        // 测试工作目录是模块目录（core/network）
        val dirs = listOf(
            File("../../docs/rules/v2高级版规则"),
            File("docs/rules/v2高级版规则"),
            File("../docs/rules/v2高级版规则"),
        )
        val dir = dirs.firstOrNull { it.isDirectory } ?: error("找不到 v2 规则目录：${dirs.joinToString { it.absolutePath }}")
        return dir.listFiles().orEmpty()
            .firstOrNull { it.isFile && it.name.endsWith("-v2.json") }
            ?: error("找不到 v2 规则文件：${dir.absolutePath}")
    }

    @Test
    fun realV2RuleFile_validates_andDeclaresDiscoveryCapability() {
        val json = ruleFile().readText()
        val valid = assertIs<RuleValidationResult.Valid>(
            RuleValidator.inspect(json),
            "v2 规则校验失败：${(RuleValidator.inspect(json) as? RuleValidationResult.Invalid)?.errors}"
        )
        val inspection = valid.inspection
        assertEquals(2, inspection.document.schemaVersion)
        assertTrue(inspection.capabilities.discovery)
        assertNotNull(inspection.document.endpoints.discovery)
        val discoveryHosts = inspection.hosts.filter { "discovery" in it.endpoints }
        assertEquals(1, discoveryHosts.size, "发现页请求域名要恰好一个：${inspection.hosts}")
        assertTrue(inspection.hosts.size > 1, "发现页配图域名要进 assetHosts 白名单")
        assertTrue("discovery" in discoveryHosts.single().endpoints)
    }

    @Test
    fun realRecordedFeed_parsesWithV2RuleMapping() {
        val json = ruleFile().readText()
        val inspection = (RuleValidator.inspect(json) as RuleValidationResult.Valid).inspection
        val endpoint = inspection.document.endpoints.discovery!!
        val raw = javaClass.getResource("/discover/discover-feed.txt")!!.readText()

        val feed = DiscoveryFeedParser()
            .parse(raw, cityId = "019", cityNameFallback = "南京", endpoint = endpoint)
            .getOrThrow()

        assertEquals("南京", feed.cityName)
        assertEquals("2026-12-19", feed.dt)
        assertEquals(10, feed.hots.size)
        assertEquals(10, feed.wbs.size)
        assertTrue(feed.weather.hourlyList.isNotEmpty())
        assertTrue(feed.weather.tempLow.isNotBlank() && feed.weather.tempHigh.isNotBlank())
        assertTrue(feed.contents.isNotEmpty())
        assertTrue(feed.recruits.isNotEmpty())
        assertTrue(feed.airs.isNotEmpty())
        assertTrue(feed.contents.any { it.title.isNotBlank() && it.tag.isNotBlank() })
        assertTrue(feed.contents.any { it.routeDesc.isNotBlank() }, "演出应保留公交直达指引 routeDesc")
        assertTrue(feed.recruits.all { it.unitName.isNotBlank() && it.job.isNotBlank() })
        assertTrue(feed.airs.all { it.departure.isNotBlank() && it.destination.isNotBlank() })
        assertTrue(feed.airs.all { it.price.isNotBlank() && !it.price.endsWith(".0") })
        assertTrue(feed.showsHotspotCard && feed.hasWeather)
    }
}
