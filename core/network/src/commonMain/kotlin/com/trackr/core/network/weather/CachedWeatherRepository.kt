package com.trackr.core.network.weather

import com.trackr.core.domain.platform.MonotonicClock
import com.trackr.core.domain.platform.ProcessMonotonicClock
import com.trackr.core.network.remote.common.CacheValue
import com.trackr.core.network.remote.common.SingleFlightCache
import com.trackr.core.network.remote.common.StaleWhileRevalidateCache
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.time.Clock

/**
 * 天气类数据的缓存快照：数据本体 + SWR 元信息。
 *
 * @property value 数据本体
 * @property fetchedAtMillis 这份数据原始抓取时的墙钟毫秒（供界面展示「更新于…」角标）
 * @property isStale 当前返回的是已过 30 分钟新鲜期的旧缓存（后台正在静默刷新，或刷新失败）
 * @property isOffline 后台静默刷新失败 / 无网络，当前返回的是 24 小时内的离线缓存
 */
data class WeatherSnapshot<T : Any>(
    val value: T,
    val fetchedAtMillis: Long,
    val isStale: Boolean = false,
    val isOffline: Boolean = false,
)

/**
 * 天气 / 限行 / 逆地理名称的带缓存与并发去重仓库。
 *
 * 天气报告与车辆限行采用 **SWR（stale-while-revalidate）**，分三态：
 * - `age < 30 分钟`（[WEATHER_TTL_MILLIS]）：命中新鲜缓存，直接返回，不发请求（[WeatherSnapshot.isStale] = false）；
 * - `30 分钟 <= age < 24 小时`（[STALE_TTL_MILLIS]）：立即返回旧缓存（`isStale = true`，带 [WeatherSnapshot.fetchedAtMillis]
 *   供界面显示「缓存数据 · 更新于…」角标），同时在后台静默刷新；成功后替换内存与磁盘，失败时旧值继续可用，
 *   标记 `isOffline = true` 并通过本次请求的 `onRefresh` 回调送达离线快照（界面切「离线缓存 · 更新于…」）；
 * - `age >= 24 小时` 或没有缓存：同步等待上游请求；失败返回 [Result.failure]（过期旧值不再返回）。
 *
 * 磁盘快照（离线兜底）：
 * - 经 [WeatherDiskCache] 落到 Room `remote_cache`（`:core:data` 的 `RemoteWeatherDiskCache` 适配），
 *   分类映射 [WeatherCacheBucket.REPORT] → `WEATHER_REPORT`、[WeatherCacheBucket.LIFE] → `WEATHER_LIFE`、
 *   [WeatherCacheBucket.VEHICLE_LIMIT] → `VEHICLE_LIMIT`，免升库；
 * - 天气报告拆成两条记录成对写入（同一 `fetchedAtMillis`），冷启动内存为空时按磁盘快照的剩余寿命回填：
 *   ≤ 30 分钟直接当新鲜缓存返回；30 分钟 ~ 24 小时走 stale 秒开 + 后台刷新；> 24 小时忽略并走网络；
 * - 写盘 / 读盘 / 反序列化失败一律当没有磁盘缓存，不影响主流程。
 *
 * 其他约定：
 * - 并发合并：复用 AtomicFU 同步的刷新缓存，同一缓存键的并发请求只发起一次上游请求，后台刷新同 key 去重；
 * - 坐标 3 位小数取整：约 110 米网格，站台走动或 GPS 轻微漂移仍能命中缓存；
 * - `forceRefresh = true` 总是跳过缓存同步加载，失败返回 failure 但保留旧缓存，成功后重算新鲜期并更新磁盘快照；
 * - 逆地理名称（[getLocationName]）与城市目录仍为纯内存缓存，不落盘；
 * - 缓存键严格为 `weather:<prefix>:<lat3>:<lng3>`（纬度在前，与参考实现一致）。
 */
class CachedWeatherRepository(
    private val weatherApi: WeatherApi,
    private val clock: MonotonicClock = ProcessMonotonicClock,
    private val ttlMillis: Long = WEATHER_TTL_MILLIS,
    staleTtlMillis: Long = STALE_TTL_MILLIS,
    maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val diskCache: WeatherDiskCache = NoWeatherDiskCache,
    private val wallClock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    /** 旧缓存可返回的总寿命：24 小时（不小于新鲜期） */
    private val usableTtlMillis: Long = maxOf(staleTtlMillis, ttlMillis)

    private val stateLock = SynchronizedObject()

    /** 最近一次刷新失败的缓存键：stale 命中时据此把快照标记为 isOffline */
    private val refreshFailedKeys = HashSet<String>()

    /** 每个缓存键最多保留一个后台刷新监听（最近一次请求方），回调后即移除，避免持有界面闭包 */
    private val reportRefreshListeners = HashMap<String, (WeatherSnapshot<WeatherReport>) -> Unit>()
    private val vehicleRefreshListeners = HashMap<String, (WeatherSnapshot<CaiyunVehicleLimitResponse>) -> Unit>()

    private val reportCache = StaleWhileRevalidateCache<String, WeatherReport>(
        freshTtlMillis = ttlMillis,
        staleTtlMillis = usableTtlMillis,
        maxEntries = maxEntries,
        scope = scope,
        clock = clock,
        wallClock = wallClock,
        onRefreshed = { key, value ->
            notifyReportRefresh(key, WeatherSnapshot(value, wallClock(), isStale = false, isOffline = false))
        },
    )
    private val vehicleLimitCache = StaleWhileRevalidateCache<String, CaiyunVehicleLimitResponse>(
        freshTtlMillis = ttlMillis,
        staleTtlMillis = usableTtlMillis,
        maxEntries = maxEntries,
        scope = scope,
        clock = clock,
        wallClock = wallClock,
        onRefreshed = { key, value ->
            notifyVehicleRefresh(key, WeatherSnapshot(value, wallClock(), isStale = false, isOffline = false))
        },
    )
    private val locationNameCache = SingleFlightCache<String, ResolvedLocation>(
        ttlMillis = ttlMillis,
        maxEntries = maxEntries,
        clock = clock,
        scope = scope,
    )
    private val cityCatalogCache = SingleFlightCache<String, CityCatalog>(
        ttlMillis = CATALOG_TTL_MILLIS,
        maxEntries = 1,
        scope = scope,
        clock = clock,
    )

    /**
     * 天气报告（天气 + 生活指数）。
     *
     * @param forceRefresh true 时跳过缓存同步请求；失败返回 failure，旧缓存保留
     * @param onRefresh 命中 stale / 到期旧缓存时注册：后台静默刷新成功回调新鲜快照，
     *   刷新失败回调 `isStale = true, isOffline = true` 的旧缓存快照（在后台协程触发）
     */
    suspend fun getReport(
        longitude: Double,
        latitude: Double,
        forceRefresh: Boolean = false,
        onRefresh: ((WeatherSnapshot<WeatherReport>) -> Unit)? = null,
    ): Result<WeatherSnapshot<WeatherReport>> {
        val key = buildCoordKey(PREFIX_REPORT, longitude, latitude)
        val lifeKey = buildCoordKey(PREFIX_LIFE, longitude, latitude)
        return try {
            if (!forceRefresh) seedReportFromDisk(key, lifeKey)
            val staleHit = !forceRefresh && reportCache.getCached(key)?.isStale == true
            if (onRefresh != null) {
                synchronized(stateLock) {
                    if (staleHit) reportRefreshListeners[key] = onRefresh else reportRefreshListeners.remove(key)
                }
            }
            val cached = reportCache.get(key, forceRefresh = forceRefresh) {
                loadReport(key, lifeKey, longitude, latitude, notifyFailure = !forceRefresh)
            }
            if (!cached.isStale && onRefresh != null) {
                synchronized(stateLock) { reportRefreshListeners.remove(key) }
            }
            val offline = cached.isStale && isRefreshFailed(key)
            Result.success(
                WeatherSnapshot(
                    value = cached.value,
                    fetchedAtMillis = cached.fetchedAtMillis,
                    isStale = cached.isStale,
                    isOffline = offline,
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    /**
     * 车辆尾号限行（与天气报告同样的 SWR / 离线兜底语义，磁盘分类 [WeatherCacheBucket.VEHICLE_LIMIT]）。
     */
    suspend fun getVehicleLimit(
        longitude: Double,
        latitude: Double,
        forceRefresh: Boolean = false,
        onRefresh: ((WeatherSnapshot<CaiyunVehicleLimitResponse>) -> Unit)? = null,
    ): Result<WeatherSnapshot<CaiyunVehicleLimitResponse>> {
        val key = buildCoordKey(PREFIX_VEHICLE_LIMIT, longitude, latitude)
        return try {
            if (!forceRefresh) seedVehicleLimitFromDisk(key)
            val staleHit = !forceRefresh && vehicleLimitCache.getCached(key)?.isStale == true
            if (onRefresh != null) {
                synchronized(stateLock) {
                    if (staleHit) vehicleRefreshListeners[key] = onRefresh else vehicleRefreshListeners.remove(key)
                }
            }
            val cached = vehicleLimitCache.get(key, forceRefresh = forceRefresh) {
                loadVehicleLimit(key, longitude, latitude, notifyFailure = !forceRefresh)
            }
            if (!cached.isStale && onRefresh != null) {
                synchronized(stateLock) { vehicleRefreshListeners.remove(key) }
            }
            val offline = cached.isStale && isRefreshFailed(key)
            Result.success(
                WeatherSnapshot(
                    value = cached.value,
                    fetchedAtMillis = cached.fetchedAtMillis,
                    isStale = cached.isStale,
                    isOffline = offline,
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    /** 逆地理名称：纯内存 30 分钟 TTL + 并发合并（不落盘，城市级结果可随时重新获取）。 */
    suspend fun getLocationName(
        longitude: Double,
        latitude: Double,
        forceRefresh: Boolean = false,
    ): Result<ResolvedLocation> = try {
        val key = buildCoordKey(PREFIX_LOCATION_NAME, longitude, latitude)
        if (forceRefresh) locationNameCache.invalidate(key)
        Result.success(locationNameCache.get(key) { weatherApi.locationName(longitude, latitude) })
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }

    /** 随包离线城市目录：首次从 [WeatherApi.cities] 读取后缓存 24 小时；失败回退空目录。 */
    suspend fun getCityCatalog(): CityCatalog = try {
        cityCatalogCache.get(CATALOG_KEY) { CityCatalog(weatherApi.cities()) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        CityCatalog.EMPTY
    }

    /**
     * 清空全部内存缓存与后台刷新监听（不取消进行中的请求）；磁盘快照保留，
     * 下次请求会重新按剩余寿命回填，进程重启后仍可离线兜底。
     */
    fun clearAll() {
        reportCache.clear()
        vehicleLimitCache.clear()
        locationNameCache.clear()
        cityCatalogCache.clear()
        synchronized(stateLock) {
            refreshFailedKeys.clear()
            reportRefreshListeners.clear()
            vehicleRefreshListeners.clear()
        }
    }

    /** 当前各缓存中进行中的请求数量，便于测试与诊断。 */
    val inFlightCount: Int
        get() = reportCache.inFlightCount +
            vehicleLimitCache.inFlightCount +
            locationNameCache.inFlightCount +
            cityCatalogCache.inFlightCount

    // ---------- 天气报告：磁盘回填 / 加载 / 落盘 ----------

    private suspend fun seedReportFromDisk(reportKey: String, lifeKey: String) {
        // 内存已有可用（新鲜或未过 24 小时）条目时不重复读盘；getCached 会清理彻底过期的条目
        if (reportCache.getCached(reportKey) != null) return
        val weatherRecord = readDiskRecord(reportKey) ?: return
        val lifeRecord = readDiskRecord(lifeKey) ?: return
        // 报告与生活指数必须成对（同一抓取时刻），避免拼接出「新天气 + 旧指数」
        if (weatherRecord.fetchedAtMillis != lifeRecord.fetchedAtMillis) return
        val age = (wallClock() - weatherRecord.fetchedAtMillis).coerceAtLeast(0L)
        if (age >= usableTtlMillis) return
        val weather = decodePart<CaiyunWeatherResponse>(weatherRecord.payloadJson) ?: return
        val life = decodePart<CaiyunLifeIndexResponse>(lifeRecord.payloadJson) ?: return
        reportCache.put(
            key = reportKey,
            value = WeatherReport(weather, life),
            freshForMillis = (ttlMillis - age).coerceAtLeast(0L),
            usableForMillis = usableTtlMillis - age,
            fetchedAtMillis = weatherRecord.fetchedAtMillis,
        )
    }

    private suspend fun loadReport(
        key: String,
        lifeKey: String,
        longitude: Double,
        latitude: Double,
        notifyFailure: Boolean,
    ): WeatherReport = try {
        val report = weatherApi.report(longitude, latitude)
        persistReport(key, lifeKey, report)
        markRefreshFailed(key, false)
        report
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        markRefreshFailed(key, true)
        if (notifyFailure) notifyReportOffline(key)
        throw e
    }

    private suspend fun persistReport(key: String, lifeKey: String, report: WeatherReport) {
        val fetchedAt = wallClock()
        val weatherJson = encodePart(report.weather) ?: return
        val lifeJson = encodePart(report.lifeIndices) ?: return
        writeDisk(key, WeatherCacheBucket.REPORT, weatherJson, fetchedAt)
        writeDisk(lifeKey, WeatherCacheBucket.LIFE, lifeJson, fetchedAt)
    }

    // ---------- 车辆限行：磁盘回填 / 加载 / 落盘 ----------

    private suspend fun seedVehicleLimitFromDisk(key: String) {
        if (vehicleLimitCache.getCached(key) != null) return
        val record = readDiskRecord(key) ?: return
        val age = (wallClock() - record.fetchedAtMillis).coerceAtLeast(0L)
        if (age >= usableTtlMillis) return
        val payload = decodePart<CaiyunVehicleLimitResponse>(record.payloadJson) ?: return
        vehicleLimitCache.put(
            key = key,
            value = payload,
            freshForMillis = (ttlMillis - age).coerceAtLeast(0L),
            usableForMillis = usableTtlMillis - age,
            fetchedAtMillis = record.fetchedAtMillis,
        )
    }

    private suspend fun loadVehicleLimit(
        key: String,
        longitude: Double,
        latitude: Double,
        notifyFailure: Boolean,
    ): CaiyunVehicleLimitResponse = try {
        val payload = weatherApi.vehicleLimit(longitude, latitude)
        val fetchedAt = wallClock()
        encodePart(payload)?.let { writeDisk(key, WeatherCacheBucket.VEHICLE_LIMIT, it, fetchedAt) }
        markRefreshFailed(key, false)
        payload
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        markRefreshFailed(key, true)
        if (notifyFailure) notifyVehicleOffline(key)
        throw e
    }

    // ---------- 磁盘与监听辅助 ----------

    private suspend fun readDiskRecord(key: String): WeatherDiskRecord? = try {
        diskCache.read(key)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        null
    }

    private suspend fun writeDisk(
        key: String,
        bucket: WeatherCacheBucket,
        payloadJson: String,
        fetchedAtMillis: Long,
    ) {
        try {
            diskCache.write(key, bucket, payloadJson, fetchedAtMillis)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // 写盘失败不影响本次返回；下次刷新再重试
        }
    }

    private inline fun <reified T> decodePart(json: String): T? = try {
        WeatherJson.decodeFromString<T>(json)
    } catch (_: Throwable) {
        null
    }

    private inline fun <reified T> encodePart(value: T): String? = try {
        WeatherJson.encodeToString(value)
    } catch (_: Throwable) {
        null
    }

    private fun markRefreshFailed(key: String, failed: Boolean) {
        synchronized(stateLock) {
            if (failed) refreshFailedKeys.add(key) else refreshFailedKeys.remove(key)
        }
    }

    private fun isRefreshFailed(key: String): Boolean = synchronized(stateLock) { key in refreshFailedKeys }

    /** 后台静默刷新失败：仍有 24 小时内的旧缓存时，把离线快照回调给最近一次请求方 */
    private fun notifyReportOffline(key: String) {
        val stale = reportCache.getCached(key)?.takeIf { it.isStale } ?: return
        notifyReportRefresh(
            key,
            WeatherSnapshot(stale.value, stale.fetchedAtMillis, isStale = true, isOffline = true),
        )
    }

    private fun notifyVehicleOffline(key: String) {
        val stale = vehicleLimitCache.getCached(key)?.takeIf { it.isStale } ?: return
        notifyVehicleRefresh(
            key,
            WeatherSnapshot(stale.value, stale.fetchedAtMillis, isStale = true, isOffline = true),
        )
    }

    private fun notifyReportRefresh(key: String, snapshot: WeatherSnapshot<WeatherReport>) {
        val listener = synchronized(stateLock) { reportRefreshListeners.remove(key) } ?: return
        invokeListener(listener, snapshot)
    }

    private fun notifyVehicleRefresh(key: String, snapshot: WeatherSnapshot<CaiyunVehicleLimitResponse>) {
        val listener = synchronized(stateLock) { vehicleRefreshListeners.remove(key) } ?: return
        invokeListener(listener, snapshot)
    }

    private inline fun <T> invokeListener(listener: (T) -> Unit, value: T) {
        try {
            listener(value)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // 回调方自身异常不影响缓存状态与后台刷新收尾
        }
    }

    companion object {
        /** 天气、限行、逆地理名称的新鲜期：30 分钟 */
        const val WEATHER_TTL_MILLIS: Long = 30L * 60L * 1_000L

        /** 旧缓存可返回 / 离线兜底的总寿命：24 小时（30 分钟 ~ 24 小时为 stale-while-revalidate 窗口） */
        const val STALE_TTL_MILLIS: Long = 24L * 60L * 60L * 1_000L

        /** 离线城市目录缓存时长：24 小时 */
        const val CATALOG_TTL_MILLIS: Long = 24L * 60L * 60L * 1_000L

        const val DEFAULT_MAX_ENTRIES: Int = 64

        const val PREFIX_REPORT: String = "report"
        const val PREFIX_LIFE: String = "life"
        const val PREFIX_VEHICLE_LIMIT: String = "limit"
        const val PREFIX_LOCATION_NAME: String = "locname"
        private const val CATALOG_KEY = "weather:catalog"

        /**
         * 缓存键：`weather:<prefix>:<lat3>:<lng3>`。
         * 经纬度四舍五入到小数点后 3 位（约 110 米网格），防止 GPS 轻微漂移击穿缓存。
         */
        fun buildCoordKey(prefix: String, longitude: Double, latitude: Double): String {
            val lng3 = formatThreeDecimals(longitude)
            val lat3 = formatThreeDecimals(latitude)
            return "weather:$prefix:$lat3:$lng3"
        }

        private fun formatThreeDecimals(value: Double): String {
            val safe = if (value.isFinite()) value else 0.0
            val scaled = (safe * 1000.0).roundToInt()
            val sign = if (scaled < 0) "-" else ""
            val absValue = abs(scaled)
            val whole = absValue / 1000
            val fraction = (absValue % 1000).toString().padStart(3, '0')
            return "$sign$whole.$fraction"
        }
    }
}
