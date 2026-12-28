package com.trackr.core.network.remote.common

import com.trackr.core.domain.platform.MonotonicClock
import com.trackr.core.domain.platform.ProcessMonotonicClock
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlin.time.Clock

/**
 * 一条缓存读取结果。
 *
 * @property value 数据
 * @property isStale 是否来自「已过新鲜期、但仍可用」的旧值（为 true 时说明后台正在刷新或刷新失败）
 * @property fetchedAtMillis 这份数据写入缓存时的墙钟时间（供界面展示「更新于…」）
 */
data class CacheValue<V : Any>(
    val value: V,
    val isStale: Boolean,
    val fetchedAtMillis: Long
)

/**
 * 三态缓存（Fresh / Stale / Expired）+ 同 key 单飞 + 后台刷新（stale-while-revalidate）。
 *
 * 与 [SingleFlightCache] 的分工：后者只有「新鲜 / 过期」两态、失败即抛错，继续服务实时数据（线路详情 2 秒缓存等）；
 * 本类用于静态 / 半静态数据（城市列表、全城线路等），在旧值仍可用时先返回旧值、后台刷新，网络失败不打断页面。
 *
 * 三态（按距上次写入的时长）：
 * - `age < freshTtlMillis`：新鲜，直接返回，不触发请求；
 * - `freshTtlMillis <= age < staleTtlMillis`：过期但可用，立即返回 `isStale = true` 的旧值，
 *   同时在 [scope] 后台刷新（同 key 只飞一个；刷新失败静默，旧值保留到 `staleTtlMillis` 为止）；
 * - `age >= staleTtlMillis`：彻底过期，同步等待 [get] 的 loader；失败向上抛错（旧条目留在缓存里不清除）。
 *
 * 约定：
 * - [staleTtlMillis] 是「可返回旧值的总寿命」（包含新鲜期），必须 >= [freshTtlMillis]；
 *   为 0 时退化为 [SingleFlightCache] 的纯去重模式（不缓存）。
 * - 内存里用注入的单调时钟 [clock] 计算新鲜度；对外暴露的 `fetchedAtMillis` 用墙钟 [wallClock]。
 *   磁盘种子（跨进程）请用 [put] 传入剩余新鲜时长与原始墙钟时间。
 * - 手动刷新（`forceRefresh = true`）总是同步等 loader，失败直接抛错，方便界面提示「刷新失败」；旧值保留。
 * - 只缓存成功结果；后台刷新失败不写缓存、不回调 [onRefreshed]。
 * - loader 返回「不值得缓存」的结果（[cacheable] 为 false，例如空列表）时不写入缓存，也不回调 [onRefreshed]；
 *   已有的旧值保持不变。
 */
class StaleWhileRevalidateCache<K : Any, V : Any>(
    private val freshTtlMillis: Long,
    private val staleTtlMillis: Long,
    private val maxEntries: Int = 64,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val clock: MonotonicClock = ProcessMonotonicClock,
    private val wallClock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val cacheable: (V) -> Boolean = { true },
    private val onRefreshed: ((K, V) -> Unit)? = null
) {

    init {
        require(freshTtlMillis >= 0) { "freshTtlMillis 不能为负：$freshTtlMillis" }
        require(staleTtlMillis >= freshTtlMillis) { "staleTtlMillis($staleTtlMillis) 必须 >= freshTtlMillis($freshTtlMillis)" }
        require(maxEntries > 0) { "maxEntries 必须大于 0：$maxEntries" }
    }

    private class Flight<V>(val deferred: Deferred<V>) {
        /** 当前前台等待者数量，受 [lock] 保护 */
        var waiters: Int = 0
    }

    private class Entry<V>(
        val value: V,
        /** 单调时钟下的新鲜截止时刻（含） */
        val freshUntilMillis: Long,
        /** 单调时钟下可返回旧值的总截止时刻（含） */
        val usableUntilMillis: Long,
        /** 写入时的墙钟时间，展示用 */
        val fetchedAtWallMillis: Long
    )

    private val lock = SynchronizedObject()

    /** 前台同步加载中的请求（带等待者计数，全部取消时撤销），受 [lock] 保护 */
    private val inFlight = HashMap<K, Flight<V>>()

    /** 正在后台刷新的 key，受 [lock] 保护（后台刷新不因没有等待者而取消） */
    private val refreshing = HashSet<K>()

    /** 插入顺序 = 最近使用顺序（最旧的在前），受 [lock] 保护 */
    private val cache = LinkedHashMap<K, Entry<V>>()

    /** 非 0 才缓存；为 0 时只做并发去重 */
    private val cachingEnabled: Boolean = staleTtlMillis > 0

    /**
     * 读缓存：新鲜直接返回；过期但可用则立即返回旧值并触发后台刷新；彻底过期或无缓存时同步等待 [loader]。
     *
     * @param forceRefresh true 时跳过缓存直接同步加载（手动刷新），失败抛错且不清除旧条目
     */
    suspend fun get(key: K, forceRefresh: Boolean = false, loader: suspend () -> V): CacheValue<V> {
        var immediate: CacheValue<V>? = null
        var startBackground = false
        var flight: Flight<V>? = null

        synchronized(lock) {
            val now = clock.elapsedMillis()
            val entry = cache[key]
            if (!forceRefresh && entry != null) {
                if (now < entry.freshUntilMillis) {
                    touchLocked(key, entry)
                    immediate = CacheValue(entry.value, isStale = false, fetchedAtMillis = entry.fetchedAtWallMillis)
                } else if (now < entry.usableUntilMillis) {
                    val stale = CacheValue(entry.value, isStale = true, fetchedAtMillis = entry.fetchedAtWallMillis)
                    immediate = stale
                    if (cachingEnabled && refreshing.add(key)) {
                        startBackground = true
                    }
                }
            }
            if (immediate == null) {
                flight = joinOrCreateFlightLocked(key, loader)
            }
        }

        if (startBackground) {
            launchBackgroundRefresh(key, loader)
        }
        immediate?.let { return it }

        val target = flight ?: error("既没有命中缓存也没有可等待的请求")
        target.deferred.start()
        try {
            val value = target.deferred.await()
            val fetchedAt = synchronized(lock) { cache[key]?.fetchedAtWallMillis } ?: wallClock()
            return CacheValue(value, isStale = false, fetchedAtMillis = fetchedAt)
        } finally {
            synchronized(lock) {
                target.waiters--
                if (target.waiters <= 0 && !target.deferred.isCompleted) {
                    if (inFlight[key] === target) inFlight.remove(key)
                    target.deferred.cancel()
                }
            }
        }
    }

    /**
     * 只读缓存（含过期但仍可用的旧值），不触发请求。
     * @return 无缓存或已超出可返回寿命时返回 null
     */
    fun getCached(key: K): CacheValue<V>? = synchronized(lock) {
        val entry = cache[key] ?: return null
        val now = clock.elapsedMillis()
        when {
            now < entry.freshUntilMillis -> {
                touchLocked(key, entry)
                CacheValue(entry.value, isStale = false, fetchedAtMillis = entry.fetchedAtWallMillis)
            }
            now < entry.usableUntilMillis -> {
                touchLocked(key, entry)
                CacheValue(entry.value, isStale = true, fetchedAtMillis = entry.fetchedAtWallMillis)
            }
            else -> {
                cache.remove(key)
                null
            }
        }
    }

    /**
     * 直接写入一条缓存。磁盘种子用：传入剩余新鲜时长、剩余可用总时长与原始墙钟时间。
     *
     * @param freshForMillis 从此刻起还能保持新鲜多久（0 表示立即可 stale；负数按 0 处理）
     * @param usableForMillis 从此刻起旧值还能返回多久（必须 >= freshForMillis，否则按 freshForMillis 处理；<= 0 不写）
     * @param fetchedAtMillis 这份数据的原始抓取墙钟时间（默认此刻）
     */
    fun put(
        key: K,
        value: V,
        freshForMillis: Long = freshTtlMillis,
        usableForMillis: Long = staleTtlMillis,
        fetchedAtMillis: Long = wallClock()
    ) {
        if (!cachingEnabled) return
        val freshFor = freshForMillis.coerceAtLeast(0L)
        val usableFor = maxOf(usableForMillis, freshFor)
        if (usableFor <= 0L) return
        synchronized(lock) {
            val now = clock.elapsedMillis()
            putLocked(
                key,
                Entry(
                    value = value,
                    freshUntilMillis = now + freshFor,
                    usableUntilMillis = now + usableFor,
                    fetchedAtWallMillis = fetchedAtMillis
                )
            )
        }
    }

    /** 移除指定 key 的缓存（不影响正在进行的请求） */
    fun invalidate(key: K) {
        synchronized(lock) { cache.remove(key) }
    }

    /** 清空缓存（不影响正在进行的请求） */
    fun clear() {
        synchronized(lock) { cache.clear() }
    }

    /** 正在进行的请求数（前台加载 + 后台刷新，测试用） */
    val inFlightCount: Int
        get() = synchronized(lock) { inFlight.size + refreshing.size }

    /** 在持锁状态下加入已有前台请求，或新建一个（LAZY，由调用方在锁外 start） */
    private fun joinOrCreateFlightLocked(key: K, loader: suspend () -> V): Flight<V> {
        val existing = inFlight[key]
        val target = if (existing != null) {
            existing
        } else {
            val deferred = scope.async(start = CoroutineStart.LAZY) {
                val value = loader()
                storeLoaded(key, value)
                value
            }
            val created = Flight(deferred)
            inFlight[key] = created
            deferred.invokeOnCompletion {
                synchronized(lock) {
                    if (inFlight[key] === created) inFlight.remove(key)
                }
            }
            created
        }
        target.waiters++
        return target
    }

    /** 锁外启动后台刷新：同 key 已在刷新集合中时不会再进来 */
    private fun launchBackgroundRefresh(key: K, loader: suspend () -> V) {
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val value = loader()
                if (storeLoaded(key, value)) {
                    onRefreshed?.invoke(key, value)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // 后台刷新失败静默：旧值保留到 usableUntil
            } finally {
                synchronized(lock) { refreshing.remove(key) }
            }
        }
        job.invokeOnCompletion {
            synchronized(lock) { refreshing.remove(key) }
        }
        job.start()
    }

    /** 写入刚加载成功的值；值为空 / 不可缓存时不写，返回 false */
    private fun storeLoaded(key: K, value: V): Boolean {
        if (!cachingEnabled || !cacheable(value)) return false
        val now = clock.elapsedMillis()
        val wall = wallClock()
        synchronized(lock) {
            putLocked(
                key,
                Entry(
                    value = value,
                    freshUntilMillis = now + freshTtlMillis,
                    usableUntilMillis = now + staleTtlMillis,
                    fetchedAtWallMillis = wall
                )
            )
        }
        return true
    }

    private fun putLocked(key: K, entry: Entry<V>) {
        cache.remove(key)
        cache[key] = entry
        while (cache.size > maxEntries) {
            val eldest = cache.keys.iterator().next()
            cache.remove(eldest)
        }
    }

    private fun touchLocked(key: K, entry: Entry<V>) {
        cache.remove(key)
        cache[key] = entry
    }
}
