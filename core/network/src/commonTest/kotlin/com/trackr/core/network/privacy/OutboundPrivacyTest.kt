package com.trackr.core.network.privacy

import com.trackr.core.network.remote.common.CleartextHttpPolicy
import com.trackr.core.network.testing.mockHttpClient
import com.trackr.core.network.testing.mockResponse
import com.trackr.core.network.weather.WeatherException
import com.trackr.core.network.weather.WeatherOutboundHosts
import io.ktor.client.request.get
import kotlinx.coroutines.runBlocking
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * M1 出网兜底：
 * - 全库禁止明文 `http://` 出网（仅本机回环 / 模拟器地址例外）；
 * - 天气域名白名单：仅放行已知天气 / 高德域名，广告与追踪域名一律拒绝。
 */
class OutboundPrivacyTest {

    @Test
    fun cleartextPolicy_forbidsPublicHttp_butAllowsLoopbackAndHttps() {
        assertTrue(CleartextHttpPolicy.isForbidden("http://api.caiyunapp.com/v2.5/x/1,2/weather"))
        assertTrue(CleartextHttpPolicy.isForbidden("http://restapi.amap.com/v3/geocode/regeo"))
        assertTrue(CleartextHttpPolicy.isForbidden("http://example.com/"))
        assertFalse(CleartextHttpPolicy.isForbidden("https://api.caiyunapp.com/v2.5/x/1,2/weather"))
        assertFalse(CleartextHttpPolicy.isForbidden("http://localhost:8080/debug"))
        assertFalse(CleartextHttpPolicy.isForbidden("http://127.0.0.1:8080/debug"))
        assertFalse(CleartextHttpPolicy.isForbidden("http://10.0.2.2:8080/debug"))

        val error = assertFailsWith<IOException> {
            CleartextHttpPolicy.requireAllowed("http://api.caiyunapp.com/")
        }
        assertTrue(error.message.orEmpty().contains("明文 HTTP"))
    }

    @Test
    fun httpClient_rejectsCleartextRequest_beforeReachingEngine() = runBlocking {
        var reached = false
        val client = mockHttpClient { request ->
            reached = true
            mockResponse(request, "{}")
        }
        assertFailsWith<IOException> {
            client.get("http://caiyunapp.com/fcgi-bin/v1/coord2text.py?latlng=31,121")
        }
        assertFalse(reached, "明文 HTTP 请求不应到达网络引擎")

        // 回环地址（本机调试）放行
        val reply = client.get("http://127.0.0.1:8080/ping")
        assertEquals(200, reply.status.value)
        assertTrue(reached)
    }

    @Test
    fun weatherWhitelist_allowsKnownHttpsHostsOnly() {
        assertTrue(WeatherOutboundHosts.isAllowed("https://h5.caiyunapp.com/api/ticket"))
        assertTrue(WeatherOutboundHosts.isAllowed("https://api.caiyunapp.com/v1/vehicle_limit"))
        assertTrue(WeatherOutboundHosts.isAllowed("https://caiyunapp.com/fcgi-bin/v1/coord2text.py"))
        assertTrue(WeatherOutboundHosts.isAllowed("https://restapi.amap.com/v3/geocode/regeo"))
        assertTrue(WeatherOutboundHosts.isAllowed("https://starplucker.cyapi.cn/v3/geo/geocode?keyword=x&limit=5&lang=zh_CN"))
        assertTrue(WeatherOutboundHosts.isAllowed("https://starplucker.cyapi.cn/v3/geo/reverse?latitude=45.34&longitude=130.84&lang=zh_CN"))

        // 明文即使域名在白名单也拒绝
        assertFalse(WeatherOutboundHosts.isAllowed("http://api.caiyunapp.com/v1/vehicle_limit"))
        assertFalse(WeatherOutboundHosts.isAllowed("http://starplucker.cyapi.cn/v3/geo/geocode?keyword=x"))
        // 未列入白名单的域名拒绝
        assertFalse(WeatherOutboundHosts.isAllowed("https://evil.example.com/collect"))
        // 裸域不在白名单：只认 starplucker 子域的精确只读路径
        assertFalse(WeatherOutboundHosts.isAllowed("https://cyapi.cn/v3/geo/geocode?keyword=x"))
        // 只读路径白名单：其他路径 / 根路径一律拒绝
        assertFalse(WeatherOutboundHosts.isAllowed("https://starplucker.cyapi.cn/"))
        assertFalse(WeatherOutboundHosts.isAllowed("https://starplucker.cyapi.cn/v3/geo/geocode/extra"))
        assertFalse(WeatherOutboundHosts.isAllowed("https://starplucker.cyapi.cn/v3/user/profile"))
        assertFalse(WeatherOutboundHosts.isAllowed("https://caiyunapp.com/"))
        assertFalse(WeatherOutboundHosts.isAllowed("https://caiyunapp.com/h5/ad.html"))
        // 广告 / 追踪域名单列，永不放行
        assertFalse(WeatherOutboundHosts.isAllowed("https://ctrace.yg84.com/trace"))
        assertFalse(WeatherOutboundHosts.isAllowed("https://gather.colorfulclouds.net/v1/ping"))
        assertTrue("gather.colorfulclouds.net" in WeatherOutboundHosts.BLOCKED_AD_OR_TRACKING)
        assertTrue("ccops.net" in WeatherOutboundHosts.BLOCKED_AD_OR_TRACKING)
        listOf(
            "https://ctrace.yg84.com/trace",
            "https://ssp.yg84.com/ad",
            "https://gather.colorfulclouds.net/v1/ping",
        ).forEach { url ->
            val host = io.ktor.http.Url(url).host
            assertTrue(host in WeatherOutboundHosts.BLOCKED_AD_OR_TRACKING || !WeatherOutboundHosts.isAllowed(url))
            assertFalse(WeatherOutboundHosts.isAllowed(url))
        }
    }

    @Test
    fun weatherWhitelist_requireAllowed_throwsApiExceptionWithCode() {
        val error = assertFailsWith<WeatherException.Api> {
            WeatherOutboundHosts.requireAllowed("https://evil.example.com/steal")
        }
        assertEquals("host_not_allowed", error.status)
        assertTrue(error.message.orEmpty().contains("evil.example.com"))

        val cleartext = assertFailsWith<WeatherException.Api> {
            WeatherOutboundHosts.requireAllowed("http://api.caiyunapp.com/v1/vehicle_limit")
        }
        assertEquals("host_not_allowed", cleartext.status)
    }
}
