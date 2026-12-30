package com.trackr.core.data.city

import com.trackr.core.model.BusLineDetail
import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.BusLineSummary
import com.trackr.core.model.CityWeather
import com.trackr.core.model.CustomSourceConfig
import com.trackr.core.model.CustomSourceMode
import com.trackr.core.model.DataSourceType
import com.trackr.core.model.LineTimetable
import com.trackr.core.model.NearbyStop
import com.trackr.core.model.TransitCity
import com.trackr.core.model.TransitNotice
import com.trackr.core.model.TransitSearchResult
import com.trackr.core.network.provider.ITransitProvider
import com.trackr.core.network.provider.model.LineDetailRequest
import com.trackr.core.network.provider.model.StopDetailRequest
import com.trackr.core.network.remote.common.createTrackrHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 远端城市数据源：Ktor MockEngine 覆盖成功解析、HTTP 错误、超时、非法 JSON、字段/大小限制与脱敏。 */
@RunWith(RobolectricTestRunner::class)
class ConfiguredCityRemoteDataSourceTest {

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private fun protocolConfig(baseUrl: String = "https://bus.example.com/", token: String = "secret-token") =
        CustomSourceConfig(mode = CustomSourceMode.PROTOCOL_V1, baseUrl = baseUrl, token = token)

    private fun remote(
        responseBody: String,
        status: HttpStatusCode = HttpStatusCode.OK,
        config: CustomSourceConfig = protocolConfig(),
        timeoutMillis: Long = 5_000L,
        onRequest: (io.ktor.client.request.HttpRequestData) -> Unit = {}
    ): Pair<ConfiguredCityRemoteDataSource, MockEngine> {
        val engine = MockEngine { request ->
            onRequest(request)
            respond(content = responseBody, status = status, headers = jsonHeaders)
        }
        val client = createTrackrHttpClient(engine = engine)
        return ConfiguredCityRemoteDataSource(
            httpClient = client,
            configProvider = { config },
            timeoutMillis = timeoutMillis
        ) to engine
    }

    @Test
    fun notConfigured_returnsNotConfiguredAndSafeInfo() = runBlocking {
        val (source, _) = remote("[]", config = CustomSourceConfig())
        val info = source.sourceInfo()
        assertFalse(info.configured)
        assertEquals("未配置", info.title)
        assertEquals(CityFetchResult.NotConfigured, source.fetchCities())
        // 配置了地址 + 令牌时，sourceInfo 只给主机，不暴露令牌
        val (configured, _) = remote("[]")
        val configuredInfo = configured.sourceInfo()
        assertTrue(configuredInfo.configured)
        assertTrue(configuredInfo.detail.contains("bus.example.com"))
        assertFalse(configuredInfo.detail.contains("secret-token"))
        assertFalse(configuredInfo.toString().contains("secret-token"))
    }

    @Test
    fun success_parsesObjectAndAdcodeShorthand_andSendsBearer() = runBlocking {
        var capturedUrl = ""
        var capturedAuth: String? = null
        val body = """
            [
              {"cityId":"021","cityName":"上海","pinyin":"Shanghai","supportSubway":true,"isHot":true,
               "adcode":"310000","province":"上海","parentCity":null,"logoUrl":"https://cdn.example.com/sh.png",
               "lat":31.23,"lng":121.47},
              "310000"
            ]
        """.trimIndent()
        val (source, _) = remote(body, onRequest = { request ->
            capturedUrl = request.url.toString()
            capturedAuth = request.headers[HttpHeaders.Authorization]
        })
        val result = source.fetchCities()
        assertTrue(result is CityFetchResult.Success)
        val success = result as CityFetchResult.Success
        assertEquals("https://bus.example.com/v1/cities", capturedUrl)
        assertEquals("Bearer secret-token", capturedAuth)
        assertEquals(2, success.entries.size)
        val first = success.entries[0]
        assertEquals("021", first.cityId)
        assertEquals("上海", first.cityName)
        assertEquals("Shanghai", first.pinyin)
        assertTrue(first.supportSubway)
        assertTrue(first.isHot)
        assertEquals("310000", first.cityCode)
        assertEquals("上海", first.province)
        assertEquals(31.23, first.latitude!!, 0.0001)
        assertEquals(121.47, first.longitude!!, 0.0001)
        assertEquals("https://cdn.example.com/sh.png", first.logoUrl)
        val second = success.entries[1]
        assertEquals("310000", second.cityId)
        assertEquals("上海", second.cityName)
        assertEquals("直辖市", second.province)
        assertTrue(success.sourceLabel.contains("bus.example.com"))
        assertFalse(success.toString().contains("secret-token"))
    }

    @Test
    fun httpError_returnsSanitizedFailure() = runBlocking {
        val (source, _) = remote("oops", status = HttpStatusCode.ServiceUnavailable)
        val result = source.fetchCities()
        assertTrue(result is CityFetchResult.Failure)
        val message = (result as CityFetchResult.Failure).message
        assertTrue(message.contains("HTTP 503"))
        assertFalse(message.contains("secret-token"))
        assertFalse(message.contains("token="))
        // URL 展示时去掉 query
        assertFalse(message.contains("?"))
    }

    @Test
    fun timeout_returnsFriendlyFailure() = runBlocking {
        val engine = MockEngine {
            delay(2_000.milliseconds)
            respond(content = "[]", status = HttpStatusCode.OK, headers = jsonHeaders)
        }
        val client = createTrackrHttpClient(engine = engine)
        val source = ConfiguredCityRemoteDataSource(
            httpClient = client,
            configProvider = { protocolConfig() },
            timeoutMillis = 100L
        )
        val result = source.fetchCities()
        assertTrue(result is CityFetchResult.Failure)
        assertTrue((result as CityFetchResult.Failure).message.contains("超时"))
        client.close()
    }

    @Test
    fun invalidJson_andNonArray_andEmptyBody_fail() = runBlocking {
        val (badJson, _) = remote("not json at all")
        assertTrue((badJson.fetchCities() as CityFetchResult.Failure).message.contains("JSON"))
        val (notArray, _) = remote("""{"cities":[]}""")
        assertTrue((notArray.fetchCities() as CityFetchResult.Failure).message.contains("数组"))
        val (unknownAdcode, _) = remote("""["999999"]""")
        assertTrue((unknownAdcode.fetchCities() as CityFetchResult.Failure).message.contains("未知行政区划码"))
        val (empty, _) = remote("   ")
        assertTrue((empty.fetchCities() as CityFetchResult.Failure).message.contains("空响应"))
    }

    @Test
    fun oversizedResponse_rejectedByBodyLimitNullableHeader() = runBlocking {
        // 响应体超过 1 MiB 上限：边读边计数，拒绝整份数据
        val big = "x".repeat(1_048_576 + 64)
        val (source, _) = remote(big)
        val result = source.fetchCities()
        assertTrue(result is CityFetchResult.Failure)
        assertTrue((result as CityFetchResult.Failure).message.contains("上限"))
    }

    @Test
    fun localRule_reusesExistingProviderWithoutNetwork() = runBlocking {
        val provider = object : ITransitProvider {
            override val sourceType: DataSourceType = DataSourceType.CUSTOM
            override suspend fun getSupportedCities(): List<TransitCity> = listOf(
                TransitCity(
                    cityId = "051", cityName = "莆田", pinyin = "Putian", province = "福建",
                    cityCode = "350300"
                )
            )
            override suspend fun resolveCityByLocation(wgsLat: Double, wgsLng: Double): String? = null
            override suspend fun search(city: TransitCity, keyword: String, userLat: Double?, userLng: Double?): TransitSearchResult = error("unused")
            override suspend fun getNearbyStops(city: TransitCity, wgsLat: Double, wgsLng: Double, limit: Int): List<NearbyStop> = error("unused")
            override suspend fun getStopDetail(city: TransitCity, request: StopDetailRequest): List<NearbyStop> = error("unused")
            override suspend fun getLineDetail(city: TransitCity, request: LineDetailRequest): BusLineDetail = error("unused")
            override suspend fun getTimetable(city: TransitCity, line: BusLineDirection, atTimeHHMM: String?): LineTimetable = error("unused")
            override fun supportsLine(lineId: String): Boolean = false
            override fun supportsStop(request: StopDetailRequest): Boolean = false
            override fun supportsLocationRadar(): Boolean = false
            override suspend fun getNotices(city: TransitCity): List<TransitNotice> = emptyList()
            override suspend fun getWeather(city: TransitCity): CityWeather? = null
        }
        val engine = MockEngine { error("本地规则模式不应发起网络请求") }
        val client = createTrackrHttpClient(engine = engine)
        val config = CustomSourceConfig(
            mode = CustomSourceMode.LOCAL_RULE,
            ruleJson = """{"name":"测试规则"}""",
            ruleName = "测试规则",
            ruleDigest = "digest-123456",
            approvedHostsCsv = "example.com",
            privacyConfirmed = true,
            token = "rule-secret"
        )
        val source = ConfiguredCityRemoteDataSource(
            httpClient = client,
            configProvider = { config },
            ruleProvider = provider
        )
        assertTrue(source.sourceInfo().detail.contains("测试规则"))
        val result = source.fetchCities()
        assertTrue(result is CityFetchResult.Success)
        val success = result as CityFetchResult.Success
        assertEquals(1, success.entries.size)
        assertEquals("051", success.entries.single().cityId)
        assertEquals("莆田", success.entries.single().cityName)
        assertEquals("350300", success.entries.single().cityCode)
        assertTrue(success.sourceLabel.contains("本地规则"))
        assertFalse(success.toString().contains("rule-secret"))
        client.close()
    }
}
