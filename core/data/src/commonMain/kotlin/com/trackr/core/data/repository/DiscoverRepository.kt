package com.trackr.core.data.repository

import com.trackr.core.domain.discovery.DiscoveryFeedGateway
import com.trackr.core.domain.platform.MonotonicClock
import com.trackr.core.domain.platform.ProcessMonotonicClock
import com.trackr.core.model.DiscoverFeed
import com.trackr.core.model.DiscoverWeather
import com.trackr.core.network.discover.DiscoverApi
import com.trackr.core.network.remote.common.SingleFlightCache
import kotlinx.coroutines.CancellationException

interface DiscoverRepository : DiscoveryFeedGateway {
    override suspend fun getFeed(cityId: String, cityName: String, forceRefresh: Boolean): Result<DiscoverFeed>
}

/**
 * 发现页双层缓存：
 * - 发现流缓存 10 分钟（[DISCOVER_CACHE_TTL_MILLIS]），同一缓存键的并发请求由 AtomicFU 同步的
 *   [SingleFlightCache] 合并；手动刷新（forceRefresh）只失效发现流，不清天气兜底。
 * - 天气独立缓存 30 分钟（[DISCOVER_WEATHER_CACHE_TTL_MILLIS]）：用户第 12 分钟下拉刷新时，即使接口
 *   这次没有下发 `weather`，也能用未过期的天气缓存把天气卡片补回来；接口带了新天气则顺带续期。
 * - 缓存键严格包含「数据源标识 + 城市 ID + 城市名」：切换规则或城市都不会串台。
 * - 失败不缓存，下一次可重试。
 */
class DefaultDiscoverRepository(
    private val api: DiscoverApi,
    clock: MonotonicClock = ProcessMonotonicClock,
    private val ttlMillis: Long = DISCOVER_CACHE_TTL_MILLIS,
    private val weatherTtlMillis: Long = DISCOVER_WEATHER_CACHE_TTL_MILLIS,
    private val sourceKey: () -> String = { DEFAULT_SOURCE_KEY },
) : DiscoverRepository {

    private val feedCache = SingleFlightCache<String, DiscoverFeed>(
        ttlMillis = ttlMillis,
        maxEntries = 32,
        clock = clock,
    )

    private val weatherCache = SingleFlightCache<String, DiscoverWeather>(
        ttlMillis = weatherTtlMillis,
        maxEntries = 32,
        clock = clock,
    )

    override suspend fun getFeed(cityId: String, cityName: String, forceRefresh: Boolean): Result<DiscoverFeed> {
        val id = cityId.trim()
        val name = cityName.trim()
        val key = cacheKey(sourceKey(), id, name)
        return try {
            // 失效必须用同一个 key，否则手动刷新会命中旧缓存
            if (forceRefresh) feedCache.invalidate(key)
            Result.success(feedCache.get(key) {
                val fetched = api.getFeed(id, name)
                if (fetched.hasWeather) {
                    weatherCache.put(key, fetched.weather)
                    fetched
                } else {
                    val cachedWeather = weatherCache.getCached(key)
                    if (cachedWeather != null) fetched.copy(weather = cachedWeather) else fetched
                }
            })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    companion object {
        /** 发现流（热点 / 资讯 / 演出 / 机票 / 招聘 / 段子）缓存 10 分钟 */
        const val DISCOVER_CACHE_TTL_MILLIS: Long = 600_000L
        /** 天气模块缓存 30 分钟，刷新发现流时用于兜底 */
        const val DISCOVER_WEATHER_CACHE_TTL_MILLIS: Long = 1_800_000L
        const val DEFAULT_SOURCE_KEY: String = "local"

        fun cacheKey(sourceId: String, cityId: String, cityName: String): String =
            "discovery:${sourceId.trim()}:${cityId.trim()}:${cityName.trim()}"
    }
}
