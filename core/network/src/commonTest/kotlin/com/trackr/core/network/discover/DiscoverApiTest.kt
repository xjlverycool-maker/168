package com.trackr.core.network.discover

import com.trackr.core.model.CustomSourceConfig
import com.trackr.core.model.CustomSourceMode
import com.trackr.core.network.testing.MockReply
import com.trackr.core.network.testing.mockHttpClient
import com.trackr.core.network.testing.unusedHttpClient
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DiscoverApiTest {
    private val minimal = """{"jsonr":{"status":"00","errmsg":"","data":{
        "title":"一觉醒来「西安」发生了什么?","cityName":"西安","dt":"2026-12-19",
        "hots":[{"title":"热点一","desc":"说明","img":"javascript:alert(1)","link":"https://example.com/a","publishDate":"2026-12-19 08:00:00"}]
    }}}"""

    private val noHots = """{"jsonr":{"status":"00","errmsg":"","data":{
        "title":"「快乐速递」","cityName":"","dt":"2025-09-11",
        "hots":[]
    }}}"""

    private val ruleConfig = CustomSourceConfig(
        mode = CustomSourceMode.LOCAL_RULE,
        ruleJson = DiscoveryRuleFixtures.V2_MINIMAL_RULE,
        ruleName = "本地规则",
        ruleDigest = "test-digest",
        approvedHostsCsv = DiscoveryRuleFixtures.expectedHosts.joinToString(","),
        privacyConfirmed = true,
    )

    private fun api(reply: String, config: CustomSourceConfig = ruleConfig): RuleAwareDiscoverApi {
        val http = mockHttpClient { request ->
            val expectedHost = DiscoveryRuleFixtures.expectedHosts.first()
            assertEquals("GET", request.data.method.value)
            assertTrue(request.url.startsWith("https://$expectedHost/infoflow/getInfo?"), request.url)
            MockReply(reply)
        }
        return RuleAwareDiscoverApi(httpClient = http, configProvider = { config })
    }

    @Test
    fun localRule_fetchesAndParsesWhitelistedFields() = runTest {
        val feed = api(minimal).getFeed("076", "西安")
        assertEquals("一觉醒来「西安」发生了什么?", feed.title)
        assertEquals("西安", feed.cityName)
        assertEquals("2026-12-19", feed.dt)
        assertEquals("热点一", feed.hots.single().title)
        assertEquals("https://example.com/a", feed.hots.single().link)
        // 非 http/https 的图片地址在解析时清成空串，界面走占位，不交给图片加载器
        assertEquals("", feed.hots.single().img)
    }

    @Test
    fun emptyHots_parsesWithoutHotspotCard() = runTest {
        val feed = api(noHots).getFeed("034", "上海")
        assertEquals("「快乐速递」", feed.title)
        assertTrue(feed.hots.isEmpty())
        assertTrue(!feed.showsHotspotCard, "cityName 为空时顶部卡片不显示城市名")
    }

    @Test
    fun notConfigured_orProtocolMode_isRejectedBeforeNetwork() = runTest {
        val api = RuleAwareDiscoverApi(
            httpClient = unusedHttpClient(),
            configProvider = { CustomSourceConfig(mode = CustomSourceMode.PROTOCOL_V1) },
        )
        assertFailsWith<DiscoverException.NotConfigured> { api.getFeed("076", "西安") }
    }

    @Test
    fun placeholderOrMissingCityIds_areRejectedBeforeNetwork() = runTest {
        val api = RuleAwareDiscoverApi(
            httpClient = unusedHttpClient(),
            configProvider = { ruleConfig },
        )
        listOf("", " ", "current", "custom", "fallback-xian", "my_location", "../076").forEach { bad ->
            assertFailsWith<DiscoverException.InvalidCity>("应拒绝 $bad") { api.getFeed(bad, "西安") }
        }
        assertFailsWith<DiscoverException.InvalidCity> { api.getFeed("076", " ") }
    }

    @Test
    fun statusErrorAndHttpError_areTypedDiscoverErrors() = runTest {
        val apiError = RuleAwareDiscoverApi(
            httpClient = mockHttpClient { MockReply("""{"jsonr":{"status":"99","errmsg":"参数错误"}}""") },
            configProvider = { ruleConfig },
        )
        val apiException = assertFailsWith<DiscoverException.Api> { apiError.getFeed("076", "西安") }
        assertEquals("99", apiException.status)
        assertTrue("参数错误" in apiException.message.orEmpty())

        val httpError = RuleAwareDiscoverApi(
            httpClient = mockHttpClient { MockReply("busy", code = 503) },
            configProvider = { ruleConfig },
        )
        assertEquals(503, assertFailsWith<DiscoverException.Http> { httpError.getFeed("076", "西安") }.status)

        val garbage = RuleAwareDiscoverApi(
            httpClient = mockHttpClient { MockReply("<html>blocked</html>") },
            configProvider = { ruleConfig },
        )
        assertFailsWith<DiscoverException.InvalidResponse> { garbage.getFeed("076", "西安") }
    }
}
