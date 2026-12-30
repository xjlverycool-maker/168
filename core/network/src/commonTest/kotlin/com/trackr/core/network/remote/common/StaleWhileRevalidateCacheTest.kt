package com.trackr.core.network.remote.common

import com.trackr.core.domain.platform.MonotonicClock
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
import kotlin.concurrent.atomics.plusAssign
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalAtomicApi::class)
class StaleWhileRevalidateCacheTest {

    private var now = 1_000L
    private var wallNow = 1_700_000_000_000L

    private fun newCache(
        freshMillis: Long = 1_000L,
        staleMillis: Long = 5_000L,
        maxEntries: Int = 64,
        cacheable: ((String) -> Boolean)? = null,
        onRefreshed: ((String, String) -> Unit)? = null
    ) = StaleWhileRevalidateCache<String, String>(
        freshTtlMillis = freshMillis,
        staleTtlMillis = staleMillis,
        maxEntries = maxEntries,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        clock = MonotonicClock { now },
        wallClock = { wallNow },
        cacheable = cacheable ?: { true },
        onRefreshed = onRefreshed
    )

    private suspend fun awaitCondition(condition: () -> Boolean) {
        withTimeout(2_000L) {
            while (!condition()) delay(5.milliseconds)
        }
    }

    @Test
    fun freshHit_returnsWithoutLoading_andExpiresAtFreshBoundary() = runBlocking {
        val calls = AtomicInt(0)
        val cache = newCache(freshMillis = 1_000L, staleMillis = 5_000L)
        val loader: suspend () -> String = { "v${calls.incrementAndFetch()}" }

        val first = cache.get("k", loader = loader)
        assertEquals("v1", first.value)
        assertFalse(first.isStale)
        assertEquals(wallNow, first.fetchedAtMillis)

        now += 999L
        val second = cache.get("k", loader = loader)
        assertEquals("v1", second.value)
        assertFalse(second.isStale)
        assertEquals(1, calls.load())

        // 恰好在新鲜期边界进入 stale：立即返回旧值并触发后台刷新
        val firstFetchedAt = wallNow
        now += 1L
        wallNow += 10_000L
        val third = cache.get("k", loader = loader)
        assertTrue(third.isStale)
        assertEquals("v1", third.value)
        assertEquals(firstFetchedAt, third.fetchedAtMillis)
        awaitCondition { calls.load() == 2 && cache.inFlightCount == 0 }

        val fourth = cache.get("k", loader = loader)
        assertEquals("v2", fourth.value)
        assertFalse(fourth.isStale)
        assertEquals(wallNow, fourth.fetchedAtMillis)
        assertEquals(2, calls.load())
    }

    @Test
    fun staleHit_returnsOldValueImmediately_andBackgroundRefreshesOnce() = runBlocking {
        val calls = AtomicInt(0)
        val refreshGate = CompletableDeferred<Unit>()
        val refreshed = CompletableDeferred<String>()
        val cache = newCache(
            freshMillis = 1_000L,
            staleMillis = 5_000L,
            onRefreshed = { _, value -> refreshed.complete(value) }
        )
        val loader: suspend () -> String = {
            val n = calls.incrementAndFetch()
            if (n > 1) refreshGate.await()
            "v$n"
        }

        assertEquals("v1", cache.get("k", loader = loader).value)
        now += 1_000L
        val startedAt = now

        val first = cache.get("k", loader = loader)
        assertTrue(first.isStale)
        assertEquals("v1", first.value)

        // 刷新还没完成时再次读取：仍然立即返回旧值，不等待后台请求、也不重复发起刷新
        awaitCondition { calls.load() == 2 }
        val second = cache.get("k", loader = loader)
        assertTrue(second.isStale)
        assertEquals("v1", second.value)
        assertEquals(2, calls.load())
        assertEquals(now - startedAt, 0L)

        refreshGate.complete(Unit)
        assertEquals("v2", withTimeout(2_000L) { refreshed.await() })
        awaitCondition { cache.inFlightCount == 0 }

        val fresh = cache.get("k", loader = loader)
        assertFalse(fresh.isStale)
        assertEquals("v2", fresh.value)
        assertEquals(2, calls.load())
    }

    @Test
    fun backgroundRefreshFailure_keepsStaleValue_untilUsableExpiry() = runBlocking {
        val calls = AtomicInt(0)
        val failFlag = AtomicInt(0)
        val cache = newCache(freshMillis = 1_000L, staleMillis = 5_000L)
        val loader: suspend () -> String = {
            val n = calls.incrementAndFetch()
            if (failFlag.load() == 1) throw IOException("boom")
            "v$n"
        }

        assertEquals("v1", cache.get("k", loader = loader).value)
        failFlag.store(1)
        now += 1_000L

        val first = cache.get("k", loader = loader)
        assertTrue(first.isStale)
        assertEquals("v1", first.value)
        awaitCondition { calls.load() == 2 && cache.inFlightCount == 0 }

        // 刷新失败后旧值仍在，下一次 stale 读取可以再试一次
        val second = cache.get("k", loader = loader)
        assertTrue(second.isStale)
        assertEquals("v1", second.value)
        awaitCondition { calls.load() == 3 && cache.inFlightCount == 0 }

        // 超出可返回旧值的总寿命后不再返回旧值；同步加载失败向上抛错
        now += 4_000L
        assertNull(cache.getCached("k"))
        assertFailsWith<IOException> { cache.get("k", loader = loader) }
        assertEquals(4, calls.load())
        assertNull(cache.getCached("k"))
    }

    @Test
    fun expiredEntry_loadsSynchronously() = runBlocking {
        val calls = AtomicInt(0)
        val cache = newCache(freshMillis = 1_000L, staleMillis = 5_000L)
        val loader: suspend () -> String = { "v${calls.incrementAndFetch()}" }

        assertEquals("v1", cache.get("k", loader = loader).value)
        now += 5_000L

        val refreshed = cache.get("k", loader = loader)
        assertFalse(refreshed.isStale)
        assertEquals("v2", refreshed.value)
        assertEquals(2, calls.load())
    }

    @Test
    fun forceRefresh_bypassesFreshCache_andThrowsOnFailureKeepingOldValue() = runBlocking {
        val calls = AtomicInt(0)
        val failFlag = AtomicInt(0)
        val cache = newCache(freshMillis = 10_000L, staleMillis = 20_000L)
        val loader: suspend () -> String = {
            val n = calls.incrementAndFetch()
            if (failFlag.load() == 1) throw IOException("boom")
            "v$n"
        }

        assertEquals("v1", cache.get("k", loader = loader).value)

        // 新鲜期内强制刷新失败：抛错，旧值原样保留
        failFlag.store(1)
        assertFailsWith<IOException> { cache.get("k", forceRefresh = true, loader = loader) }
        assertEquals(2, calls.load())
        val kept = cache.get("k", loader = loader)
        assertFalse(kept.isStale)
        assertEquals("v1", kept.value)

        // stale 期内强制刷新失败：同样抛错，不清除旧值（用 getCached 验证，不触发后台刷新）
        now += 10_000L
        assertFailsWith<IOException> { cache.get("k", forceRefresh = true, loader = loader) }
        assertEquals(3, calls.load())
        val stillStale = assertNotNull(cache.getCached("k"))
        assertTrue(stillStale.isStale)
        assertEquals("v1", stillStale.value)

        // 恢复后强制刷新拿到新值
        failFlag.store(0)
        val fresh = cache.get("k", forceRefresh = true, loader = loader)
        assertFalse(fresh.isStale)
        assertEquals("v4", fresh.value)
        assertEquals(4, calls.load())
    }

    @Test
    fun concurrentColdCallsWithSameKey_loadOnce() = runBlocking {
        val calls = AtomicInt(0)
        val gate = CompletableDeferred<Unit>()
        val cache = newCache()

        val first = async(Dispatchers.Default) {
            cache.get("k") { calls += 1; gate.await(); "v" }.value
        }
        awaitCondition { calls.load() == 1 && cache.inFlightCount == 1 }
        val second = async(Dispatchers.Default) {
            cache.get("k") { calls += 1; gate.await(); "v2" }.value
        }
        delay(50.milliseconds)
        gate.complete(Unit)

        assertEquals("v", first.await())
        assertEquals("v", second.await())
        assertEquals(1, calls.load())
        assertEquals("v", cache.getCached("k")?.value)
    }

    @Test
    fun cancellingAllWaiters_cancelsForegroundLoaderAndNextCallReloads() = runBlocking {
        val cache = newCache()
        val started = CompletableDeferred<Unit>()
        val loaderCancelled = CompletableDeferred<Unit>()

        val waiter = async(Dispatchers.Default) {
            cache.get("k") {
                started.complete(Unit)
                try {
                    CompletableDeferred<Unit>().await()
                    "never"
                } catch (e: Throwable) {
                    loaderCancelled.complete(Unit)
                    throw e
                }
            }
        }
        started.await()
        waiter.cancelAndJoin()
        withTimeout(2_000L) { loaderCancelled.await() }
        assertEquals(0, cache.inFlightCount)

        assertEquals("fresh", cache.get("k") { "fresh" }.value)
    }

    @Test
    fun put_seedsFromDiskWithRemainingFreshnessAndWallClock() = runBlocking {
        val calls = AtomicInt(0)
        val cache = newCache(freshMillis = 1_000L, staleMillis = 5_000L)
        val loader: suspend () -> String = { "net${calls.incrementAndFetch()}" }

        cache.put("k", "disk", freshForMillis = 400L, usableForMillis = 4_000L, fetchedAtMillis = 111_000L)

        val fresh = cache.get("k", loader = loader)
        assertFalse(fresh.isStale)
        assertEquals("disk", fresh.value)
        assertEquals(111_000L, fresh.fetchedAtMillis)
        assertEquals(0, calls.load())
        assertEquals(111_000L, cache.getCached("k")?.fetchedAtMillis)

        now += 400L
        val stale = cache.get("k", loader = loader)
        assertTrue(stale.isStale)
        assertEquals("disk", stale.value)
        assertEquals(111_000L, stale.fetchedAtMillis)
        awaitCondition { calls.load() == 1 && cache.inFlightCount == 0 }

        // freshFor = 0 的磁盘种子：立即可用但已 stale，读取时立即触发刷新
        cache.put("k2", "disk2", freshForMillis = 0L, usableForMillis = 1_000L, fetchedAtMillis = 222_000L)
        val immediatelyStale = cache.get("k2", loader = loader)
        assertTrue(immediatelyStale.isStale)
        assertEquals("disk2", immediatelyStale.value)
        assertEquals(222_000L, immediatelyStale.fetchedAtMillis)
        awaitCondition { calls.load() == 2 && cache.inFlightCount == 0 }

        // usableFor <= 0 不写入
        cache.put("k3", "disk3", freshForMillis = 0L, usableForMillis = 0L, fetchedAtMillis = 333_000L)
        assertNull(cache.getCached("k3"))
    }

    @Test
    fun zeroTtl_onlyDeduplicatesWithoutCaching() = runBlocking {
        val calls = AtomicInt(0)
        val cache = newCache(freshMillis = 0L, staleMillis = 0L)
        cache.get("k") { "v${calls.incrementAndFetch()}" }
        cache.get("k") { "v${calls.incrementAndFetch()}" }
        assertEquals(2, calls.load())
        assertNull(cache.getCached("k"))

        cache.put("k", "ignored")
        assertNull(cache.getCached("k"))
    }

    @Test
    fun cacheIsBoundedByMaxEntries_andInvalidateRemovesEntry() = runBlocking {
        val cache = newCache(maxEntries = 2)
        cache.get("a") { "A" }
        cache.get("b") { "B" }
        cache.get("c") { "C" }
        assertNull(cache.getCached("a"))
        assertEquals("B", cache.getCached("b")?.value)
        assertEquals("C", cache.getCached("c")?.value)

        cache.invalidate("b")
        assertNull(cache.getCached("b"))
        assertEquals("C", cache.getCached("c")?.value)
    }

    @Test
    fun getCached_doesNotLoadAndDropsFullyExpiredEntry() = runBlocking {
        val calls = AtomicInt(0)
        val cache = newCache(freshMillis = 1_000L, staleMillis = 5_000L)
        cache.get("k") { "v${calls.incrementAndFetch()}" }

        now += 1_000L
        val stale = assertNotNull(cache.getCached("k"))
        assertTrue(stale.isStale)
        assertEquals("v1", stale.value)
        assertEquals(1, calls.load())

        now += 4_000L
        assertNull(cache.getCached("k"))
        assertNull(cache.getCached("k"))
        assertEquals(1, calls.load())
    }

    @Test
    fun uncacheableResult_isNotStored_andKeepsExistingStaleValue() = runBlocking {
        val calls = AtomicInt(0)
        val refreshedValues = AtomicInt(0)
        val cache = newCache(
            freshMillis = 1_000L,
            staleMillis = 5_000L,
            cacheable = { it.isNotEmpty() },
            onRefreshed = { _, _ -> refreshedValues += 1 }
        )
        val loader: suspend () -> String = {
            val n = calls.incrementAndFetch()
            if (n == 1) "v1" else ""
        }

        assertEquals("v1", cache.get("k", loader = loader).value)
        assertEquals(0, refreshedValues.load()) // 前台加载不走 onRefreshed

        // stale 刷新返回空串（不可缓存）：不写入、不回调，旧值继续保留
        now += 1_000L
        val stale = cache.get("k", loader = loader)
        assertTrue(stale.isStale)
        assertEquals("v1", stale.value)
        awaitCondition { calls.load() == 2 && cache.inFlightCount == 0 }
        assertEquals(0, refreshedValues.load())
        val kept = assertNotNull(cache.getCached("k"))
        assertTrue(kept.isStale)
        assertEquals("v1", kept.value)

        // 冷启动拿到不可缓存结果：不写入缓存，下次仍会重新加载
        val cold = cache.get("cold") { calls += 1; "" }
        assertEquals("", cold.value)
        assertNull(cache.getCached("cold"))
        val coldAgain = cache.get("cold") { calls += 1; "" }
        assertEquals("", coldAgain.value)
        assertEquals(4, calls.load())
    }

    @Test
    fun init_rejectsInvalidArguments() {
        assertFailsWith<IllegalArgumentException> { newCache(freshMillis = 2_000L, staleMillis = 1_000L) }
        assertFailsWith<IllegalArgumentException> { newCache(freshMillis = -1L, staleMillis = 1_000L) }
        assertFailsWith<IllegalArgumentException> { newCache(maxEntries = 0) }
    }
}
