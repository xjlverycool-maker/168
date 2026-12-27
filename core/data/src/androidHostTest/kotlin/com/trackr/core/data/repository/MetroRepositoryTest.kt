package com.trackr.core.data.repository

import com.trackr.core.model.MetroCity
import com.trackr.core.network.metro.MetroApiClient
import com.trackr.core.network.remote.common.createTrackrHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MetroRepositoryTest {

    private val cityListJson = """{"citylist":[{"spell":"xian","adcode":"6101","cityname":"西安市"}]}"""
    private val networkJson = """{"l":[{"ln":"1号线","kn":"地铁1号线","cl":"01A2E2","x":1,"lo":0,"st":[{"n":"A","p":"0 0","sl":"108.9,34.2"},{"n":"B","p":"10 0","sl":"109.0,34.2"}],"c":["0 0","10 0"],"f":[]}]}"""
    private val legacyCitiesJson = """[{"citycode":"029","cityname":"西安市","cityicon":"http://icon/xian.png","adcode":"6101"}]"""
    private val stationHintsJson = """{"status":1,"desc":"success!","info":{"A":{"name":"A（地铁站）","x":"108.90600000","y":"34.20600000"}}}"""

    private class Counts {
        var cities = 0
        var network = 0
        var legacyCities = 0
        var hints = 0
    }

    private fun jsonHeaders() = headersOf(HttpHeaders.ContentType, "application/json")

    @Test
    fun citiesAndNetworks_areCachedInMemory_andForceRefreshRefetches() = runTest {
        val counts = Counts()
        val engine = MockEngine { request ->
            val url = request.url.toString()
            when {
                url.endsWith("/subway/data/citylist.json") -> { counts.cities++; respond(cityListJson, HttpStatusCode.OK, jsonHeaders()) }
                url.endsWith("/subway/data/6101_drw_xian.json") -> { counts.network++; respond(networkJson, HttpStatusCode.OK, jsonHeaders()) }
                url.endsWith("/MetroCitys.json") -> { counts.legacyCities++; respond(legacyCitiesJson, HttpStatusCode.OK, jsonHeaders()) }
                url.contains("/GetStationServlet") -> { counts.hints++; respond(stationHintsJson, HttpStatusCode.OK, jsonHeaders()) }
                else -> error("unexpected URL $url")
            }
        }
        val repository = DefaultMetroRepository(MetroApiClient(createTrackrHttpClient(engine = engine)))

        val first = repository.getCities().getOrThrow()
        val second = repository.getCities().getOrThrow()
        assertEquals(1, counts.cities)
        assertEquals(1, counts.legacyCities)
        assertEquals("6101", first.single().cityCode)
        assertEquals("xian", second.single().spell)
        assertEquals("029", first.single().legacyCityCode)

        val city = first.single()
        val network1 = repository.getNetwork(city).getOrThrow()
        val network2 = repository.getNetwork(city).getOrThrow()
        assertEquals(1, counts.network)
        assertEquals(1, counts.hints)
        assertEquals("1号线", network1.lines.single().name)
        assertEquals("B", network2.lines.single().stops.last().name)
        // 站点提示的 GCJ-02 坐标覆盖高德 sl，并补全站名
        val stopA = network1.lines.single().stops.first { it.name == "A" }
        assertEquals(108.906, stopA.lng)
        assertEquals(34.206, stopA.lat)
        val stationA = network1.stations.first { it.name == "A" }
        assertEquals(108.906, stationA.lng)
        assertEquals("A（地铁站）", stationA.fullName)
        assertEquals(109.0, network1.stations.first { it.name == "B" }.lng)

        repository.getCities(forceRefresh = true).let { }
        assertEquals(2, counts.cities)
        assertEquals(2, counts.legacyCities)
        assertEquals(1, counts.network)
        repository.getNetwork(city, forceRefresh = true).let { }
        assertEquals(2, counts.network)
        assertEquals(2, counts.hints)
    }

    @Test
    fun legacyCityListFailure_fallsBackToEmptyLegacyCodeAndSkipsHints() = runTest {
        var hintCalls = 0
        val engine = MockEngine { request ->
            val url = request.url.toString()
            when {
                url.endsWith("/subway/data/citylist.json") -> respond(cityListJson, HttpStatusCode.OK, jsonHeaders())
                url.endsWith("/MetroCitys.json") -> respond("oops", HttpStatusCode.InternalServerError)
                url.contains("/GetStationServlet") -> { hintCalls++; respond(stationHintsJson, HttpStatusCode.OK, jsonHeaders()) }
                url.endsWith("/subway/data/6101_drw_xian.json") -> respond(networkJson, HttpStatusCode.OK, jsonHeaders())
                else -> error("unexpected URL $url")
            }
        }
        val repository = DefaultMetroRepository(MetroApiClient(createTrackrHttpClient(engine = engine)))

        val cities = repository.getCities().getOrThrow()
        assertEquals("", cities.single().legacyCityCode)

        val network = repository.getNetwork(cities.single()).getOrThrow()
        assertEquals(0, hintCalls)
        assertEquals(108.9, network.stations.first { it.name == "A" }.lng)
        assertEquals("", network.stations.first { it.name == "A" }.fullName)
    }

    @Test
    fun stationHintsFailure_keepsAmapNetworkWithoutBlocking() = runTest {
        val engine = MockEngine { request ->
            val url = request.url.toString()
            when {
                url.endsWith("/subway/data/citylist.json") -> respond(cityListJson, HttpStatusCode.OK, jsonHeaders())
                url.endsWith("/MetroCitys.json") -> respond(legacyCitiesJson, HttpStatusCode.OK, jsonHeaders())
                url.contains("/GetStationServlet") -> respond("<html>maintenance</html>", HttpStatusCode.OK, jsonHeaders())
                url.endsWith("/subway/data/6101_drw_xian.json") -> respond(networkJson, HttpStatusCode.OK, jsonHeaders())
                else -> error("unexpected URL $url")
            }
        }
        val repository = DefaultMetroRepository(MetroApiClient(createTrackrHttpClient(engine = engine)))

        val city = repository.getCities().getOrThrow().single()
        val network = repository.getNetwork(city).getOrThrow()
        assertEquals(listOf("A", "B"), network.stations.map { it.name })
        assertEquals(108.9, network.stations.first { it.name == "A" }.lng)
        assertEquals("", network.stations.first { it.name == "A" }.fullName)
    }

    @Test
    fun unsupportedCityWithoutSpell_failsWithoutRequestingNetwork() = runTest {
        var networkCalls = 0
        var hintCalls = 0
        val engine = MockEngine { request ->
            val url = request.url.toString()
            if (url.contains("_drw_")) networkCalls++
            if (url.contains("GetStationServlet")) hintCalls++
            respond(cityListJson, HttpStatusCode.OK, jsonHeaders())
        }
        val repository = DefaultMetroRepository(MetroApiClient(createTrackrHttpClient(engine = engine)))
        val city = MetroCity("999", "无数据城市", "9999", "")
        val result = repository.getNetwork(city)
        assertTrue(result.isFailure)
        assertEquals(0, networkCalls)
        assertEquals(0, hintCalls)
    }
}
