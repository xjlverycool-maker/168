package com.trackr.core.data.city

import com.trackr.core.data.local.RemoteCacheCategory
import com.trackr.core.data.local.RemoteCacheRecord
import com.trackr.core.data.local.RemoteCacheStat
import com.trackr.core.data.local.RemoteCacheStore
import com.trackr.core.data.repository.CacheFreshness
import com.trackr.core.domain.platform.MonotonicClock
import com.trackr.core.model.CityBaseline
import com.trackr.core.model.CityDataEntry
import com.trackr.core.model.CityDataSnapshotCodec
import com.trackr.core.model.CityDataSourceInfo
import com.trackr.core.model.CitySyncResult
import com.trackr.core.model.CitySyncTrigger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 城市数据仓库纳入 SWR 体系后的行为：
 * - 同步成功把远端目录镜像到 `remote_cache`（CITY_LIST）与内存 SWR，并把新鲜度标成「非缓存」；
 * - 冷启动从快照恢复时标成缓存并带快照抓取时间，不重复联网；
 * - 快照损坏 / 丢失时用离线目录（7 天内）兜底，过期才退回内置基线；
 * - 开启自动更新且目录超过 24 小时新鲜期时，先返回旧目录再后台经同一套同步流程刷新（成功切新目录 / 未变化标新鲜 /
 *   失败静默保留旧目录与旧新鲜度）；手动锁定版本与内置基线不自动联网。
 */
class CityRepositorySwrTest {

    private class FakeCacheStore : RemoteCacheStore {
        val records = LinkedHashMap<String, RemoteCacheRecord>()
        val categories = LinkedHashMap<String, RemoteCacheCategory>()

        override suspend fun read(key: String): RemoteCacheRecord? = records[key]

        override suspend fun write(key: String, category: RemoteCacheCategory, payloadJson: String, fetchedAtMillis: Long) {
            records[key] = RemoteCacheRecord(payloadJson, fetchedAtMillis)
            categories[key] = category
        }

        override suspend fun delete(key: String) {
            records.remove(key)
            categories.remove(key)
        }

        override suspend fun clearCategory(category: RemoteCacheCategory) {
            categories.filterValues { it == category }.keys.toList().forEach {
                categories.remove(it)
                records.remove(it)
            }
        }

        override suspend fun stats(): List<RemoteCacheStat> = emptyList()
    }

    private class Fixture {
        val dir: File = Files.createTempDirectory("trackr-city-swr").toFile()
        val meta = InMemoryCityDataMetaStore()
        val files = CitySnapshotFileStore(dir.absolutePath, ioDispatcher = Dispatchers.IO)
        val settingsStore = InMemoryCityUpdateSettingsStore()
        val cacheStore = FakeCacheStore()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        var now = 1_000_000L
        var calls = 0
        var handler: suspend () -> CityFetchResult = { CityFetchResult.NotConfigured }

        val remote = object : CityRemoteDataSource {
            override fun sourceInfo(): CityDataSourceInfo =
                CityDataSourceInfo(configured = true, title = "测试远端", detail = "模拟源")

            override suspend fun fetchCities(): CityFetchResult {
                calls++
                return handler()
            }
        }

        fun repo(): DefaultCityRepository = DefaultCityRepository(
            metaStore = meta,
            snapshotStore = files,
            settingsStore = settingsStore,
            remote = remote,
            scheduler = object : CitySyncScheduler {
                override fun apply(autoSyncEnabled: Boolean, intervalMinutes: Int) = Unit
            },
            clock = { now },
            remoteCacheStore = cacheStore,
            swrScope = scope,
            monotonicClock = MonotonicClock { now }
        )

        fun close() {
            scope.cancel()
            dir.deleteRecursively()
        }
    }

    private fun entry(id: String, name: String = "城市$id") = CityDataEntry(
        cityId = id,
        cityName = name,
        pinyin = "Chengshi",
        supportSubway = false,
        isHot = false,
        cityCode = null,
        province = "测试省",
        parentCity = null,
        logoUrl = null,
        latitude = 30.0,
        longitude = 120.0
    )

    private fun success(data: List<CityDataEntry>) = CityFetchResult.Success(entries = data, sourceLabel = "模拟源")

    private suspend fun awaitCondition(condition: () -> Boolean) {
        withTimeout(3_000L) {
            while (!condition()) delay(5.milliseconds)
        }
    }

    private fun storedCatalog(f: Fixture): List<CityDataEntry> {
        val record = f.cacheStore.records[DefaultCityRepository.CATALOG_CACHE_KEY]
            ?: error("remote_cache 里没有城市目录")
        return CityDataSnapshotCodec.decode(record.payloadJson)
    }

    private val key = DefaultCityRepository.CATALOG_CACHE_KEY

    @Test
    fun syncSuccess_mirrorsCatalogToDiskCacheAndMarksFresh() = runBlocking {
        val f = Fixture()
        try {
            val data = listOf(entry("s1", "甲市"), entry("s2", "乙市"))
            f.handler = { success(data) }
            val repo = f.repo()
            repo.ensureLoaded()
            // 内置基线：fromCache = true、时间戳 0（界面不显示「更新于…」）
            assertEquals(CacheFreshness(fromCache = true, fetchedAtMillis = 0L), repo.cacheFreshness.value)

            val attempt = repo.syncNow()
            assertEquals(CitySyncResult.SUCCESS, attempt.result)
            assertEquals(CacheFreshness(fromCache = false, fetchedAtMillis = f.now), repo.cacheFreshness.value)

            val record = f.cacheStore.records[key]!!
            assertEquals(RemoteCacheCategory.CITY_LIST, f.cacheStore.categories[key])
            assertEquals(f.now, record.fetchedAtMillis)
            assertEquals(data, CityDataSnapshotCodec.decode(record.payloadJson))
        } finally {
            f.close()
        }
    }

    @Test
    fun coldStart_restoresSnapshot_asCacheFreshness_withoutRefetch() = runBlocking {
        val f = Fixture()
        try {
            val data = listOf(entry("c1", "旧市"))
            f.handler = { success(data) }
            val repo = f.repo()
            repo.ensureLoaded()
            repo.syncNow()
            val createdAt = repo.activeVersion.value.snapshot!!.createdAtMillis
            val callsAfterSync = f.calls

            f.now += 60_000L
            val restarted = f.repo()
            restarted.ensureLoaded()
            assertEquals(data.map { it.cityId }, restarted.activeCities.value.map { it.cityId })
            assertEquals(CacheFreshness(fromCache = true, fetchedAtMillis = createdAt), restarted.cacheFreshness.value)
            assertEquals(callsAfterSync, f.calls)
        } finally {
            f.close()
        }
    }

    @Test
    fun syncFailure_keepsPreviousFreshnessAndDiskCache() = runBlocking {
        val f = Fixture()
        try {
            f.handler = { success(listOf(entry("s1", "甲市"))) }
            val repo = f.repo()
            repo.syncNow()
            val freshAt = f.now
            val recordBefore = f.cacheStore.records[key]

            f.now += 120_000L
            f.handler = { CityFetchResult.Failure("远端不可用") }
            val failed = repo.syncNow()
            assertEquals(CitySyncResult.FAILED, failed.result)
            // 失败不把旧目录标成新鲜，也不动磁盘缓存
            assertEquals(CacheFreshness(fromCache = false, fetchedAtMillis = freshAt), repo.cacheFreshness.value)
            assertEquals(recordBefore, f.cacheStore.records[key])
        } finally {
            f.close()
        }
    }

    @Test
    fun unchangedRemote_marksFreshAtFinish_withoutNewSnapshot() = runBlocking {
        val f = Fixture()
        try {
            f.handler = { success(listOf(entry("u1", "不变市"))) }
            val repo = f.repo()
            repo.syncNow()
            f.now += 60_000L

            val second = repo.syncNow()
            assertEquals(CitySyncResult.UNCHANGED, second.result)
            assertEquals(CacheFreshness(fromCache = false, fetchedAtMillis = f.now), repo.cacheFreshness.value)
            assertEquals(1, repo.snapshots.value.size)
            assertEquals(f.now, f.cacheStore.records[key]!!.fetchedAtMillis)
        } finally {
            f.close()
        }
    }

    @Test
    fun corruptSnapshot_fallsBackToOfflineCatalog_fromRemoteCache() = runBlocking {
        val f = Fixture()
        try {
            val data = listOf(entry("o1", "离线市"))
            f.handler = { success(data) }
            val repo = f.repo()
            val attempt = repo.syncNow()
            val fetchedAt = f.now
            f.now += 60_000L

            // 快照文件损坏 / 丢失：先用 remote_cache 里的离线目录兜底，而不是直接退回内置基线
            f.files.write(attempt.fileName!!, "{broken").let { }
            val restarted = f.repo()
            restarted.ensureLoaded()
            assertFalse(restarted.activeVersion.value.isBaseline)
            assertEquals(DefaultCityRepository.OFFLINE_CACHE_VERSION_ID, restarted.activeVersion.value.id)
            assertEquals(DefaultCityRepository.OFFLINE_CACHE_LABEL, restarted.activeVersion.value.label)
            assertEquals(data.map { it.cityId }, restarted.activeCities.value.map { it.cityId })
            assertEquals(CacheFreshness(fromCache = true, fetchedAtMillis = fetchedAt), restarted.cacheFreshness.value)

            // 离线目录也超过 7 天后才退回内置基线
            f.now = fetchedAt + DefaultCityRepository.CATALOG_STALE_MS
            val expired = f.repo()
            expired.ensureLoaded()
            assertTrue(expired.activeVersion.value.isBaseline)
            assertEquals(CityBaseline.cities, expired.activeCities.value)
            assertEquals(CacheFreshness(fromCache = true, fetchedAtMillis = 0L), expired.cacheFreshness.value)
        } finally {
            f.close()
        }
    }

    @Test
    fun staleCatalog_revalidatesInBackground_afterServingOldCatalog() = runBlocking {
        val f = Fixture()
        try {
            val old = listOf(entry("v1", "旧城市"))
            f.handler = { success(old) }
            val first = f.repo()
            first.ensureLoaded()
            first.setAutoSyncEnabled(true)
            first.syncNow()
            val createdAt = f.now
            val callsAfterSync = f.calls

            // 墙钟前进 25 小时（超过 24 小时新鲜期），远端已更新；后台请求卡在 gate 上
            f.now += 25L * 60 * 60 * 1000
            val gate = CompletableDeferred<Unit>()
            val fresh = listOf(entry("v2", "新城市"))
            f.handler = {
                gate.await()
                success(fresh)
            }
            val restarted = f.repo()
            restarted.ensureLoaded()

            // 先拿到旧目录（本地快照）并标成缓存，不阻塞页面
            assertEquals(old.map { it.cityId }, restarted.activeCities.value.map { it.cityId })
            assertEquals(CacheFreshness(fromCache = true, fetchedAtMillis = createdAt), restarted.cacheFreshness.value)
            awaitCondition { f.calls == callsAfterSync + 1 }
            assertEquals(old.map { it.cityId }, restarted.activeCities.value.map { it.cityId })

            gate.complete(Unit)
            awaitCondition { restarted.activeCities.value.map { it.cityId } == listOf("v2") }
            assertEquals(CacheFreshness(fromCache = false, fetchedAtMillis = f.now), restarted.cacheFreshness.value)
            assertEquals(2, restarted.snapshots.value.size)
            assertEquals(fresh, storedCatalog(f))
            assertEquals(f.now, f.cacheStore.records[key]!!.fetchedAtMillis)
            assertEquals(CitySyncTrigger.FOREGROUND_CATCHUP, restarted.attempts.value.first().trigger)
        } finally {
            f.close()
        }
    }

    @Test
    fun freshCatalog_doesNotAutoRefresh() = runBlocking {
        val f = Fixture()
        try {
            val data = listOf(entry("f1", "新鲜市"))
            f.handler = { success(data) }
            val first = f.repo()
            first.ensureLoaded()
            first.setAutoSyncEnabled(true)
            first.syncNow()
            val createdAt = f.now
            val callsBefore = f.calls

            // 仅过 1 小时（新鲜期内）重启：即使自动更新开启也不在后台刷新
            f.now += 60_000L
            f.handler = { success(listOf(entry("f2", "另一市"))) }
            val restarted = f.repo()
            restarted.ensureLoaded()
            delay(200.milliseconds)
            assertEquals(callsBefore, f.calls)
            assertEquals(data.map { it.cityId }, restarted.activeCities.value.map { it.cityId })
            assertEquals(CacheFreshness(fromCache = true, fetchedAtMillis = createdAt), restarted.cacheFreshness.value)
        } finally {
            f.close()
        }
    }

    @Test
    fun backgroundRevalidationFailure_keepsOldCatalogAndFreshness() = runBlocking {
        val f = Fixture()
        try {
            val data = listOf(entry("b1", "旧城市"))
            f.handler = { success(data) }
            val first = f.repo()
            first.ensureLoaded()
            first.setAutoSyncEnabled(true)
            first.syncNow()
            val createdAt = f.now
            val callsBefore = f.calls

            f.now += 25L * 60 * 60 * 1000
            f.handler = { CityFetchResult.Failure("断网") }
            val restarted = f.repo()
            restarted.ensureLoaded()
            awaitCondition {
                f.calls == callsBefore + 1 &&
                    restarted.attempts.value.firstOrNull()?.trigger == CitySyncTrigger.FOREGROUND_CATCHUP
            }
            delay(100.milliseconds)

            assertEquals(CitySyncResult.FAILED, restarted.attempts.value.first().result)
            assertEquals(data.map { it.cityId }, restarted.activeCities.value.map { it.cityId })
            assertEquals(CacheFreshness(fromCache = true, fetchedAtMillis = createdAt), restarted.cacheFreshness.value)
            assertEquals(1, restarted.snapshots.value.size)
            assertEquals(createdAt, f.cacheStore.records[key]!!.fetchedAtMillis)
        } finally {
            f.close()
        }
    }

    @Test
    fun unchangedRemote_duringBackgroundRevalidation_marksFreshWithoutNewSnapshot() = runBlocking {
        val f = Fixture()
        try {
            val data = listOf(entry("n1", "不变市"))
            f.handler = { success(data) }
            val first = f.repo()
            first.ensureLoaded()
            first.setAutoSyncEnabled(true)
            first.syncNow()
            val callsBefore = f.calls

            f.now += 25L * 60 * 60 * 1000
            f.handler = { success(data) }
            val restarted = f.repo()
            restarted.ensureLoaded()
            awaitCondition {
                f.calls == callsBefore + 1 && !restarted.cacheFreshness.value.fromCache
            }

            assertEquals(CacheFreshness(fromCache = false, fetchedAtMillis = f.now), restarted.cacheFreshness.value)
            assertEquals(1, restarted.snapshots.value.size)
            assertEquals(data.map { it.cityId }, restarted.activeCities.value.map { it.cityId })
            assertEquals(f.now, f.cacheStore.records[key]!!.fetchedAtMillis)
        } finally {
            f.close()
        }
    }

    @Test
    fun manualSelectionAndBaseline_areNotAutoRevalidated() = runBlocking {
        val f = Fixture()
        try {
            val old = listOf(entry("m1", "旧城市"))
            f.handler = { success(old) }
            val first = f.repo()
            first.ensureLoaded()
            first.setAutoSyncEnabled(true)
            val snap1 = first.syncNow().versionId!!
            val createdAt = f.now
            assertTrue(first.useSnapshot(snap1).isSuccess)
            assertEquals(CacheFreshness(fromCache = true, fetchedAtMillis = createdAt), first.cacheFreshness.value)

            f.now += 25L * 60 * 60 * 1000
            val callsBefore = f.calls
            f.handler = { success(listOf(entry("m2", "新城市"))) }
            val restarted = f.repo()
            restarted.ensureLoaded()
            delay(200.milliseconds)
            // 手动选定的版本不被后台 SWR 刷新
            assertEquals(callsBefore, f.calls)
            assertEquals(snap1, restarted.activeVersion.value.id)
            assertEquals(old.map { it.cityId }, restarted.activeCities.value.map { it.cityId })
            assertEquals(CacheFreshness(fromCache = true, fetchedAtMillis = createdAt), restarted.cacheFreshness.value)

            // 回滚内置基线：不显示「更新于…」，重启后也不自动联网
            assertTrue(restarted.useBaseline().isSuccess)
            assertEquals(CacheFreshness(fromCache = true, fetchedAtMillis = 0L), restarted.cacheFreshness.value)
            f.now += 25L * 60 * 60 * 1000
            val again = f.repo()
            again.ensureLoaded()
            delay(200.milliseconds)
            assertEquals(callsBefore, f.calls)
            assertTrue(again.activeVersion.value.isBaseline)
            assertEquals(CityBaseline.cities, again.activeCities.value)
        } finally {
            f.close()
        }
    }
}
