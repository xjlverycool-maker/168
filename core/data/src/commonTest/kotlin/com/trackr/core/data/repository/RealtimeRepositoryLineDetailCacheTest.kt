package com.trackr.core.data.repository

import com.trackr.core.data.local.RemoteCacheCategory
import com.trackr.core.data.local.RemoteCacheRecord
import com.trackr.core.data.local.RemoteCacheStat
import com.trackr.core.data.local.RemoteCacheStore
import com.trackr.core.data.provider.TransitProviderCoordinator
import com.trackr.core.domain.platform.MonotonicClock
import com.trackr.core.model.BusLineDetail
import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.BusStop
import com.trackr.core.model.DataSourceType
import com.trackr.core.model.FavoriteStationLine
import com.trackr.core.model.LineStationPair
import com.trackr.core.model.LineTimetable
import com.trackr.core.model.LiveBus
import com.trackr.core.model.NearbyStop
import com.trackr.core.model.TransitArrivalState
import com.trackr.core.model.TransitCity
import com.trackr.core.model.TransitSearchResult
import com.trackr.core.network.provider.ITransitProvider
import com.trackr.core.network.provider.model.LineDetailRequest
import com.trackr.core.network.provider.model.StopDetailRequest
import com.trackr.core.testing.FakeFavoritesRepository
import com.trackr.core.testing.FakeSearchHistoryRepository
import com.trackr.core.testing.FakeSettingsRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.io.IOException
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.incrementAndFetch
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 线路详情 in-flight 去重与短 TTL 缓存测试（数据源为假 Provider，不发 HTTP）。
 * 原 :androidApp 的 TransitRepositoryLineDetailCacheTest；第 8 步缓存逻辑搬进 [DefaultRealtimeRepository]，用例原样搬来。
 */
@OptIn(ExperimentalAtomicApi::class)
class RealtimeRepositoryLineDetailCacheTest {

    private class GatedLineProvider(override val sourceType: DataSourceType) : ITransitProvider {
        val lineDetailCalls = AtomicInt(0)
        @kotlin.concurrent.Volatile var gate: CompletableDeferred<Unit>? = null
        @kotlin.concurrent.Volatile var failNext: Boolean = false
        @kotlin.concurrent.Volatile var timetableNextDeparture: String? = null
        val requests = mutableListOf<LineDetailRequest>()
        var failLineIds: Set<String> = emptySet()
        var busesByLineId: Map<String, List<LiveBus>> = emptyMap()
        var stopsByLineId: Map<String, List<BusStop>> = emptyMap()

        override fun supportsLine(lineId: String): Boolean = true
        override fun supportsStop(request: StopDetailRequest): Boolean = true
        override fun supportsLocationRadar(): Boolean = false
        override suspend fun getSupportedCities(): List<TransitCity> = emptyList()
        override suspend fun resolveCityByLocation(wgsLat: Double, wgsLng: Double): String? = null
        override suspend fun search(city: TransitCity, keyword: String, userLat: Double?, userLng: Double?) =
            TransitSearchResult(keyword)
        override suspend fun getNearbyStops(city: TransitCity, wgsLat: Double, wgsLng: Double, limit: Int) =
            emptyList<NearbyStop>()
        override suspend fun getStopDetail(city: TransitCity, request: StopDetailRequest) = emptyList<NearbyStop>()
        override suspend fun getTimetable(city: TransitCity, line: BusLineDirection, atTimeHHMM: String?) =
            LineTimetable(
                lineId = line.lineId,
                lineName = line.name,
                nextDeparture = timetableNextDeparture
            )

        override suspend fun getLineDetail(city: TransitCity, request: LineDetailRequest): BusLineDetail {
            requests += request
            val n = lineDetailCalls.incrementAndFetch()
            gate?.await()
            if (failNext || request.lineId in failLineIds) {
                failNext = false
                throw IOException("upstream error")
            }
            return BusLineDetail(
                line = BusLineDirection(
                    lineId = request.lineId,
                    name = "线路${request.lineId}",
                    startStop = "A",
                    endStop = "B",
                    source = sourceType
                ),
                stops = stopsByLineId[request.lineId] ?: listOf(BusStop(stopId = "s1", name = "A", order = 1)),
                buses = busesByLineId[request.lineId].orEmpty(),
                targetOrder = request.targetOrder ?: 0,
                updatedAtMillis = n.toLong()
            )
        }
    }

    private class RecordingRemoteCacheStore : RemoteCacheStore {
        var writes: Int = 0
        override suspend fun read(key: String): RemoteCacheRecord? = null
        override suspend fun write(
            key: String,
            category: RemoteCacheCategory,
            payloadJson: String,
            fetchedAtMillis: Long
        ) {
            writes++
        }
        override suspend fun delete(key: String) = Unit
        override suspend fun clearCategory(category: RemoteCacheCategory) = Unit
        override suspend fun stats(): List<RemoteCacheStat> = emptyList()
    }

    private val city = TransitCity(cityId = "034", cityName = "上海")
    private var now = 10_000L
    private lateinit var provider: GatedLineProvider
    private lateinit var repository: DefaultRealtimeRepository

    @BeforeTest
    fun setUp() {
        provider = GatedLineProvider(DataSourceType.CUSTOM)
        repository = DefaultRealtimeRepository(
            coordinator = TransitProviderCoordinator(provider),
            settings = FakeSettingsRepository(),
            favoritesRepository = FakeFavoritesRepository(),
            searchHistory = FakeSearchHistoryRepository(),
            userLocation = { null },
            clock = MonotonicClock { now },
            fetchScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        )
    }

    private suspend fun awaitCalls(expected: Int) {
        withTimeout(2_000L) {
            while (provider.lineDetailCalls.load() < expected) delay(5.milliseconds)
        }
    }

    @Test
    fun concurrentSameKey_requestsUpstreamOnce() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        provider.gate = gate

        val a = async(Dispatchers.Default) { repository.getLineDetail(city, "line_1", targetOrder = 3, stationId = "s3") }
        awaitCalls(1)
        val b = async(Dispatchers.Default) { repository.getLineDetail(city, "line_1", targetOrder = 3, stationId = "s3") }
        delay(50.milliseconds)
        gate.complete(Unit)

        assertTrue(a.await().isSuccess)
        assertTrue(b.await().isSuccess)
        assertEquals(1, provider.lineDetailCalls.load())
    }

    @Test
    fun withinTtl_reusesResult_andRefetchesAfterTtl() = runBlocking {
        val first = repository.getLineDetail(city, "line_1", targetOrder = 3).getOrThrow()
        now += DefaultRealtimeRepository.LINE_DETAIL_CACHE_TTL_MS - 1
        val second = repository.getLineDetail(city, "line_1", targetOrder = 3).getOrThrow()
        assertEquals(first.updatedAtMillis, second.updatedAtMillis)
        assertEquals(1, provider.lineDetailCalls.load())

        now += 1
        repository.getLineDetail(city, "line_1", targetOrder = 3).let { }
        assertEquals(2, provider.lineDetailCalls.load())
    }

    @Test
    fun differentTargetOrder_isSeparateKey() = runBlocking {
        repository.getLineDetail(city, "line_1", targetOrder = 3)
        repository.getLineDetail(city, "line_1", targetOrder = 4)
        repository.getLineDetail(city, "line_1", targetOrder = null)
        assertEquals(3, provider.lineDetailCalls.load())
    }

    @Test
    fun failure_isNotCached() = runBlocking {
        provider.failNext = true
        val failed = repository.getLineDetail(city, "line_1", targetOrder = 3)
        assertTrue(failed.isFailure)

        val ok = repository.getLineDetail(city, "line_1", targetOrder = 3)
        assertTrue(ok.isSuccess)
        assertEquals(2, provider.lineDetailCalls.load())
    }

    @Test
    fun cancelledCaller_doesNotFailOtherWaiter() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        provider.gate = gate

        val a = async(Dispatchers.Default) { repository.getLineDetail(city, "line_1", targetOrder = 3) }
        awaitCalls(1)
        val b = async(Dispatchers.Default) { repository.getLineDetail(city, "line_1", targetOrder = 3) }
        delay(50.milliseconds)

        a.cancelAndJoin()
        gate.complete(Unit)

        assertTrue(b.await().isSuccess)
        assertEquals(1, provider.lineDetailCalls.load())
    }

    @Test
    fun favoriteWithoutBuses_fallsBackToTimetableNextDeparture() = runBlocking {
        provider.timetableNextDeparture = "07:20"
        val favorites = FakeFavoritesRepository(
            initialFavorites = listOf(
                FavoriteStationLine(
                    id = "fav_1",
                    cityId = city.cityId,
                    cityName = city.cityName,
                    lineId = "line_1",
                    lineName = "49路",
                    startStop = "A",
                    endStop = "B",
                    targetStopId = "s1",
                    targetStopName = "A",
                    targetOrder = 1
                )
            )
        )
        val repo = DefaultRealtimeRepository(
            coordinator = TransitProviderCoordinator(provider),
            settings = FakeSettingsRepository(),
            favoritesRepository = favorites,
            searchHistory = FakeSearchHistoryRepository(),
            userLocation = { null },
            clock = MonotonicClock { now },
            fetchScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        )

        val result = repo.refreshFavoritesRealtime().getOrThrow()

        assertEquals("07:20", result.getValue("fav_1").lines.single().preArrivalTime)
    }

    private fun pair(
        lineId: String,
        stationId: String = "s1",
        targetOrder: Int? = 4
    ) = LineStationPair(
        cityId = city.cityId,
        cityName = city.cityName,
        lineId = lineId,
        stationId = stationId,
        lineName = "线路$lineId",
        stationName = "甲站",
        source = DataSourceType.CUSTOM,
        targetOrder = targetOrder
    )

    @Test
    fun batchFetch_dedupesLineStationPairs_andMapsArrivalStates() = runBlocking {
        provider.busesByLineId = mapOf(
            "b49" to listOf(LiveBus(busId = "b1", plateOrFleetNo = "沪A·1", order = 3, segmentProgress = 0.5f, etaSeconds = 120)),
            "m194" to listOf(LiveBus(busId = "b2", plateOrFleetNo = "沪A·2", order = 4, segmentProgress = 0.9f, etaSeconds = 20))
        )

        val result = repository.batchFetchLineStationRealtime(
            listOf(
                pair("b49", "s1", 4),
                pair("b49", "s1", 4), // 重复的 (lineId, stationId)
                pair("m194", "s2", 4)
            )
        ).getOrThrow()

        // 去重后上游只请求 2 条线路
        assertEquals(2, result.size)
        assertEquals(2, provider.lineDetailCalls.load())
        val first = result.getValue("b49|s1")
        assertEquals(TransitArrivalState.OnTheWay, first.state)
        assertEquals("1 站 · 约 2 分钟", first.text)
        assertEquals("沪A·1", first.vehiclePlate)
        val second = result.getValue("m194|s2")
        assertEquals(TransitArrivalState.Approaching, second.state)
        assertEquals("即将到站", second.text)
    }

    @Test
    fun batchFetch_singleLineFailureIsolatedAsOffline() = runBlocking {
        provider.failLineIds = setOf("b_bad")
        provider.busesByLineId = mapOf(
            "b_ok" to listOf(LiveBus(busId = "b1", plateOrFleetNo = "沪A·1", order = 3, segmentProgress = 0.5f, etaSeconds = 120))
        )

        val result = repository.batchFetchLineStationRealtime(
            listOf(pair("b_ok", "s1", 4), pair("b_bad", "s1", 4))
        )
        assertTrue(result.isSuccess)
        val map = result.getOrThrow()
        assertEquals(TransitArrivalState.OnTheWay, map.getValue("b_ok|s1").state)
        val failed = map.getValue("b_bad|s1")
        assertEquals(TransitArrivalState.Offline, failed.state)
        assertEquals("离线未知", failed.text)
        assertTrue(failed.isOffline)
    }

    @Test
    fun batchFetch_neverSendsLocation_neverWritesDiskCache_andUsesShortTtl() = runBlocking {
        val cacheStore = RecordingRemoteCacheStore()
        val repo = DefaultRealtimeRepository(
            coordinator = TransitProviderCoordinator(provider),
            settings = FakeSettingsRepository(),
            favoritesRepository = FakeFavoritesRepository(),
            searchHistory = FakeSearchHistoryRepository(),
            // 即便有设备定位，批量到站也绝不能把坐标带出去
            userLocation = { 31.2304 to 121.4737 },
            clock = MonotonicClock { now },
            fetchScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            remoteCacheStore = cacheStore
        )

        val result = repo.batchFetchLineStationRealtime(
            listOf(pair("b49", "s1", 4), pair("m194", "s2", 1))
        ).getOrThrow()
        assertEquals(2, result.size)
        assertEquals(2, provider.requests.size)
        assertTrue(
            provider.requests.all { it.wgsLat == null && it.wgsLng == null },
            "隐私红线：批量到站请求不得携带任何设备 GPS 坐标"
        )
        assertEquals(0, cacheStore.writes, "隐私红线：批量到站不写 Room remote_cache")

        // 2.5 秒内同 key 复用短时 SingleFlightCache，不重复请求上游
        repo.batchFetchLineStationRealtime(listOf(pair("b49", "s1", 4))).let { }
        assertEquals(2, provider.requests.size)
        now += DefaultRealtimeRepository.BATCH_LINE_STATION_CACHE_TTL_MS
        repo.batchFetchLineStationRealtime(listOf(pair("b49", "s1", 4))).let { }
        assertEquals(3, provider.requests.size)
    }
}
