package com.trackr.core.data.repository

import com.trackr.core.data.local.RemoteCacheCategory
import com.trackr.core.data.local.RemoteCacheRecord
import com.trackr.core.data.local.RemoteCacheStat
import com.trackr.core.data.local.RemoteCacheStore
import com.trackr.core.data.provider.TransitProviderCoordinator
import com.trackr.core.domain.platform.MonotonicClock
import com.trackr.core.model.BusLineDetail
import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.BusLineSummary
import com.trackr.core.model.DataSourceType
import com.trackr.core.model.LineTimetable
import com.trackr.core.model.NearbyStop
import com.trackr.core.model.TransitCity
import com.trackr.core.model.TransitSearchResult
import com.trackr.core.network.provider.ITransitProvider
import com.trackr.core.network.provider.model.LineDetailRequest
import com.trackr.core.network.provider.model.StopDetailRequest
import com.trackr.core.testing.FakeFavoritesRepository
import com.trackr.core.testing.FakeSearchHistoryRepository
import com.trackr.core.testing.FakeSettingsRepository
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.io.IOException
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.incrementAndFetch
import kotlin.concurrent.atomics.plusAssign
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private fun busLine(id: String, name: String) = BusLineSummary(
    name = name,
    lineNo = id,
    directions = listOf(BusLineDirection(lineId = id, name = name, startStop = "A", endStop = "B"))
)

/**
 * 静态数据（城市列表、全城线路）的持久缓存与 SWR 行为（假 Provider + 内存版 [RemoteCacheStore]，不发 HTTP）。
 * 另外守住一条底线：实时接口（附近站 / 线路详情 / 时刻表）绝不读写静态缓存。
 */
@OptIn(ExperimentalAtomicApi::class)
class RealtimeRepositoryCacheTest {

    private class CacheProvider : ITransitProvider {
        override val sourceType: DataSourceType = DataSourceType.CUSTOM
        override val cacheKey: String = "test-source"

        val citiesCalls = AtomicInt(0)
        val linesCalls = AtomicInt(0)
        val nearbyCalls = AtomicInt(0)
        val lineDetailCalls = AtomicInt(0)
        val timetableCalls = AtomicInt(0)

        @Volatile var failCities: Boolean = false
        @Volatile var cities: List<TransitCity> = listOf(TransitCity(cityId = "034", cityName = "上海"))
        @Volatile var citiesGate: CompletableDeferred<Unit>? = null
        @Volatile var failLines: Boolean = false
        @Volatile var linesByCity: Map<String, List<BusLineSummary>> = mapOf("034" to listOf(busLine("l1", "49路")))
        @Volatile var linesGate: CompletableDeferred<Unit>? = null

        override fun supportsLine(lineId: String): Boolean = true
        override fun supportsStop(request: StopDetailRequest): Boolean = true
        override fun supportsLocationRadar(): Boolean = true

        override suspend fun getSupportedCities(): List<TransitCity> {
            citiesCalls += 1
            citiesGate?.await()
            if (failCities) throw IOException("cities down")
            return cities
        }

        override suspend fun resolveCityByLocation(wgsLat: Double, wgsLng: Double): String? = null

        override suspend fun search(city: TransitCity, keyword: String, userLat: Double?, userLng: Double?) =
            TransitSearchResult(keyword)

        override suspend fun getNearbyStops(city: TransitCity, wgsLat: Double, wgsLng: Double, limit: Int): List<NearbyStop> {
            nearbyCalls += 1
            throw IOException("offline")
        }

        override suspend fun getStopDetail(city: TransitCity, request: StopDetailRequest): List<NearbyStop> = emptyList()

        override suspend fun getTimetable(city: TransitCity, line: BusLineDirection, atTimeHHMM: String?): LineTimetable {
            timetableCalls += 1
            throw IOException("offline")
        }

        override suspend fun getLineDetail(city: TransitCity, request: LineDetailRequest): BusLineDetail {
            lineDetailCalls += 1
            throw IOException("offline")
        }

        override suspend fun listAllLines(city: TransitCity): List<BusLineSummary> {
            linesCalls += 1
            linesGate?.await()
            if (failLines) throw IOException("lines down")
            return linesByCity[city.cityId.ifBlank { city.cityName }].orEmpty()
        }
    }

    private class FakeRemoteCacheStore : RemoteCacheStore {
        private val lock = SynchronizedObject()
        private val recordsMap = LinkedHashMap<String, RemoteCacheRecord>()
        private val categoriesMap = LinkedHashMap<String, RemoteCacheCategory>()
        private var readCount = 0
        private var writeCount = 0
        private var deleteCount = 0

        val writes: Int get() = synchronized(lock) { writeCount }
        val reads: Int get() = synchronized(lock) { readCount }
        val deletes: Int get() = synchronized(lock) { deleteCount }
        val categories: Map<String, RemoteCacheCategory> get() = synchronized(lock) { categoriesMap.toMap() }

        override suspend fun read(key: String): RemoteCacheRecord? = synchronized(lock) {
            readCount++
            recordsMap[key]
        }

        override suspend fun write(key: String, category: RemoteCacheCategory, payloadJson: String, fetchedAtMillis: Long) {
            synchronized(lock) {
                writeCount++
                categoriesMap[key] = category
                recordsMap[key] = RemoteCacheRecord(payloadJson, fetchedAtMillis)
            }
        }

        override suspend fun delete(key: String) {
            synchronized(lock) {
                deleteCount++
                categoriesMap.remove(key)
                recordsMap.remove(key)
            }
        }

        override suspend fun clearCategory(category: RemoteCacheCategory) {
            synchronized(lock) {
                categoriesMap.filterValues { it == category }.keys.toList().forEach {
                    categoriesMap.remove(it)
                    recordsMap.remove(it)
                }
            }
        }

        override suspend fun stats(): List<RemoteCacheStat> = emptyList()
    }

    private val city = TransitCity(cityId = "034", cityName = "上海")
    private val initialWall = 1_700_000_000_000L
    private var now = 10_000L
    private var wallNow = initialWall
    private lateinit var provider: CacheProvider
    private lateinit var store: FakeRemoteCacheStore

    @BeforeTest
    fun setUp() {
        provider = CacheProvider()
        store = FakeRemoteCacheStore()
    }

    private fun repository(useStore: RemoteCacheStore = store) = DefaultRealtimeRepository(
        coordinator = TransitProviderCoordinator(provider),
        settings = FakeSettingsRepository(),
        favoritesRepository = FakeFavoritesRepository(),
        searchHistory = FakeSearchHistoryRepository(),
        userLocation = { null },
        clock = MonotonicClock { now },
        fetchScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        remoteCacheStore = useStore,
        wallClock = { wallNow }
    )

    private suspend fun awaitCondition(condition: () -> Boolean) {
        withTimeout(2_000L) {
            while (!condition()) delay(5.milliseconds)
        }
    }

    // ---- 城市列表 ----

    @Test
    fun getSupportedCities_coldStart_returnsDiskSeedImmediately_andRefreshesInBackground() = runBlocking {
        val first = repository()
        assertEquals(listOf("上海"), first.getSupportedCities().getOrThrow().map { it.cityName })
        assertEquals(1, provider.citiesCalls.load())
        assertEquals(1, store.writes)
        assertEquals(
            CacheFreshness(fromCache = false, fetchedAtMillis = initialWall),
            first.cacheFreshness.value[CacheFreshnessKeys.CITIES]
        )

        // 模拟进程重启：新仓库实例，墙钟前进 1 小时，数据源已更新；后台请求卡在 gate 上
        wallNow += 3_600_000L
        provider.cities = listOf(
            TransitCity(cityId = "034", cityName = "上海"),
            TransitCity(cityId = "051", cityName = "莆田")
        )
        val gate = CompletableDeferred<Unit>()
        provider.citiesGate = gate
        val restarted = repository()

        val seeded = restarted.getSupportedCities().getOrThrow()
        assertEquals(listOf("上海"), seeded.map { it.cityName })
        assertEquals(
            CacheFreshness(fromCache = true, fetchedAtMillis = initialWall),
            restarted.cacheFreshness.value[CacheFreshnessKeys.CITIES]
        )
        awaitCondition { provider.citiesCalls.load() == 2 }
        assertEquals(1, store.writes)

        gate.complete(Unit)
        awaitCondition { restarted.cacheFreshness.value[CacheFreshnessKeys.CITIES]?.fromCache == false }
        assertEquals(2, store.writes)

        val refreshed = restarted.getSupportedCities().getOrThrow()
        assertEquals(listOf("上海", "莆田"), refreshed.map { it.cityName })
        assertEquals(2, provider.citiesCalls.load())
        assertEquals(
            CacheFreshness(fromCache = false, fetchedAtMillis = wallNow),
            restarted.cacheFreshness.value[CacheFreshnessKeys.CITIES]
        )
    }

    @Test
    fun getSupportedCities_forceRefreshFailure_keepsOldCities_andSuccessUpdatesCache() = runBlocking {
        val repo = repository()
        assertEquals(listOf("上海"), repo.getSupportedCities().getOrThrow().map { it.cityName })
        val freshnessBefore = CacheFreshness(fromCache = false, fetchedAtMillis = initialWall)

        // 手动刷新失败（协调器把异常兜成空表）：旧城市保留，新鲜度不变，不写盘
        provider.failCities = true
        val afterFailure = repo.getSupportedCities(forceRefresh = true).getOrThrow()
        assertEquals(listOf("上海"), afterFailure.map { it.cityName })
        assertEquals(2, provider.citiesCalls.load())
        assertEquals(freshnessBefore, repo.cacheFreshness.value[CacheFreshnessKeys.CITIES])
        assertEquals(1, store.writes)

        // 恢复后手动刷新成功：新城市返回、写盘、新鲜度更新，24 小时内再取不再请求
        wallNow += 60_000L
        provider.failCities = false
        provider.cities = listOf(TransitCity(cityId = "051", cityName = "莆田"))
        val refreshed = repo.getSupportedCities(forceRefresh = true).getOrThrow()
        assertEquals(listOf("莆田"), refreshed.map { it.cityName })
        assertEquals(3, provider.citiesCalls.load())
        assertEquals(2, store.writes)
        assertEquals(
            CacheFreshness(fromCache = false, fetchedAtMillis = wallNow),
            repo.cacheFreshness.value[CacheFreshnessKeys.CITIES]
        )

        assertEquals(listOf("莆田"), repo.getSupportedCities().getOrThrow().map { it.cityName })
        assertEquals(3, provider.citiesCalls.load())
    }

    // ---- 全城线路 ----

    @Test
    fun listAllLines_coldStartWithDiskSeed_returnsOldValue_andRefreshesInBackground() = runBlocking {
        val first = repository()
        assertEquals(listOf("49路"), first.listAllLines(city).getOrThrow().map { it.name })
        assertEquals(1, provider.linesCalls.load())
        assertEquals(1, store.writes)
        assertEquals(
            CacheFreshness(fromCache = false, fetchedAtMillis = initialWall),
            first.cacheFreshness.value[CacheFreshnessKeys.cityLines(city)]
        )

        // 模拟重启，磁盘记录是 1 小时前抓的；数据源已有新线路
        wallNow += 3_600_000L
        provider.linesByCity = mapOf("034" to listOf(busLine("l1", "49路"), busLine("l2", "740路")))
        val gate = CompletableDeferred<Unit>()
        provider.linesGate = gate
        val restarted = repository()

        val cached = restarted.listAllLines(city).getOrThrow()
        assertEquals(listOf("49路"), cached.map { it.name })
        assertEquals(
            CacheFreshness(fromCache = true, fetchedAtMillis = initialWall),
            restarted.cacheFreshness.value[CacheFreshnessKeys.cityLines(city)]
        )
        awaitCondition { provider.linesCalls.load() == 2 }
        assertEquals(1, store.writes)

        gate.complete(Unit)
        awaitCondition { restarted.cacheFreshness.value[CacheFreshnessKeys.cityLines(city)]?.fromCache == false }
        assertEquals(2, store.writes)

        assertEquals(listOf("49路", "740路"), restarted.listAllLines(city).getOrThrow().map { it.name })
        assertEquals(2, provider.linesCalls.load())
        assertEquals(
            CacheFreshness(fromCache = false, fetchedAtMillis = wallNow),
            restarted.cacheFreshness.value[CacheFreshnessKeys.cityLines(city)]
        )
    }

    @Test
    fun listAllLines_memoryStale_returnsOldValue_andRefreshesInBackground() = runBlocking {
        val repo = repository()
        assertEquals(listOf("49路"), repo.listAllLines(city).getOrThrow().map { it.name })
        provider.linesByCity = mapOf("034" to listOf(busLine("l1", "49路"), busLine("l2", "740路")))
        val gate = CompletableDeferred<Unit>()
        provider.linesGate = gate

        // 还在 15 分钟新鲜期内：不发请求
        now += DefaultRealtimeRepository.CITY_LINES_MEMORY_FRESH_MS - 1
        assertEquals(listOf("49路"), repo.listAllLines(city).getOrThrow().map { it.name })
        assertEquals(1, provider.linesCalls.load())

        // 进入 stale：立即返回旧值，后台刷新
        now += 1
        wallNow += 5_000L
        val stale = repo.listAllLines(city).getOrThrow()
        assertEquals(listOf("49路"), stale.map { it.name })
        assertEquals(
            CacheFreshness(fromCache = true, fetchedAtMillis = initialWall),
            repo.cacheFreshness.value[CacheFreshnessKeys.cityLines(city)]
        )
        awaitCondition { provider.linesCalls.load() == 2 }
        gate.complete(Unit)
        awaitCondition { repo.cacheFreshness.value[CacheFreshnessKeys.cityLines(city)]?.fromCache == false }

        val fresh = repo.listAllLines(city).getOrThrow()
        assertEquals(listOf("49路", "740路"), fresh.map { it.name })
        assertEquals(2, provider.linesCalls.load())
        assertEquals(2, store.writes)
        assertEquals(
            CacheFreshness(fromCache = false, fetchedAtMillis = wallNow),
            repo.cacheFreshness.value[CacheFreshnessKeys.cityLines(city)]
        )
    }

    @Test
    fun listAllLines_expiredDiskSeed_isIgnored_andEmptyResultsAreNotCached() = runBlocking {
        val first = repository()
        assertEquals(listOf("49路"), first.listAllLines(city).getOrThrow().map { it.name })
        assertEquals(1, store.writes)

        // 隔了 25 小时（超过 24 小时磁盘有效期）冷启动，这次数据源返回空
        wallNow += 25 * 60 * 60 * 1000L
        provider.linesByCity = emptyMap()
        val restarted = repository()

        assertTrue(restarted.listAllLines(city).getOrThrow().isEmpty())
        assertEquals(2, provider.linesCalls.load())
        assertEquals(1, store.writes)
        assertTrue(restarted.cacheFreshness.value[CacheFreshnessKeys.cityLines(city)]?.fromCache == false)

        // 空结果不缓存：再次调用仍会请求数据源
        assertTrue(restarted.listAllLines(city).getOrThrow().isEmpty())
        assertEquals(3, provider.linesCalls.load())
        assertEquals(1, store.writes)
    }

    @Test
    fun listAllLines_providerFailure_returnsEmpty_andWritesNothing() = runBlocking {
        provider.failLines = true
        val repo = repository()

        assertTrue(repo.listAllLines(city).getOrThrow().isEmpty())
        assertEquals(1, provider.linesCalls.load())
        assertEquals(0, store.writes)
        assertTrue(store.reads >= 1)

        // 失败（协调器兜成空表）不缓存：下次仍会请求数据源
        assertTrue(repo.listAllLines(city).getOrThrow().isEmpty())
        assertEquals(2, provider.linesCalls.load())
        assertEquals(0, store.writes)
        assertEquals(0, store.deletes)
    }

    @Test
    fun listAllLines_cachesPerCity() = runBlocking {
        provider.linesByCity = mapOf(
            "034" to listOf(busLine("l1", "49路")),
            "051" to listOf(busLine("l2", "7路"))
        )
        val putian = TransitCity(cityId = "051", cityName = "莆田")
        val repo = repository()

        assertEquals(listOf("49路"), repo.listAllLines(city).getOrThrow().map { it.name })
        assertEquals(listOf("7路"), repo.listAllLines(putian).getOrThrow().map { it.name })
        // 各自命中内存缓存
        assertEquals(listOf("49路"), repo.listAllLines(city).getOrThrow().map { it.name })
        assertEquals(listOf("7路"), repo.listAllLines(putian).getOrThrow().map { it.name })

        assertEquals(2, provider.linesCalls.load())
        assertEquals(2, store.writes)
        assertEquals(
            setOf(RemoteCacheCategory.CITY_LINES),
            store.categories.values.toSet()
        )
        assertEquals(2, store.categories.keys.size)
    }

    @Test
    fun listAllLines_citiesWithBlankCityId_doNotShareCacheEntry() = runBlocking {
        // 部分县级市 cityId 为空（范县 / 清丰…）：缓存 key 必须按城市唯一标识区分，否则会互相串线路
        val fanxian = TransitCity(cityId = "", cityName = "范县", province = "河南")
        val qingfeng = TransitCity(cityId = "", cityName = "清丰", province = "河南")
        provider.linesByCity = mapOf(
            "范县" to listOf(busLine("l1", "1路 范县至王楼镇")),
            "清丰" to listOf(busLine("l2", "1路 清丰至县城"))
        )
        val repo = repository()

        assertEquals(listOf("1路 范县至王楼镇"), repo.listAllLines(fanxian).getOrThrow().map { it.name })
        assertEquals(listOf("1路 清丰至县城"), repo.listAllLines(qingfeng).getOrThrow().map { it.name })
        // 各自命中自己的缓存，不会拿到另一个县的线路
        assertEquals(listOf("1路 范县至王楼镇"), repo.listAllLines(fanxian).getOrThrow().map { it.name })
        assertEquals(listOf("1路 清丰至县城"), repo.listAllLines(qingfeng).getOrThrow().map { it.name })

        assertEquals(2, provider.linesCalls.load())
        assertEquals(2, store.categories.keys.size)
        assertEquals(
            CacheFreshness(fromCache = false, fetchedAtMillis = initialWall),
            repo.cacheFreshness.value[CacheFreshnessKeys.cityLines(qingfeng)]
        )
    }

    // ---- 底线：实时接口不读写静态缓存 ----

    @Test
    fun realtimeMethods_neverTouchRemoteCacheStore() = runBlocking {
        val repo = repository()

        // Provider 对实时接口一律抛错：也不应回落到静态缓存，更不应读写它
        // （附近站在协调器里把异常兜成空表，线路详情 / 时刻表把异常包成 Result.failure）
        assertTrue(repo.getNearbyStops(city, 31.2, 121.4, limit = 4).getOrThrow().isEmpty())
        assertTrue(repo.getLineDetail(city, "l1").isFailure)
        assertTrue(
            repo.getTimetable(
                city,
                BusLineDirection(lineId = "l1", name = "49路", startStop = "A", endStop = "B")
            ).isFailure
        )

        assertEquals(1, provider.nearbyCalls.load())
        assertEquals(1, provider.lineDetailCalls.load())
        assertEquals(1, provider.timetableCalls.load())
        assertEquals(0, store.reads)
        assertEquals(0, store.writes)
        assertTrue(repo.cacheFreshness.value.isEmpty())
    }
}
