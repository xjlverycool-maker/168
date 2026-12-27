package com.trackr.core.network.metro

import com.trackr.core.model.MetroCity
import com.trackr.core.network.testing.MockReply
import com.trackr.core.network.testing.mockHttpClient
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** 用高德地铁线网原始响应验证解析（不连真实服务器）。 */
class MetroApiClientTest {

    private fun fixture(name: String): String =
        checkNotNull(javaClass.getResourceAsStream("/metro/$name")) { "缺少测试样本 $name" }
            .bufferedReader()
            .use { it.readText() }

    @Test
    fun fetchCities_parsesAmapCityList_withAdcodeAndSpell() = runTest {
        val client = MetroApiClient(
            http = mockHttpClient { request ->
                assertTrue(request.url == "https://webapi.amap.com/subway/data/citylist.json", request.url)
                assertEquals("XMLHttpRequest", request.header("X-Requested-With"))
                MockReply(fixture("amap-citylist.json"))
            }
        )

        val cities = client.fetchCities()

        assertTrue(cities.size >= 20)
        val xian = cities.first { it.adcode == "6101" }
        assertEquals("西安市", xian.cityName)
        assertEquals("6101", xian.cityCode)
        assertEquals("xian", xian.spell)
        assertEquals("", xian.iconUrl)
        assertTrue(cities.any { it.adcode == "1100" && it.spell == "beijing" })
        assertTrue(cities.any { it.adcode == "3100" && it.spell == "shanghai" })
        assertEquals(cities.size, cities.distinctBy { it.cityCode }.size)
    }

    @Test
    fun fetchNetwork_parsesXianLinesStationsTransfersAndTracks() = runTest {
        var requested: String? = null
        val client = MetroApiClient(
            http = mockHttpClient { request ->
                requested = request.url
                MockReply(fixture("xian-network.json"))
            }
        )
        val city = MetroCity(cityCode = "6101", cityName = "西安市", adcode = "6101", spell = "xian")

        val network = client.fetchNetwork(city, city.spell)

        assertTrue(requested!!.endsWith("/subway/data/6101_drw_xian.json"))
        assertEquals(12, network.lines.size)
        assertEquals("1号线", network.lines.first().name)
        assertEquals("地铁1号线", network.lines.first().fullName)
        assertEquals("01A2E2", network.lines.first().colorHex)
        assertEquals(30, network.lines.first().stops.size)
        // 只保留主走线 c；f 的分方向平行线不重复绘制
        assertEquals(1, network.lines.first().tracks.size)
        assertEquals(53, network.lines.first().tracks.single().size)
        assertEquals(listOf(com.trackr.core.model.MetroPoint(11f, 230f)), network.lines.first().labelPositions)

        val bellTower = network.stations.first { it.name == "北大街" }
        assertTrue(bellTower.isTransfer)
        assertTrue("1号线" in bellTower.lines && "2号线" in bellTower.lines)
        assertTrue(bellTower.lat in 34.0..35.0 && bellTower.lng in 108.0..110.0)

        val loop = network.lines.first { it.name.contains("8号") }
        assertTrue(loop.loop)
        assertTrue(network.bounds.width > 1000f && network.bounds.height > 1000f)
        assertEquals(network.stations.size, network.stations.distinctBy { it.name }.size)
    }

    @Test
    fun htmlOrHttpError_isReportedAsMetroApiExceptionNotSilentEmpty() = runTest {
        val htmlClient = MetroApiClient(http = mockHttpClient { MockReply("<html>blocked</html>") })
        assertFailsWith<MetroApiException> { htmlClient.fetchCities() }

        val failing = MetroApiClient(http = mockHttpClient { MockReply("{}", code = 503) })
        val error = assertFailsWith<MetroApiException> { failing.fetchCities() }
        assertTrue("503" in error.message.orEmpty())
    }

    @Test
    fun fetchLegacyCities_parsesCitycodeAdcodeNameAndIcon() = runTest {
        var requested: String? = null
        val client = MetroApiClient(
            http = mockHttpClient { request ->
                requested = request.url
                MockReply(fixture("metro-cities.json"))
            }
        )

        val cities = client.fetchLegacyCities()

        assertEquals("https://metro.mygolbs.com/MetroCitys.json", requested)
        assertEquals(53, cities.size)
        val beijing = cities.first { it.cityCode == "010" }
        assertEquals("北京市", beijing.cityName)
        assertEquals("1100", beijing.adcode)
        assertTrue(beijing.iconUrl.startsWith("http://"))
        val xian = cities.first { it.cityCode == "029" }
        assertEquals("6101", xian.adcode)
        // 同一 adcode 还带区级记录（01001 顺义区），由数据层按城市名挑主记录
        assertTrue(cities.any { it.cityCode == "01001" && it.adcode == "1100" })
        assertEquals(cities.size, cities.distinctBy { it.cityCode }.size)
    }

    @Test
    fun fetchStationHints_parsesFullNameAndGcj02Coordinates() = runTest {
        var requested: String? = null
        val client = MetroApiClient(
            http = mockHttpClient { request ->
                requested = request.url
                MockReply(fixture("stations-029.json"))
            }
        )

        val hints = client.fetchStationHints("029")

        assertEquals("https://metro.mygolbs.com/GetStationServlet?citycode=029", requested)
        assertTrue(hints.size >= 100)
        val zhonghua = checkNotNull(hints["中华西路"])
        assertEquals("中华西路（地铁站）", zhonghua.fullName)
        assertEquals(108.673904, zhonghua.lng)
        assertEquals(34.313127, zhonghua.lat)
    }

    @Test
    fun fetchStationHints_nonSuccessStatusOrBlankCode_returnsEmptyWithoutRequest() = runTest {
        var requests = 0
        val client = MetroApiClient(
            http = mockHttpClient {
                requests++
                MockReply("""{"status":0,"desc":"no data","info":{}}""")
            }
        )
        assertTrue(client.fetchStationHints("9999").isEmpty())
        assertEquals(1, requests)
        assertTrue(client.fetchStationHints("  ").isEmpty())
        assertEquals(1, requests)
    }

    @Test
    fun fetchNetwork_appliesSubwayRenderingRules_filterHiddenStopsLabelDirectionsAndLpFormats() = runTest {
        val json = """
            {"l":[
              {"ln":"1号线","kn":"地铁1号线","cl":"#a42e83","x":1,"lo":0,
               "lp":["['669 764']"],
               "c":["0 0","100 0","200 0"],
               "f":[{"c":["0 5","100 5","200 5"]},{"c":["0 -5","100 -5","200 -5"]}],
               "st":[
                 {"n":"四惠东","p":"0 0","sl":"116.515,39.908","t":"1","su":"1","lg":"6"},
                 {"n":"隐藏站","p":"50 0","sl":"116.55,39.908","t":"0","su":"0","lg":"4"},
                 {"n":"无站名站","p":"100 0","sl":"116.6,39.908","t":"2","su":"1","lg":"2"},
                 {"n":"普通站","p":"200 0","sl":"116.7,39.908","t":"0","su":"1","lg":"0"}
               ]},
              {"ln":"2号线","kn":"地铁2号线","cl":"B35AAC","x":2,
               "lp":["10 20","30 40"],
               "c":["0 50","100 50"],
               "st":[
                 {"n":"二线甲","p":"0 50","sl":"116.7,39.95","t":"0","su":"1","lg":"3"},
                 {"n":"二线乙","p":"100 50","sl":"116.8,39.95","t":"1","su":"1","lg":"5"}
               ]}
            ]}
        """.trimIndent()
        val client = MetroApiClient(http = mockHttpClient { MockReply(json) })
        val city = MetroCity(cityCode = "1100", cityName = "北京市", adcode = "1100", spell = "beijing")

        val network = client.fetchNetwork(city, city.spell)

        val line1 = network.lines.first { it.name == "1号线" }
        assertEquals("A42E83", line1.colorHex)
        assertEquals(1, line1.tracks.size)
        assertEquals(3, line1.tracks.single().size)
        assertEquals(listOf(com.trackr.core.model.MetroPoint(669f, 764f)), line1.labelPositions)
        // su=0 的隐藏站被过滤
        assertEquals(listOf("四惠东", "无站名站", "普通站"), line1.stops.map { it.name })
        val transferStop = line1.stops.first { it.name == "四惠东" }
        assertTrue(transferStop.isTransfer)
        assertEquals(6, transferStop.labelDirection)
        assertTrue(transferStop.showLabel)
        // t=2：站点保留但站名不显示
        val noLabel = line1.stops.first { it.name == "无站名站" }
        assertEquals(2, noLabel.labelDirection)
        assertTrue(!noLabel.showLabel)
        val normal = line1.stops.first { it.name == "普通站" }
        assertTrue(!normal.isTransfer)
        assertEquals(0, normal.labelDirection)
        assertTrue(normal.showLabel)

        val line2 = network.lines.first { it.name == "2号线" }
        assertEquals(listOf(com.trackr.core.model.MetroPoint(10f, 20f), com.trackr.core.model.MetroPoint(30f, 40f)), line2.labelPositions)

        val station = network.stations.first { it.name == "无站名站" }
        assertTrue(!station.showLabel)
        assertTrue(network.stations.first { it.name == "四惠东" }.isTransfer)
    }
}
