package com.trackr.feature.metro

import com.trackr.core.data.repository.CityRepository
import com.trackr.core.data.repository.MetroRepository
import com.trackr.core.model.CityDataSnapshotMeta
import com.trackr.core.model.CityDataVersionInfo
import com.trackr.core.model.CityDataSourceInfo
import com.trackr.core.model.CitySyncAttempt
import com.trackr.core.model.CitySyncTrigger
import com.trackr.core.model.CityUpdateSettings
import com.trackr.core.model.MetroBounds
import com.trackr.core.model.MetroCity
import com.trackr.core.model.MetroLine
import com.trackr.core.model.MetroNetwork
import com.trackr.core.model.MetroPoint
import com.trackr.core.model.MetroStation
import com.trackr.core.model.MetroStop
import com.trackr.core.model.NearbyStop
import com.trackr.core.model.TransitCity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class FakeMetroRepository(
    var cities: List<MetroCity> = defaultMetroCities()
) : MetroRepository {
    var citiesResult: Result<List<MetroCity>> = Result.success(cities)
    val networkResults = mutableMapOf<String, Result<MetroNetwork>>()
    var citiesCalls = 0
    var networkCalls = 0
    val networkCities = mutableListOf<String>()

    override suspend fun getCities(forceRefresh: Boolean): Result<List<MetroCity>> {
        citiesCalls++
        return citiesResult
    }

    override suspend fun getNetwork(city: MetroCity, forceRefresh: Boolean): Result<MetroNetwork> {
        networkCalls++
        networkCities += city.cityCode
        return networkResults[city.adcode] ?: Result.failure(IllegalStateException("no fixture for ${city.adcode}"))
    }
}

fun defaultMetroCities() = listOf(
    MetroCity("029", "西安市", "6101", "xian", ""),
    MetroCity("0755", "深圳市", "4403", "shenzhen", ""),
    MetroCity("010", "北京市", "1100", "beijing", ""),
)

fun testTransitCity(code: String, name: String, adcode: String = code.take(4)) = TransitCity(
    cityId = adcode,
    cityName = name,
    cityCode = "${adcode}00",
    supportSubway = true
)

fun testNetwork(cityCode: String = "029", cityName: String = "西安市"): MetroNetwork {
    fun stop(name: String, x: Float) = MetroStop(name, MetroPoint(x, 0f), 108.9 + x, 34.2, false)
    val line1 = MetroLine(
        name = "1号线", fullName = "地铁1号线", colorHex = "01A2E2", order = 1,
        stops = listOf(stop("A", 0f), stop("B", 1f), stop("C", 2f)),
        tracks = listOf(listOf(MetroPoint(0f, 0f), MetroPoint(2f, 0f)))
    )
    val line2 = MetroLine(
        name = "2号线", fullName = "地铁2号线", colorHex = "FC0601", order = 2,
        stops = listOf(stop("X", 1f), stop("B", 1f), stop("D", 3f)),
        tracks = listOf(listOf(MetroPoint(1f, -1f), MetroPoint(1f, 2f)))
    )
    val stations = listOf(
        MetroStation("A", MetroPoint(0f, 0f), 108.9, 34.2, listOf("1号线"), listOf("01A2E2"), false),
        MetroStation("B", MetroPoint(1f, 0f), 109.9, 34.2, listOf("1号线", "2号线"), listOf("01A2E2", "FC0601"), true),
        MetroStation("C", MetroPoint(2f, 0f), 110.9, 34.2, listOf("1号线"), listOf("01A2E2"), false),
        MetroStation("X", MetroPoint(1f, -1f), 109.9, 33.2, listOf("2号线"), listOf("FC0601"), false),
        MetroStation("D", MetroPoint(3f, 0f), 111.9, 34.2, listOf("2号线"), listOf("FC0601"), false),
    )
    return MetroNetwork(cityCode, cityName, listOf(line1, line2), stations, MetroBounds(0f, 3f, -1f, 2f))
}

/** 只给 MetroViewModel 的测试用城市仓库，别的同步功能默认空实现。 */
class FakeMetroCityRepository(
    active: List<TransitCity> = listOf(testTransitCity("6101", "西安市"))
) : CityRepository {
    override val activeCities: StateFlow<List<TransitCity>> = MutableStateFlow(active)
    override val activeVersion: StateFlow<CityDataVersionInfo> = MutableStateFlow(CityDataVersionInfo())
    override val sourceInfo: StateFlow<CityDataSourceInfo> = MutableStateFlow(CityDataSourceInfo())
    override val snapshots: StateFlow<List<CityDataSnapshotMeta>> = MutableStateFlow(emptyList())
    override val attempts: StateFlow<List<CitySyncAttempt>> = MutableStateFlow(emptyList())
    override val settings: StateFlow<CityUpdateSettings> = MutableStateFlow(CityUpdateSettings())
    override val isSyncing: StateFlow<Boolean> = MutableStateFlow(false)
    override suspend fun ensureLoaded() = Unit
    override suspend fun refreshFromStorage() = Unit
    override suspend fun setAutoSyncEnabled(enabled: Boolean) = Unit
    override suspend fun setSyncIntervalMinutes(minutes: Int): Int = minutes
    override suspend fun syncNow(trigger: CitySyncTrigger): CitySyncAttempt = CitySyncAttempt(startedAtMillis = 0L)
    override suspend fun checkCatchUp(): CitySyncAttempt? = null
    override suspend fun useSnapshot(versionId: String): Result<CityDataVersionInfo> = Result.success(CityDataVersionInfo())
    override suspend fun useBaseline(): Result<CityDataVersionInfo> = Result.success(CityDataVersionInfo())
    override suspend fun readSnapshotContent(versionId: String): String? = null
}

/** 仅模拟规则实时端点返回的地铁线路色表，用于验证客户端不保存色值常量。 */
class FakeLineColorProvider(
    var colors: Map<String, String> = emptyMap(),
    var fail: Boolean = false
) : com.trackr.core.network.provider.BaseTransitProvider() {
    override val sourceType: com.trackr.core.model.DataSourceType = com.trackr.core.model.DataSourceType.CUSTOM
    override fun ownsId(id: String): Boolean = false
    override suspend fun loadSupportedCities(): List<TransitCity> = emptyList()
    override suspend fun resolveCityByLocation(wgsLat: Double, wgsLng: Double): String? = null
    override suspend fun search(
        city: TransitCity, keyword: String, userLat: Double?, userLng: Double?
    ): com.trackr.core.model.TransitSearchResult = com.trackr.core.model.TransitSearchResult(keyword = keyword)
    override suspend fun getNearbyStops(
        city: TransitCity, wgsLat: Double, wgsLng: Double, limit: Int
    ): List<NearbyStop> = emptyList()
    override suspend fun getStopDetail(
        city: TransitCity, request: com.trackr.core.network.provider.model.StopDetailRequest
    ): List<NearbyStop> = emptyList()
    override suspend fun getLineDetail(
        city: TransitCity, request: com.trackr.core.network.provider.model.LineDetailRequest
    ): com.trackr.core.model.BusLineDetail = throw IllegalStateException("not used")
    override suspend fun getTimetable(
        city: TransitCity, line: com.trackr.core.model.BusLineDirection, atTimeHHMM: String?
    ): com.trackr.core.model.LineTimetable = throw IllegalStateException("not used")
    override suspend fun getMetroLineColors(city: TransitCity): Map<String, String> {
        if (fail) throw IllegalStateException("offline")
        return colors
    }
}
