package com.trackr.core.data.repository

import com.trackr.core.data.local.NoRemoteCacheStore
import com.trackr.core.data.local.RemoteCacheCategory
import com.trackr.core.data.local.RemoteCacheStore
import com.trackr.core.data.local.localJson
import com.trackr.core.data.provider.TransitProviderCoordinator
import com.trackr.core.domain.arrival.ArrivalState
import com.trackr.core.domain.arrival.ArrivalText
import com.trackr.core.domain.arrival.StopOrderResolver
import com.trackr.core.domain.math.RouteProjectionMath
import com.trackr.core.domain.platform.MonotonicClock
import com.trackr.core.domain.platform.ProcessMonotonicClock
import com.trackr.core.model.BusLineDetail
import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.BusLineSummary
import com.trackr.core.model.BusStop
import com.trackr.core.model.CityWeather
import com.trackr.core.model.DataSourceType
import com.trackr.core.model.FavoriteItem
import com.trackr.core.model.FavoriteStation
import com.trackr.core.model.LineOperatingState
import com.trackr.core.model.LineStationPair
import com.trackr.core.model.LineTimetable
import com.trackr.core.model.NearbyStop
import com.trackr.core.model.NearbyStopLineStatus
import com.trackr.core.model.ProvinceCityCatalog
import com.trackr.core.model.StandardCityCatalog
import com.trackr.core.model.TransitArrivalState
import com.trackr.core.model.TransitCity
import com.trackr.core.model.TransitNotice
import com.trackr.core.model.TransitSearchResult
import com.trackr.core.model.TransitSegmentRealtime
import com.trackr.core.network.provider.model.LineDetailRequest
import com.trackr.core.network.provider.model.StopDetailRequest
import com.trackr.core.network.remote.common.CacheValue
import com.trackr.core.network.remote.common.SingleFlightCache
import com.trackr.core.network.remote.common.StaleWhileRevalidateCache
import com.trackr.core.network.remote.common.suspendRunCatching
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlin.concurrent.Volatile
import kotlin.time.Clock

/**
 * 系统自带的逆地理（Android：`android.location.Geocoder`；iOS 暂无）。
 * 数据源的逆地理拿不到城市时才用它兜底。
 */
fun interface PlatformGeocoder {

    /** 返回 (城市名, 区县名)；不可用或失败时返回 null */
    suspend fun locate(wgsLat: Double, wgsLng: Double): Pair<String?, String?>?

    companion object {
        val None: PlatformGeocoder = PlatformGeocoder { _, _ -> null }
    }
}

/**
 * [RealtimeRepository] 的实现：查询逻辑原样搬自 `TransitRepository`（重构计划 §2.5）。
 * 设置、收藏、搜索历史仍由 `TransitRepository`（第 9 步换存储）提供，这里只读。
 *
 * @param clock 线路详情短缓存用的单调时钟；测试可注入
 * @param fetchScope 线路详情合并请求的执行作用域；测试可注入
 * @param remoteCacheStore 静态数据（城市列表、全城线路）磁盘缓存；默认没有（旧存储模式 / 测试）
 * @param wallClock 墙钟时间（毫秒）：磁盘缓存时间戳与有效期；测试可注入
 */
class DefaultRealtimeRepository(
    private val coordinator: TransitProviderCoordinator,
    private val settings: SettingsRepository,
    private val favoritesRepository: FavoritesRepository,
    private val searchHistory: SearchHistoryRepository,
    /** 站点详情 / 搜索没传用户坐标时用的最近定位（WGS-84） */
    private val userLocation: () -> Pair<Double, Double>?,
    private val geocoder: PlatformGeocoder = PlatformGeocoder.None,
    clock: MonotonicClock = ProcessMonotonicClock,
    fetchScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val remoteCacheStore: RemoteCacheStore = NoRemoteCacheStore,
    private val wallClock: () -> Long = { Clock.System.now().toEpochMilliseconds() }
) : RealtimeRepository {

    /** 内存中的静态站表有界 LRU 缓存（sourceKey|cityId|lineId -> List<BusStop>），受 [stopsLock] 保护 */
    private val stopsLock = SynchronizedObject()
    private val stopsCache = LinkedHashMap<String, List<BusStop>>(64)
    /** 收藏站序纠偏后的内存缓存（favoriteId -> correctedOrder），避免每 3 秒重复发两次串行请求 */
    private val correctedOrderCache = LinkedHashMap<String, Int>(32)

    /**
     * 线路详情 key：同一数据源 / 城市 / 线路 / 候车站的请求视为同一份数据
     */
    private data class LineDetailKey(
        val source: DataSourceType,
        val cityId: String,
        val cityCode: String,
        val lineId: String,
        val targetOrder: Int?,
        val stationId: String?
    )

    /**
     * 线路详情 in-flight 去重 + 短 TTL 缓存：
     * 首页收藏、详情页、追踪服务、小组件等同时请求同一线路时只发一次上游请求。
     */
    private val lineDetailFlights = SingleFlightCache<LineDetailKey, BusLineDetail>(
        ttlMillis = LINE_DETAIL_CACHE_TTL_MS,
        maxEntries = LINE_DETAIL_CACHE_MAX_ENTRIES,
        scope = fetchScope,
        clock = clock
    )

    /**
     * 方案详情页批量到站的短时去重缓存（2.5 秒，介于 2~3 秒防抖区间）：
     * 同一 `(数据源, 城市, 线路, 上车站)` 的并发 / 连续轮询共享一份结果；只驻内存，**不落盘**。
     */
    private val batchLineStationFlights = SingleFlightCache<LineDetailKey, BusLineDetail>(
        ttlMillis = BATCH_LINE_STATION_CACHE_TTL_MS,
        maxEntries = LINE_DETAIL_CACHE_MAX_ENTRIES,
        scope = fetchScope,
        clock = clock
    )

    private val _lineDetailUpdates = MutableSharedFlow<LineDetailUpdate>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    override val lineDetailUpdates: Flow<LineDetailUpdate> = _lineDetailUpdates.asSharedFlow()

    /** 收藏卡「没车时下一班」的时刻表短缓存：同一条线 30 秒内只查一次 */
    private val favoriteTimetableFlights = SingleFlightCache<String, LineTimetable>(
        ttlMillis = FAVORITE_TIMETABLE_TTL_MS,
        maxEntries = 64,
        scope = fetchScope,
        clock = clock
    )

    /**
     * 城市列表 SWR 缓存：新鲜 [CITIES_MEMORY_FRESH_MS]，更早的旧值（[CITIES_MEMORY_STALE_MS] 内）
     * 先返回并后台刷新；空列表不缓存。
     */
    private val citiesFlights = StaleWhileRevalidateCache<String, List<TransitCity>>(
        freshTtlMillis = CITIES_MEMORY_FRESH_MS,
        staleTtlMillis = CITIES_MEMORY_STALE_MS,
        maxEntries = 8,
        scope = fetchScope,
        clock = clock,
        wallClock = wallClock,
        cacheable = { it.isNotEmpty() },
        onRefreshed = { key, _ -> markRefreshed(key) }
    )

    /**
     * 全城线路 SWR 缓存：新鲜 [CITY_LINES_MEMORY_FRESH_MS]，[CITY_LINES_MEMORY_STALE_MS] 内可返回旧值
     * 并后台刷新；空列表不缓存（数据源不支持「列全部」的城市不反复落盘）。
     */
    private val cityLinesFlights = StaleWhileRevalidateCache<String, List<BusLineSummary>>(
        freshTtlMillis = CITY_LINES_MEMORY_FRESH_MS,
        staleTtlMillis = CITY_LINES_MEMORY_STALE_MS,
        maxEntries = 32,
        scope = fetchScope,
        clock = clock,
        wallClock = wallClock,
        cacheable = { it.isNotEmpty() },
        onRefreshed = { key, _ -> markRefreshed(key) }
    )

    private val cityListSerializer = ListSerializer(TransitCity.serializer())
    private val cityLinesSerializer = ListSerializer(BusLineSummary.serializer())

    private val _cacheFreshness = MutableStateFlow<Map<String, CacheFreshness>>(emptyMap())
    override val cacheFreshness: StateFlow<Map<String, CacheFreshness>> = _cacheFreshness.asStateFlow()

    /** 最近一次拿到的城市列表（切换模式补行政区划码时读） */
    @Volatile
    var cachedCities: List<TransitCity> = emptyList()
        private set

    override suspend fun getSupportedCities(forceRefresh: Boolean): Result<List<TransitCity>> = runCatching {
        val businessKey = CacheFreshnessKeys.CITIES
        val key = cacheKey(businessKey)

        if (!forceRefresh) {
            // 1) 进程内新鲜值：直接返回，不发请求
            val fresh = citiesFlights.getCached(key)?.takeIf { !it.isStale }
            if (fresh != null) {
                cachedCities = fresh.value
                return@runCatching fresh.value
            }

            // 2) 冷启动 / 内存里没有可用的旧值：先看磁盘种子（CITIES_DISK_MAX_AGE_MS 内可用），立刻顶住并后台刷新
            if (citiesFlights.getCached(key) == null) {
                seedCitiesFromDisk(key)
            }

            // 3) 经 SWR 取：陈旧立即返回并后台刷新；彻底过期则同步加载
            val result = citiesFlights.get(key) {
                val cities = coordinator.getSupportedCities(forceRefresh = true)
                if (cities.isNotEmpty()) persistCities(key, cities)
                cities
            }
            cachedCities = result.value
            publishFreshness(businessKey, result)
            return@runCatching result.value
        }

        // 手动刷新：同步走网络；失败 / 空结果不覆盖旧值，也不动缓存状态
        val cities = coordinator.getSupportedCities(forceRefresh = true)
        if (cities.isNotEmpty()) {
            persistCities(key, cities)
            citiesFlights.put(key, cities)
            cachedCities = cities
            _cacheFreshness.update {
                it + (businessKey to CacheFreshness(fromCache = false, fetchedAtMillis = wallClock()))
            }
            cities
        } else {
            cachedCities
        }
    }

    override suspend fun fetchAsset(url: String): ByteArray? = coordinator.fetchAsset(url)

    override suspend fun unreachableCities(cities: List<TransitCity>): Set<String> =
        runCatching { coordinator.unreachableCities(cities) }.getOrDefault(emptySet())

    override suspend fun listAllLines(city: TransitCity): Result<List<BusLineSummary>> = runCatching {
        val businessKey = CacheFreshnessKeys.cityLines(city)
        val key = cacheKey(businessKey)
        val mode = settings.engineMode.value

        // 冷启动 / 换城市：内存里没有可返回的值时，先看磁盘种子（CITY_LINES_DISK_MAX_AGE_MS 内可用）
        if (cityLinesFlights.getCached(key) == null) {
            seedCityLinesFromDisk(key)
        }

        val result = cityLinesFlights.get(key) {
            val lines = coordinator.listAllLines(city, mode)
            if (lines.isNotEmpty()) persistCityLines(key, lines)
            lines
        }
        publishFreshness(businessKey, result)
        result.value
    }

    /** 缓存 key：数据源 + 业务 key（[CacheFreshnessKeys] 里的 key 不含 '|'） */
    private fun cacheKey(businessKey: String): String = "${sourceKey()}|$businessKey"

    private fun sourceKey(): String =
        coordinator.providerFor(DataSourceType.CUSTOM)?.cacheKey
            ?: coordinator.providers.values.firstOrNull()?.cacheKey
            ?: "default"

    /** 后台刷新成功后把对应业务 key 标成「非缓存」 */
    private fun markRefreshed(internalKey: String) {
        publishFreshness(
            businessKey = internalKey.substringAfter('|', internalKey),
            next = CacheFreshness(fromCache = false, fetchedAtMillis = wallClock())
        )
    }

    private fun publishFreshness(businessKey: String, value: CacheValue<*>) {
        publishFreshness(businessKey, CacheFreshness(fromCache = value.isStale, fetchedAtMillis = value.fetchedAtMillis))
    }

    /**
     * 更新某一项的新鲜度。后台刷新可能比「返回旧值的那次 get」先完成：
     * 若当前状态的时间戳更晚（新一轮抓取已落库），不让较旧的 stale 结果盖回去。
     * 同一份数据（时间戳相同）再次被读出且已 stale 时，应如实标成 fromCache = true。
     */
    private fun publishFreshness(businessKey: String, next: CacheFreshness) {
        _cacheFreshness.update { current ->
            val existing = current[businessKey]
            val keepExisting = existing != null && existing.fetchedAtMillis > next.fetchedAtMillis
            if (keepExisting) current else current + (businessKey to next)
        }
    }

    private data class DiskSeed<T>(val value: T, val fetchedAtMillis: Long, val ageMillis: Long)

    /** 读磁盘种子：超过 [maxAgeMillis] 或解不出来都当没有 */
    private suspend fun <T> readDiskSeed(key: String, maxAgeMillis: Long, decode: (String) -> T?): DiskSeed<T>? {
        val record = remoteCacheStore.read(key) ?: return null
        val age = (wallClock() - record.fetchedAtMillis).coerceAtLeast(0L)
        if (age >= maxAgeMillis) return null
        val value = decode(record.payloadJson) ?: return null
        return DiskSeed(value, record.fetchedAtMillis, age)
    }

    private suspend fun seedCitiesFromDisk(key: String) {
        val seed = readDiskSeed(key, CITIES_DISK_MAX_AGE_MS) { decodeCities(it) } ?: return
        if (seed.value.isEmpty()) return
        citiesFlights.put(
            key = key,
            value = seed.value,
            freshForMillis = 0L,
            usableForMillis = CITIES_DISK_MAX_AGE_MS - seed.ageMillis,
            fetchedAtMillis = seed.fetchedAtMillis
        )
    }

    private suspend fun seedCityLinesFromDisk(key: String) {
        val seed = readDiskSeed(key, CITY_LINES_DISK_MAX_AGE_MS) { decodeCityLines(it) } ?: return
        if (seed.value.isEmpty()) return
        cityLinesFlights.put(
            key = key,
            value = seed.value,
            freshForMillis = 0L,
            usableForMillis = CITY_LINES_DISK_MAX_AGE_MS - seed.ageMillis,
            fetchedAtMillis = seed.fetchedAtMillis
        )
    }

    private suspend fun persistCities(key: String, cities: List<TransitCity>) {
        val payload = runCatching { localJson.encodeToString(cityListSerializer, cities) }.getOrNull() ?: return
        if (payload.length > MAX_CACHE_PAYLOAD_CHARS) return
        remoteCacheStore.write(key, RemoteCacheCategory.CITY_LIST, payload, wallClock())
    }

    private suspend fun persistCityLines(key: String, lines: List<BusLineSummary>) {
        val payload = runCatching { localJson.encodeToString(cityLinesSerializer, lines) }.getOrNull() ?: return
        if (payload.length > MAX_CACHE_PAYLOAD_CHARS) return
        remoteCacheStore.write(key, RemoteCacheCategory.CITY_LINES, payload, wallClock())
    }

    private fun decodeCities(json: String): List<TransitCity>? =
        runCatching { localJson.decodeFromString(cityListSerializer, json) }.getOrNull()

    private fun decodeCityLines(json: String): List<BusLineSummary>? =
        runCatching { localJson.decodeFromString(cityLinesSerializer, json) }.getOrNull()

    override suspend fun resolveCityByLocation(wgsLat: Double, wgsLng: Double): Result<TransitCity?> = runCatching {
        withContext(Dispatchers.IO) {
            // 1) 优先尝试雷达 Provider GPS 逆地理服务（单次请求同时取地级市 + 区县）
            var (resolvedName, rawDistrict) = coordinator.resolveLocationByCoords(wgsLat, wgsLng)

            // 2) 地级市或区县任一缺失时，用系统自带逆地理（Android Geocoder）补齐：
            // 部分数据源逆地理只返回地级市不带区县，不补齐会导致县级定位落回地级市（Issue #57）。
            if (resolvedName.isNullOrBlank() || rawDistrict.isNullOrBlank()) {
                try {
                    geocoder.locate(wgsLat, wgsLng)?.let { (city, district) ->
                        if (resolvedName.isNullOrBlank()) resolvedName = city
                        if (rawDistrict.isNullOrBlank()) rawDistrict = district
                    }
                } catch (_: Exception) {
                }
            }

            val supportedCities = getSupportedCities().getOrDefault(emptyList())
            val candidateCities = supportedCities.ifEmpty { StandardCityCatalog.fallbackCities() }

            // 2.5) 定位在县 / 县级市 / 独立县级区时，优先匹配支持列表里的同名县城（Issue #6 / #57）
            matchCountyLevelCity(rawDistrict, resolvedName, candidateCities)?.let { county ->
                val prov = county.province.takeIf { it.isNotBlank() && it != "其他" }
                    ?: ProvinceCityCatalog.inferProvince(county.cityName, county.cityCode)
                return@withContext county.copy(province = prov)
            }

            // 3) 若仍为空，使用内置离线核心城市 Haversine 距离（80km 以内）兜底
            if (resolvedName.isNullOrBlank()) {
                resolvedName = ProvinceCityCatalog.findNearestCityName(wgsLat, wgsLng)
            }

            val cityName = resolvedName
            if (cityName.isNullOrBlank()) {
                return@withContext null
            }

            val cleanTarget = ProvinceCityCatalog.cleanCityName(cityName)

            // 4) 在候选城市列表中匹配（先无后缀精准匹配，再退回包含匹配，避免「唐山」先命中「唐山汉沽」）
            val matched = candidateCities.firstOrNull { city ->
                ProvinceCityCatalog.cleanCityName(city.cityName) == cleanTarget
            } ?: candidateCities.firstOrNull { city ->
                val cleanItem = ProvinceCityCatalog.cleanCityName(city.cityName)
                cleanItem.contains(cleanTarget) || cleanTarget.contains(cleanItem)
            }

            if (matched != null) {
                val prov = if (matched.province.isNotBlank() && matched.province != "其他") {
                    matched.province
                } else {
                    ProvinceCityCatalog.inferProvince(matched.cityName, matched.cityCode)
                }
                return@withContext matched.copy(province = prov)
            }

            // 若 getSupportedCities() 中未包含，但为 ProvinceCityCatalog 中已知城市，构造返回以确保定位切换城市永不失败
            if (cleanTarget.isNotBlank() && ProvinceCityCatalog.isKnownCity(cleanTarget)) {
                val inferredProvince = ProvinceCityCatalog.inferProvince(cleanTarget)
                return@withContext TransitCity(
                    cityId = "",
                    cityName = cleanTarget,
                    province = inferredProvince
                )
            }

            null
        }
    }

    override suspend fun getNearbyStops(
        city: TransitCity,
        wgsLat: Double,
        wgsLng: Double,
        limit: Int
    ): Result<List<NearbyStop>> = runCatching {
        coordinator.getNearbyStops(city, wgsLat, wgsLng, limit, settings.engineMode.value)
    }

    override suspend fun getStopDetail(
        city: TransitCity,
        stopId: String?,
        stopName: String?,
        physicalStId: String?,
        namesakeStId: String?,
        stationLat: Double?,
        stationLng: Double?,
        userLat: Double?,
        userLng: Double?
    ): Result<List<NearbyStop>> = suspendRunCatching {
        val location = userLocation()
        val request = StopDetailRequest(
            stopId = stopId,
            stopName = stopName,
            physicalStId = physicalStId,
            namesakeStId = namesakeStId,
            stationLat = stationLat,
            stationLng = stationLng,
            userLat = userLat ?: location?.first,
            userLng = userLng ?: location?.second
        )
        coordinator.getStopDetail(city, request, settings.engineMode.value)
    }

    override suspend fun search(
        city: TransitCity,
        keyword: String,
        userLat: Double?,
        userLng: Double?
    ): Result<TransitSearchResult> = runCatching {
        val location = userLocation()
        val result = coordinator.search(
            city = city,
            keyword = keyword,
            mode = settings.engineMode.value,
            userLat = userLat ?: location?.first,
            userLng = userLng ?: location?.second
        )
        if (result.lines.isNotEmpty() || result.stops.isNotEmpty()) {
            searchHistory.addSearchHistory(keyword)
        }
        result
    }

    override suspend fun getLineDetail(
        city: TransitCity,
        lineId: String,
        targetOrder: Int?,
        stationId: String?,
        wgsLat: Double?,
        wgsLng: Double?,
        source: DataSourceType,
        lineNameHint: String,
        directionHint: Int
    ): Result<BusLineDetail> {
        val request = LineDetailRequest(
            lineId = lineId,
            targetOrder = targetOrder,
            stationId = stationId,
            wgsLat = wgsLat,
            wgsLng = wgsLng,
            source = source,
            lineNameHint = lineNameHint,
            directionHint = directionHint
        )
        val key = LineDetailKey(
            source = source,
            cityId = city.cityId,
            cityCode = city.cityCode.orEmpty(),
            lineId = lineId,
            targetOrder = targetOrder,
            stationId = stationId
        )
        return suspendRunCatching {
            lineDetailFlights.get(key) {
                fetchLineDetail(city, request).also { detail ->
                    // 每份真正从上游拿到的数据都广播出去：追踪服务等车时直接用页面刚拿到的这份刷新通知，
                    // 通知和页面就是同一份数据，也不多打一次请求（issue #41）
                    _lineDetailUpdates.tryEmit(LineDetailUpdate(source, lineId, targetOrder, detail))
                }
            }
        }
    }

    private suspend fun fetchLineDetail(city: TransitCity, request: LineDetailRequest): BusLineDetail {
        val detail = coordinator.getLineDetail(city, request, settings.engineMode.value)
        val sourceKey = (request.source ?: detail.line.source).let { coordinator.providerFor(it)?.cacheKey }.orEmpty()
        val cacheKey = "$sourceKey|${city.cityId}|${request.lineId}"

        // 静态站表有界 LRU 内存缓存维护
        val effectiveStops = synchronized(stopsLock) {
            if (detail.stops.isNotEmpty()) {
                stopsCache.remove(cacheKey)
                if (stopsCache.size >= STOPS_CACHE_MAX_ENTRIES) {
                    stopsCache.keys.firstOrNull()?.let(stopsCache::remove)
                }
                stopsCache[cacheKey] = detail.stops
                detail.stops
            } else {
                stopsCache.remove(cacheKey)?.also { stopsCache[cacheKey] = it } ?: detail.stops
            }
        }

        return if (effectiveStops !== detail.stops) {
            detail.copy(stops = effectiveStops)
        } else {
            detail
        }
    }

    /**
     * 方案详情页多线路批量实时到站：
     * - 按 `lineId|stationId` 去重后并发拉取（限流 [BATCH_LINE_STATION_CONCURRENCY]）；
     * - 单条失败用 `runCatching` 隔离为 [TransitSegmentRealtime.Offline]，不拖累整次刷新；
     * - **隐私红线**：请求 `wgsLat / wgsLng` 恒为 null（绝不回退 [userLocation]），也不写入 [remoteCacheStore]，
     *   只复用内存中的 [batchLineStationFlights] 做 2.5 秒短时去重。
     */
    override suspend fun batchFetchLineStationRealtime(
        pairs: List<LineStationPair>
    ): Result<Map<String, TransitSegmentRealtime>> = runCatching {
        val uniquePairs = pairs
            .filter { it.lineId.isNotBlank() && !it.lineId.startsWith("line_") }
            .distinctBy { it.key }
        if (uniquePairs.isEmpty()) return@runCatching emptyMap()

        coroutineScope {
            val gate = Semaphore(BATCH_LINE_STATION_CONCURRENCY)
            uniquePairs.map { pair ->
                async {
                    val realtime = try {
                        gate.withPermit { fetchLineStationRealtime(pair) }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        null
                    }
                    pair.key to (realtime ?: TransitSegmentRealtime.offline(
                        lineId = pair.lineId,
                        lineName = pair.lineName,
                        stationId = pair.stationId,
                        stationName = pair.stationName
                    ))
                }
            }.awaitAll().toMap()
        }
    }

    private suspend fun fetchLineStationRealtime(pair: LineStationPair): TransitSegmentRealtime? {
        val city = TransitCity(
            cityId = pair.cityId,
            cityName = pair.cityName,
            cityCode = pair.cityCode?.takeIf { it.isNotBlank() }
        )
        val stationId = pair.stationId.takeIf { it.isNotBlank() }
        val key = LineDetailKey(
            source = pair.source,
            cityId = pair.cityId,
            cityCode = pair.cityCode.orEmpty(),
            lineId = pair.lineId,
            targetOrder = pair.targetOrder,
            stationId = stationId
        )
        val detail = batchLineStationFlights.get(key) {
            coordinator.getLineDetail(
                city = city,
                request = LineDetailRequest(
                    lineId = pair.lineId,
                    targetOrder = pair.targetOrder,
                    stationId = stationId,
                    // 隐私红线：批量实时到站只按线路/站点查询，绝不携带设备 GPS 坐标
                    wgsLat = null,
                    wgsLng = null,
                    source = pair.source,
                    lineNameHint = pair.lineName,
                    directionHint = pair.direction
                ),
                mode = settings.engineMode.value
            )
        }
        return toTransitSegmentRealtime(pair, detail)
    }

    private fun toTransitSegmentRealtime(
        pair: LineStationPair,
        detail: BusLineDetail
    ): TransitSegmentRealtime {
        val lineName = pair.lineName.ifBlank { detail.line.name }
        val directionText = detail.line.endStop.takeIf { it.isNotBlank() }?.let { "${it}方向" } ?: ""
        val targetOrder = pair.targetOrder?.takeIf { it > 0 }
            ?: detail.stops.firstOrNull { !pair.stationId.isBlank() && it.stopId == pair.stationId }?.order
            ?: detail.stops.firstOrNull {
                pair.stationName.isNotBlank() &&
                    RouteProjectionMath.coreStopName(it.name) == RouteProjectionMath.coreStopName(pair.stationName)
            }?.order
            ?: detail.targetOrder.takeIf { it > 0 }

        val nearest = targetOrder?.let { order ->
            detail.buses.filter { it.order <= order }
                .maxByOrNull { it.order + it.segmentProgress }
        }

        if (targetOrder != null && nearest != null) {
            val stopsLeft = (targetOrder - nearest.order).coerceAtLeast(0)
            return when (val state = ArrivalText.stateForBus(targetOrder, nearest)) {
                is ArrivalState.Arriving -> {
                    val display = ArrivalText.format(state)
                    TransitSegmentRealtime(
                        lineId = pair.lineId,
                        lineName = lineName,
                        stationId = pair.stationId,
                        stationName = pair.stationName,
                        state = TransitArrivalState.Approaching,
                        text = "即将到站",
                        shortText = display.short.takeIf { it.isNotBlank() } ?: "即将到站",
                        stopsAway = stopsLeft,
                        etaMinutes = ArrivalText.minutesOf(nearest.etaSeconds) ?: (stopsLeft * 2).coerceAtLeast(1),
                        directionText = directionText,
                        vehiclePlate = nearest.friendlyPlate,
                        rideStopsCount = 0
                    )
                }
                is ArrivalState.OnTheWay -> {
                    val minutes = state.minutes
                    val text = listOfNotNull(
                        stopsLeft.takeIf { it > 0 }?.let { "$it 站" },
                        minutes?.let { "约 $it 分钟" }
                    ).joinToString(" · ").ifBlank { "即将到站" }
                    val shortText = when {
                        stopsLeft <= 1 && stopsLeft > 0 -> "$stopsLeft 站"
                        stopsLeft > 1 -> "$stopsLeft 站"
                        minutes != null -> "$minutes 分钟"
                        else -> ArrivalText.format(state).short
                    }
                    TransitSegmentRealtime(
                        lineId = pair.lineId,
                        lineName = lineName,
                        stationId = pair.stationId,
                        stationName = pair.stationName,
                        state = TransitArrivalState.OnTheWay,
                        text = text,
                        shortText = shortText,
                        stopsAway = stopsLeft,
                        etaMinutes = minutes ?: Int.MAX_VALUE,
                        directionText = directionText,
                        vehiclePlate = nearest.friendlyPlate,
                        rideStopsCount = 0
                    )
                }
                else -> noVehicleSegment(pair, detail, lineName, directionText)
            }
        }
        return noVehicleSegment(pair, detail, lineName, directionText)
    }

    private fun noVehicleSegment(
        pair: LineStationPair,
        detail: BusLineDetail,
        lineName: String,
        directionText: String
    ): TransitSegmentRealtime {
        val text = when (detail.operatingState) {
            LineOperatingState.ENDED -> "末班已过"
            LineOperatingState.WAITING -> "等待发车"
            LineOperatingState.SUSPENDED -> "暂停运营"
            LineOperatingState.NO_REALTIME -> "未开通实时"
            LineOperatingState.RUNNING -> detail.statusDescription.ifBlank { "暂无车辆" }
        }
        val shortText = when (detail.operatingState) {
            LineOperatingState.ENDED -> "末班已过"
            LineOperatingState.WAITING -> "等待发车"
            LineOperatingState.SUSPENDED -> "暂停运营"
            LineOperatingState.NO_REALTIME -> "未开通"
            LineOperatingState.RUNNING -> "暂无车辆"
        }
        return TransitSegmentRealtime(
            lineId = pair.lineId,
            lineName = lineName,
            stationId = pair.stationId,
            stationName = pair.stationName,
            state = TransitArrivalState.NoVehicle,
            text = text,
            shortText = shortText,
            directionText = directionText
        )
    }

    override suspend fun getTimetable(
        city: TransitCity,
        line: BusLineDirection,
        atTimeHHMM: String?
    ): Result<LineTimetable> = runCatching {
        coordinator.getTimetable(city, line, atTimeHHMM, settings.engineMode.value)
    }

    override suspend fun getNotices(city: TransitCity): Result<List<TransitNotice>> = runCatching {
        coordinator.getNotices(city)
    }

    override suspend fun getWeather(city: TransitCity): Result<CityWeather?> = runCatching {
        coordinator.getWeather(city)
    }

    override fun stopDetailIncludesBuses(source: DataSourceType): Boolean =
        coordinator.providerFor(source)?.stopDetailIncludesBuses() ?: true

    /** 收藏线路没车、线路详情又没给下一班时，用时刻表兜一次（30 秒内同一条线复用） */
    private suspend fun nextDepartureFromTimetable(city: TransitCity, line: BusLineDirection): String? {
        val key = "${line.source.name}|${line.lineId}|${line.direction}|${city.cityId}|${city.cityCode.orEmpty()}"
        val timetable = runCatching {
            favoriteTimetableFlights.get(key) {
                coordinator.getTimetable(city, line, null, settings.engineMode.value)
            }
        }.getOrNull() ?: return null
        return timetable.nextDeparture
    }

    override suspend fun refreshFavoritesRealtime(): Result<Map<String, NearbyStop>> = runCatching {
        val favs = favoritesRepository.favorites.value
        val stations = favoritesRepository.favoriteStations.value
        if (favs.isEmpty() && stations.isEmpty()) return@runCatching emptyMap()

        coroutineScope {
            val gate = Semaphore(FAVORITES_REFRESH_CONCURRENCY)
            // 收藏的站（issue #47）：每个站 1 次站点请求，找回默认站台
            val stationTasks = stations.map { station ->
                async {
                    station.id to gate.withPermit {
                        // 单个站失败不拖累整次刷新：请求失败返回 null，首页沿用「正在查车」
                        runCatching { fetchFavoriteStation(station) }.getOrNull()
                    }
                }
            }
            val tasks = favs.map { fav ->
                async {
                    val city = TransitCity(
                        cityId = fav.cityId,
                        cityName = fav.cityName,
                        cityCode = fav.cityCode.takeIf { it.isNotBlank() }
                    )
                    suspend fun fetch(order: Int) = gate.withPermit {
                        runCatching {
                            getLineDetail(
                                city = city,
                                lineId = fav.lineId,
                                targetOrder = order,
                                stationId = fav.targetStopId,
                                source = fav.source
                            ).getOrNull()
                        }.getOrNull()
                    }

                    val cachedOrder = synchronized(stopsLock) { correctedOrderCache[fav.id] }
                    var targetOrder = cachedOrder ?: fav.targetOrder
                    var lineRes = fetch(targetOrder)
                    // 若旧收藏保存的站序有误（issue #41「900 站」）：按站名找回真站序再查一次并记住结果，避免后续每 3 秒发双倍请求
                    val corrected = lineRes?.let {
                        StopOrderResolver.correctedOrder(
                            stops = it.stops,
                            order = targetOrder,
                            stopName = fav.targetStopName,
                            lat = fav.wgsLat,
                            lng = fav.wgsLng,
                            nameMismatchIsSuspect = false
                        )
                    }
                    if (corrected != null) {
                        targetOrder = corrected
                        synchronized(stopsLock) {
                            if (correctedOrderCache.size >= STOPS_CACHE_MAX_ENTRIES) {
                                correctedOrderCache.keys.firstOrNull()?.let(correctedOrderCache::remove)
                            }
                            correctedOrderCache[fav.id] = corrected
                        }
                        lineRes = fetch(corrected) ?: lineRes
                    }

                    if (lineRes != null) {
                        val approaching = lineRes.buses.filter { it.order <= targetOrder }
                        // 线路详情未返回下一班发车时间且无在途车辆时，回落时刻表，收藏卡才不会只剩「暂无在途车辆」。
                        val nextDeparture = lineRes.nextDepartureFromStart
                            ?: if (approaching.isEmpty()) {
                                gate.withPermit { nextDepartureFromTimetable(city, lineRes.line) }
                            } else {
                                null
                            }
                        val lineStatus = NearbyStopLineStatus(
                            line = lineRes.line,
                            targetOrder = targetOrder,
                            targetStopId = fav.targetStopId,
                            targetStopName = fav.targetStopName,
                            statusText = lineRes.statusDescription,
                            preArrivalTime = nextDeparture,
                            approachingBuses = approaching
                        )
                        val stop = NearbyStop(
                            stopId = fav.targetStopId,
                            name = fav.targetStopName,
                            wgsLat = fav.wgsLat,
                            wgsLng = fav.wgsLng,
                            lines = listOf(lineStatus)
                        )
                        fav.id to stop
                    } else null
                }
            }
            val stationResults = stationTasks.awaitAll().mapNotNull { (id, stop) ->
                stop?.let { FavoriteItem.stationKey(id) to it }
            }
            tasks.awaitAll().filterNotNull().toMap() + stationResults
        }
    }

    /**
     * 查一个收藏的站的默认站台。请求失败返回 null（首页沿用「正在查车」）；请求成功但找不到站台时返回一个
     * 没有线路的站（首页显示「暂时查不到」）。
     */
    private suspend fun fetchFavoriteStation(station: FavoriteStation): NearbyStop? {
        val city = TransitCity(
            cityId = station.cityId,
            cityName = station.cityName,
            cityCode = station.cityCode.takeIf { it.isNotBlank() }
        )
        // 收藏实时轮询只带站点自身坐标，绝不回退到 userLocation()：轮询链路不携带任何用户定位坐标
        val request = StopDetailRequest(
            stopId = station.stopId.takeIf { it.isNotBlank() },
            stopName = station.stopName.takeIf { it.isNotBlank() },
            physicalStId = station.physicalStId.takeIf { it.isNotBlank() },
            namesakeStId = station.namesakeStId.takeIf { it.isNotBlank() },
            stationLat = station.wgsLat.takeIf { it > 0.0 },
            stationLng = station.wgsLng.takeIf { it > 0.0 },
            userLat = null,
            userLng = null
        )
        val platforms = coordinator.getStopDetail(city, request, settings.engineMode.value)
        return StationPlatformMatcher.pick(platforms, station)
            ?: NearbyStop(stopId = station.stopId, name = station.stopName, source = station.source)
    }

    companion object {
        /**
         * 线路详情短缓存时长：小于 3 秒的轮询周期，保证每轮轮询都拿到新数据；
         * 只用来合并同一时刻的重复请求（追踪服务、线路页、首页同时请求同一条线）
         */
        const val LINE_DETAIL_CACHE_TTL_MS = 2_000L
        const val LINE_DETAIL_CACHE_MAX_ENTRIES = 64

        /** 方案详情页批量到站的短时去重 TTL（2~3 秒防抖） */
        const val BATCH_LINE_STATION_CACHE_TTL_MS = 2_500L
        /** 批量到站并发上限，避免方案详情多线路同时打爆数据源 */
        const val BATCH_LINE_STATION_CONCURRENCY = 4

        /** 收藏卡时刻表回落缓存时长 */
        const val FAVORITE_TIMETABLE_TTL_MS = 30_000L

        /** 城市列表内存新鲜期：24 小时 */
        const val CITIES_MEMORY_FRESH_MS = 24L * 60 * 60 * 1000
        /** 城市列表内存旧值最长可返回时间：7 天（超过则同步加载） */
        const val CITIES_MEMORY_STALE_MS = 7L * 24 * 60 * 60 * 1000
        /** 城市列表磁盘记录最长可用时间：7 天 */
        const val CITIES_DISK_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

        /** 全城线路内存新鲜期：15 分钟 */
        const val CITY_LINES_MEMORY_FRESH_MS = 15L * 60 * 1000
        /** 全城线路内存旧值最长可返回时间：24 小时 */
        const val CITY_LINES_MEMORY_STALE_MS = 24L * 60 * 60 * 1000
        /** 全城线路磁盘记录最长可用时间：24 小时 */
        const val CITY_LINES_DISK_MAX_AGE_MS = 24L * 60 * 60 * 1000

        /** 单条磁盘缓存 JSON 的字符上限（约 512K 字符）：异常大的响应不落盘 */
        const val MAX_CACHE_PAYLOAD_CHARS = 512 * 1024
        /** 内存静态站表缓存条目上限 */
        const val STOPS_CACHE_MAX_ENTRIES = 256
        /** 首页收藏实时刷新的最大并发请求数 */
        const val FAVORITES_REFRESH_CONCURRENCY = 6
    }
}

/**
 * 把逆地理得到的区县名匹配为支持列表里的县级城市（Issue #6 / #57）。
 *
 * - 县 / 县级市 / 旗：清洗后名字完全相同，省份不冲突；候选带有上级地级市时须与定位地级市一致。
 * - 市辖区（"区" 结尾，如佛山顺德区、龙岩永定区、连云港赣榆区等撤县设区且独立公交系统）：
 *   仅在省份**严格一致**（不能因省份未知放行）且上级地级市不冲突时匹配，
 *   避免北京「朝阳区」误配辽宁「朝阳」或普通市辖区误配。
 */
internal fun matchCountyLevelCity(
    rawDistrict: String?,
    prefectureName: String?,
    supportedCities: List<TransitCity>
): TransitCity? {
    val district = rawDistrict?.trim().orEmpty()
    if (district.isBlank()) return null
    val isUrbanDistrict = district.endsWith("区")
    if (!(district.endsWith("县") || district.endsWith("市") || district.endsWith("旗") || isUrbanDistrict)) {
        return null
    }

    val cleanDistrict = ProvinceCityCatalog.cleanCityName(district)
    if (cleanDistrict.isBlank()) return null
    val cleanPrefecture = prefectureName?.takeIf { it.isNotBlank() }?.let { ProvinceCityCatalog.cleanCityName(it) }
    if (!cleanPrefecture.isNullOrBlank() && cleanPrefecture == cleanDistrict) {
        return null
    }

    val expectedProvince = prefectureName
        ?.takeIf { it.isNotBlank() }
        ?.let { ProvinceCityCatalog.cleanCityName(ProvinceCityCatalog.inferProvince(it)) }
        ?.takeIf { it.isNotBlank() && it != "其他" }

    // 市辖区缺少省份校验时不匹配，防止跨省同名误命中
    if (isUrbanDistrict && expectedProvince == null) return null

    val candidates = supportedCities.filter { city ->
        val cleanCity = ProvinceCityCatalog.cleanCityName(city.cityName)
        if (cleanCity != cleanDistrict && city.cityName.trim() != district) return@filter false

        val cityPrefecture = city.effectivePrefecture?.let { ProvinceCityCatalog.cleanCityName(it) }
        if (!cleanPrefecture.isNullOrBlank() && !cityPrefecture.isNullOrBlank() && cityPrefecture != cleanPrefecture) {
            return@filter false
        }

        if (expectedProvince == null) return@filter true
        val cityProvince = ProvinceCityCatalog.cleanCityName(
            city.province.takeIf { it.isNotBlank() && it != "其他" }
                ?: ProvinceCityCatalog.inferProvince(city.cityName, city.cityCode)
        )
        if (isUrbanDistrict) {
            cityProvince == expectedProvince
        } else {
            cityProvince.isBlank() || cityProvince == "其他" || cityProvince == expectedProvince
        }
    }

    // 多个候选时优先选明确挂在当前地级市下面的县
    return candidates.firstOrNull { city ->
        !cleanPrefecture.isNullOrBlank() &&
            city.effectivePrefecture?.let { ProvinceCityCatalog.cleanCityName(it) } == cleanPrefecture
    } ?: candidates.firstOrNull()
}
