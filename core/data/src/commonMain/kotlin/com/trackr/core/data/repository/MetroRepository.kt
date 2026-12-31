package com.trackr.core.data.repository

import com.trackr.core.model.MetroCity
import com.trackr.core.model.MetroNetwork
import com.trackr.core.model.attachLegacyCityCodes
import com.trackr.core.model.withStationHints
import com.trackr.core.network.metro.MetroApiClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 地铁线网仓库：高德地铁城市目录 + 各城市的线网站点数据（地铁页补充接口只作城市码与站点提示补充）。 */
interface MetroRepository {
    suspend fun getCities(forceRefresh: Boolean = false): Result<List<MetroCity>>
    suspend fun getNetwork(city: MetroCity, forceRefresh: Boolean = false): Result<MetroNetwork>
}

/**
 * 高德地铁线网仓库。
 * - 城市目录：高德 `citylist.json`，再叠加地铁页城市表 `MetroCitys.json` 的 `citycode`（旧城市码入口兼容）。
 * - 城市线网：高德 `{adcode}_drw_{spell}.json`，有 `legacyCityCode` 时并发拉 `GetStationServlet` 站点提示并覆盖真实坐标。
 * - 城市目录与每城线网只在内存缓存；提示接口失败（或城市没有 citycode）只少提示，不阻断线网加载。
 */
class DefaultMetroRepository(
    private val api: MetroApiClient
) : MetroRepository {
    private val mutex = Mutex()
    private var cityCache: List<MetroCity>? = null
    private val networkCache = mutableMapOf<String, MetroNetwork>()

    override suspend fun getCities(forceRefresh: Boolean): Result<List<MetroCity>> = resultOf {
        mutex.withLock {
            if (forceRefresh || cityCache == null) {
                val cities = api.fetchCities()
                val legacy = optional({ api.fetchLegacyCities() }, emptyList())
                cityCache = cities.attachLegacyCityCodes(legacy)
            }
            cityCache.orEmpty()
        }
    }

    override suspend fun getNetwork(city: MetroCity, forceRefresh: Boolean): Result<MetroNetwork> = resultOf {
        mutex.withLock {
            val key = city.cityCode.ifBlank { city.adcode }
            val cached = networkCache[key]
            if (!forceRefresh && cached != null) return@withLock cached
            val legacyCode = city.legacyCityCode.trim()
            val network = if (legacyCode.isEmpty()) {
                api.fetchNetwork(city, city.spell)
            } else {
                coroutineScope {
                    val hints = async { optional({ api.fetchStationHints(legacyCode) }, emptyMap()) }
                    api.fetchNetwork(city, city.spell).withStationHints(hints.await())
                }
            }
            networkCache[key] = network
            network
        }
    }

    /** 可选补充请求：失败只用兜底值，不拖垮主流程；协程取消照常抛出。 */
    private suspend fun <T> optional(block: suspend () -> T, fallback: T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        fallback
    }

    private suspend inline fun <T> resultOf(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}
