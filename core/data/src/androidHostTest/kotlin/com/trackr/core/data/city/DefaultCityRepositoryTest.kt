package com.trackr.core.data.city

import com.trackr.core.model.CITY_DATA_BASELINE_VERSION_ID
import com.trackr.core.model.CityBaseline
import com.trackr.core.model.CityCatalogValidator
import com.trackr.core.model.CityDataEntry
import com.trackr.core.model.CityDataSnapshotCodec
import com.trackr.core.model.CityDataSourceInfo
import com.trackr.core.model.CitySyncResult
import com.trackr.core.model.CitySyncTrigger
import com.trackr.core.model.CityUpdateDefaults
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 城市数据仓库：快照生命周期、版本选择/回滚、手动选择保护、保留策略、设置持久化与重启恢复、
 * 到期补齐（catchUp）以及手动/后台同步互斥。
 */
class DefaultCityRepositoryTest {

    private class Fixture {
        val dir: File = Files.createTempDirectory("trackr-city-repo").toFile()
        val meta = InMemoryCityDataMetaStore()
        val files = CitySnapshotFileStore(dir.absolutePath, ioDispatcher = Dispatchers.IO)
        val settingsStore = InMemoryCityUpdateSettingsStore()
        val scheduler = RecordingScheduler()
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

        fun repo(
            metaStore: CityDataMetaStore = meta,
            snapshotStore: CitySnapshotStore = files,
            settings: CityUpdateSettingsStore = settingsStore,
            syncScheduler: CitySyncScheduler = scheduler,
            remoteSource: CityRemoteDataSource = remote
        ): DefaultCityRepository = DefaultCityRepository(
            metaStore = metaStore,
            snapshotStore = snapshotStore,
            settingsStore = settings,
            remote = remoteSource,
            scheduler = syncScheduler,
            clock = { now }
        )

        fun close() {
            dir.deleteRecursively()
        }
    }

    private class RecordingScheduler : CitySyncScheduler {
        val calls = mutableListOf<Pair<Boolean, Int>>()
        override fun apply(autoSyncEnabled: Boolean, intervalMinutes: Int) {
            calls += autoSyncEnabled to intervalMinutes
        }
    }

    private fun entry(id: String, name: String = "城市$id", lat: Double = 30.0, lng: Double = 120.0) =
        CityDataEntry(
            cityId = id,
            cityName = name,
            pinyin = "Chengshi",
            supportSubway = false,
            isHot = false,
            cityCode = null,
            province = "测试省",
            parentCity = null,
            logoUrl = null,
            latitude = lat,
            longitude = lng
        )

    private fun versionData(version: Int): List<CityDataEntry> =
        listOf(entry("c$version", "版本$version"))

    private fun success(data: List<CityDataEntry>) =
        CityFetchResult.Success(entries = data, sourceLabel = "模拟源")

    @Test
    fun baseline_isDefault_andIsNeverModified() = runBlocking {
        val f = Fixture()
        try {
            val baselineEntries = CityBaseline.entries.toList()
            val baselineCities = CityBaseline.cities.toList()
            val repo = f.repo()
            repo.ensureLoaded()
            assertTrue(repo.activeVersion.value.isBaseline)
            assertEquals(CITY_DATA_BASELINE_VERSION_ID, repo.activeVersion.value.id)
            assertEquals("内置基线", repo.activeVersion.value.label)
            assertEquals(baselineCities, repo.activeCities.value)
            assertTrue(repo.snapshots.value.isEmpty())
            assertTrue(repo.attempts.value.isEmpty())
            assertEquals(baselineEntries, CityBaseline.entries)
            assertEquals(baselineCities, CityBaseline.cities)
        } finally {
            f.close()
        }
    }

    @Test
    fun syncSuccess_createsSnapshotAndSwitchesActiveData() = runBlocking {
        val f = Fixture()
        try {
            val data = listOf(entry("x1", "甲市"), entry("x2", "乙市"))
            f.handler = { success(data) }
            val repo = f.repo()
            val attempt = repo.syncNow(CitySyncTrigger.MANUAL)

            assertEquals(CitySyncResult.SUCCESS, attempt.result)
            assertTrue(attempt.createdSnapshot)
            assertTrue(attempt.cityCount == 2)
            assertNotNull(attempt.versionId)
            assertEquals("city_snapshot_${attempt.versionId}.json", attempt.fileName)
            assertNull(attempt.errorMessage)

            val versionId = attempt.versionId!!
            assertEquals(versionId, repo.activeVersion.value.id)
            assertFalse(repo.activeVersion.value.isBaseline)
            assertEquals(listOf("x1", "x2"), repo.activeCities.value.map { it.cityId })
            assertEquals("甲市", repo.activeCities.value.first().cityName)

            val meta = repo.snapshots.value.single()
            assertEquals(versionId, meta.versionId)
            assertEquals(2, meta.cityCount)
            assertEquals(64, meta.sha256.length)
            assertEquals(meta.sha256.take(8), meta.shortChecksum)
            assertTrue(meta.sizeBytes > 0)
            assertEquals(1, f.dir.listFiles()?.size)
            assertTrue(f.files.exists(meta.fileName))

            val settings = repo.settings.value
            assertEquals(versionId, settings.activeVersionId)
            assertFalse(settings.manualSelection)
            assertNull(settings.pendingVersionId)
            assertEquals(f.now, settings.lastAttemptAtMillis)
            assertEquals(f.now, settings.lastSuccessAtMillis)

            assertEquals(1, repo.attempts.value.size)
            val recorded = repo.attempts.value.single()
            assertEquals(CitySyncTrigger.MANUAL, recorded.trigger)
            assertEquals(CitySyncResult.SUCCESS, recorded.result)
            assertEquals(2, recorded.cityCount)
            assertTrue(recorded.id > 0)
            assertTrue(recorded.elapsedMillis >= 0)
            assertEquals(meta.fileName, recorded.fileName)

            // 快照内容可读且是合法可解析 JSON
            val content = repo.readSnapshotContent(versionId)
            assertNotNull(content)
            val decoded = CityDataSnapshotCodec.decode(content!!)
            assertEquals(data, decoded)
            assertTrue(CityCatalogValidator.validate(decoded).isSuccess)
            assertNull(repo.readSnapshotContent("missing"))
        } finally {
            f.close()
        }
    }

    @Test
    fun unchangedData_recordsUnchangedWithoutNewFile() = runBlocking {
        val f = Fixture()
        try {
            val data = listOf(entry("u1", "不变市"))
            f.handler = { success(data) }
            val repo = f.repo()
            val first = repo.syncNow()
            assertEquals(CitySyncResult.SUCCESS, first.result)
            val filesAfterFirst = f.dir.listFiles()?.map { it.name }?.toSet()

            f.now += 60_000L
            val second = repo.syncNow(CitySyncTrigger.SCHEDULED)
            assertEquals(CitySyncResult.UNCHANGED, second.result)
            assertFalse(second.createdSnapshot)
            assertNull(second.versionId)
            assertEquals(1, second.cityCount)
            assertNull(second.errorMessage)
            assertEquals(1, repo.snapshots.value.size)
            assertEquals(filesAfterFirst, f.dir.listFiles()?.map { it.name }?.toSet())
            assertEquals(2, repo.attempts.value.size)
            assertEquals(CitySyncResult.UNCHANGED, repo.attempts.value.first().result)
            assertEquals(CitySyncTrigger.SCHEDULED, repo.attempts.value.first().trigger)
            assertEquals(f.now, repo.settings.value.lastSuccessAtMillis)
        } finally {
            f.close()
        }
    }

    @Test
    fun failure_keepsActiveDataAndOldSnapshots_andRecordsError() = runBlocking {
        val f = Fixture()
        try {
            f.handler = { success(listOf(entry("a1", "旧市"))) }
            val repo = f.repo()
            val good = repo.syncNow()
            val activeId = good.versionId!!
            val metaBefore = repo.snapshots.value
            val citiesBefore = repo.activeCities.value
            val successAt = repo.settings.value.lastSuccessAtMillis

            f.now += 120_000L
            f.handler = { CityFetchResult.Failure("远端请求失败（已脱敏）") }
            val failed = repo.syncNow(CitySyncTrigger.SCHEDULED)

            assertEquals(CitySyncResult.FAILED, failed.result)
            assertFalse(failed.createdSnapshot)
            assertEquals("远端请求失败（已脱敏）", failed.errorMessage)
            assertEquals(activeId, repo.activeVersion.value.id)
            assertEquals(citiesBefore, repo.activeCities.value)
            assertEquals(metaBefore, repo.snapshots.value)
            assertTrue(f.files.exists(metaBefore.single().fileName))
            assertEquals(successAt, repo.settings.value.lastSuccessAtMillis)
            assertEquals(f.now, repo.settings.value.lastAttemptAtMillis)
            assertEquals(CitySyncResult.FAILED, repo.attempts.value.first().result)
            assertEquals(1, f.dir.listFiles()?.size)
        } finally {
            f.close()
        }
    }

    @Test
    fun invalidRemoteData_isRejected_keepsActiveData() = runBlocking {
        val f = Fixture()
        try {
            f.handler = { success(listOf(entry("ok1", "正常市"))) }
            val repo = f.repo()
            val good = repo.syncNow()
            val activeBefore = repo.activeVersion.value
            val citiesBefore = repo.activeCities.value

            // 重复 cityId —— 校验不通过，整份版本拒绝
            f.handler = { success(listOf(entry("dup", "甲"), entry("dup", "乙"))) }
            val bad = repo.syncNow()
            assertEquals(CitySyncResult.FAILED, bad.result)
            assertTrue(bad.errorMessage.orEmpty().contains("校验未通过"))
            assertEquals(activeBefore, repo.activeVersion.value)
            assertEquals(citiesBefore, repo.activeCities.value)
            assertEquals(1, repo.snapshots.value.size)

            // 坐标越界同样拒绝，不产生新文件
            f.handler = { success(listOf(entry("bad-lat", "越界市", lat = 200.0))) }
            val bad2 = repo.syncNow()
            assertEquals(CitySyncResult.FAILED, bad2.result)
            assertTrue(bad2.errorMessage.orEmpty().contains("校验未通过"))
            assertEquals(good.versionId, repo.activeVersion.value.id)
            assertEquals(1, f.dir.listFiles()?.size)
        } finally {
            f.close()
        }
    }

    @Test
    fun notConfigured_recordsFailed() = runBlocking {
        val f = Fixture()
        try {
            val repo = f.repo()
            val attempt = repo.syncNow()
            assertEquals(CitySyncResult.FAILED, attempt.result)
            assertTrue(attempt.errorMessage.orEmpty().contains("未配置"))
            assertTrue(repo.activeVersion.value.isBaseline)
            assertEquals(1, repo.attempts.value.size)
        } finally {
            f.close()
        }
    }

    @Test
    fun autoSyncSettings_clampedPersisted_andDriveScheduler() = runBlocking {
        val f = Fixture()
        try {
            val repo = f.repo()
            repo.ensureLoaded()
            f.scheduler.calls.clear()

            assertEquals(15, repo.setSyncIntervalMinutes(5))
            assertEquals(15, repo.settings.value.intervalMinutes)
            assertEquals(0L, repo.settings.value.nextScheduledAtMillis)
            assertEquals(listOf(false to 15), f.scheduler.calls.toList())

            assertEquals(7 * 24 * 60, repo.setSyncIntervalMinutes(999_999))
            assertEquals(7 * 24 * 60, repo.settings.value.intervalMinutes)

            assertEquals(60, repo.setSyncIntervalMinutes(60))
            repo.setAutoSyncEnabled(true)
            assertTrue(repo.settings.value.autoSyncEnabled)
            assertEquals(f.now + 60 * 60_000L, repo.settings.value.nextScheduledAtMillis)
            assertEquals(true to 60, f.scheduler.calls.last())

            assertEquals(180, repo.setSyncIntervalMinutes(180))
            assertEquals(f.now + 180 * 60_000L, repo.settings.value.nextScheduledAtMillis)
            assertEquals(true to 180, f.scheduler.calls.last())

            repo.setAutoSyncEnabled(false)
            assertFalse(repo.settings.value.autoSyncEnabled)
            assertEquals(0L, repo.settings.value.nextScheduledAtMillis)
            assertEquals(false to 180, f.scheduler.calls.last())
            // 持久化下来的设置与内存一致
            assertEquals(repo.settings.value, f.settingsStore.load())
        } finally {
            f.close()
        }
    }

    @Test
    fun state_isRestoredFromStorage_onNewRepository() = runBlocking {
        val f = Fixture()
        try {
            val data = listOf(entry("p1", "持久市"))
            f.handler = { success(data) }
            val repo = f.repo()
            val attempt = repo.syncNow()
            repo.setSyncIntervalMinutes(30)
            repo.setAutoSyncEnabled(true)
            val savedSettings = repo.settings.value
            val versionId = attempt.versionId!!

            val scheduler2 = RecordingScheduler()
            val repo2 = f.repo(syncScheduler = scheduler2)
            repo2.ensureLoaded()
            assertEquals(versionId, repo2.activeVersion.value.id)
            assertFalse(repo2.activeVersion.value.isBaseline)
            assertEquals(listOf("p1"), repo2.activeCities.value.map { it.cityId })
            assertEquals(1, repo2.snapshots.value.size)
            assertEquals(1, repo2.attempts.value.size)
            assertEquals(savedSettings, repo2.settings.value)
            assertTrue(scheduler2.calls.contains(true to 30))
            assertEquals(data, CityDataSnapshotCodec.decode(repo2.readSnapshotContent(versionId)!!))

            // 快照文件被篡改/损坏：重新加载时退回内置基线并修正持久化设置，不崩溃
            f.files.write(repo2.snapshots.value.single().fileName, "not a valid snapshot").let { }
            val repo3 = f.repo()
            repo3.ensureLoaded()
            assertTrue(repo3.activeVersion.value.isBaseline)
            assertEquals(CityBaseline.cities, repo3.activeCities.value)
            assertEquals(CITY_DATA_BASELINE_VERSION_ID, repo3.settings.value.activeVersionId)
            assertEquals(CITY_DATA_BASELINE_VERSION_ID, f.settingsStore.load().activeVersionId)
        } finally {
            f.close()
        }
    }

    @Test
    fun manualSelection_isPersisted_andNewSnapshotOnlySetsPending() = runBlocking {
        val f = Fixture()
        try {
            val v1 = listOf(entry("v1", "一号城市"))
            val v2 = listOf(entry("v2", "二号城市"))
            val v3 = listOf(entry("v3", "三号城市"))
            val v4 = listOf(entry("v4", "四号城市"))
            val repo = f.repo()
            f.handler = { success(v1) }
            val snap1 = repo.syncNow().versionId!!

            // 手动选择 snap1 -> manualSelection = true 并持久化
            assertTrue(repo.useSnapshot(snap1).isSuccess)
            assertTrue(repo.settings.value.manualSelection)
            assertEquals(snap1, repo.settings.value.activeVersionId)

            // 远端出现新数据：生成快照但不覆盖手动选择，只设置 pending 提示
            f.handler = { success(v2) }
            f.now += 60_000L
            val sync2 = repo.syncNow()
            assertEquals(CitySyncResult.SUCCESS, sync2.result)
            val snap2 = sync2.versionId!!
            assertNotEquals(snap1, snap2)
            assertEquals(snap1, repo.activeVersion.value.id)
            assertEquals(listOf("v1"), repo.activeCities.value.map { it.cityId })
            assertEquals(snap2, repo.settings.value.pendingVersionId)
            assertTrue(repo.settings.value.hasNewerSnapshot)
            assertEquals(2, repo.snapshots.value.size)

            // 用户确认使用新快照：清除 pending，仍保持手动选择
            assertTrue(repo.useSnapshot(snap2).isSuccess)
            assertEquals(snap2, repo.activeVersion.value.id)
            assertEquals(listOf("v2"), repo.activeCities.value.map { it.cityId })
            assertNull(repo.settings.value.pendingVersionId)
            assertTrue(repo.settings.value.manualSelection)

            // 之后的 v3 仍不覆盖 snap2，只提示 pending
            f.handler = { success(v3) }
            f.now += 60_000L
            val snap3 = repo.syncNow().versionId!!
            assertEquals(snap2, repo.activeVersion.value.id)
            assertEquals(snap3, repo.settings.value.pendingVersionId)

            // 回滚内置基线：立即生效并持久化；有新快照只提示不覆盖
            assertTrue(repo.useBaseline().isSuccess)
            assertTrue(repo.activeVersion.value.isBaseline)
            assertEquals(CityBaseline.cities, repo.activeCities.value)
            assertTrue(repo.settings.value.manualSelection)
            assertEquals(CITY_DATA_BASELINE_VERSION_ID, repo.settings.value.activeVersionId)
            assertEquals(snap3, repo.settings.value.pendingVersionId)

            // 在基线上继续同步：仍然不静默覆盖，pending 更新为最新
            f.handler = { success(v4) }
            f.now += 60_000L
            val snap4 = repo.syncNow().versionId!!
            assertTrue(repo.activeVersion.value.isBaseline)
            assertEquals(CityBaseline.cities, repo.activeCities.value)
            assertEquals(snap4, repo.settings.value.pendingVersionId)

            // 重启后手动选择状态仍在
            val repo2 = f.repo()
            repo2.ensureLoaded()
            assertTrue(repo2.activeVersion.value.isBaseline)
            assertTrue(repo2.settings.value.manualSelection)
            assertEquals(snap4, repo2.settings.value.pendingVersionId)
        } finally {
            f.close()
        }
    }

    @Test
    fun retention_keepsLatestFive_plusActiveVersion_neverDeletesBaseline() = runBlocking {
        val f = Fixture()
        try {
            val repo = f.repo()
            f.handler = { success(versionData(1)) }
            val snap1 = repo.syncNow().versionId!!
            // 手动固定 snap1 为当前生效版本
            assertTrue(repo.useSnapshot(snap1).isSuccess)
            assertTrue(repo.settings.value.manualSelection)

            val snaps = mutableListOf(snap1)
            for (i in 2..7) {
                f.now += 60_000L
                f.handler = { success(versionData(i)) }
                val result = repo.syncNow()
                assertEquals(CitySyncResult.SUCCESS, result.result)
                snaps += result.versionId!!
            }
            // 共产生 7 份，只保留最近 5 份 + 当前生效的旧快照 snap1
            val kept = repo.snapshots.value.map { it.versionId }.toSet()
            assertEquals(6, kept.size)
            assertTrue("当前生效版本必须保留", snap1 in kept)
            assertEquals(snaps.takeLast(CityUpdateDefaults.MAX_RETAINED_SNAPSHOTS).toSet(), kept - snap1)
            assertTrue("被清理的旧快照：snap2 不应保留", snaps[1] !in kept)
            assertFalse(f.files.exists("city_snapshot_${snaps[1]}.json"))
            assertEquals(6, f.dir.listFiles()?.size)
            // 当前生效版本仍是 snap1，内容完好；pending 是最新快照
            assertEquals(snap1, repo.activeVersion.value.id)
            assertEquals(versionData(1), CityDataSnapshotCodec.decode(repo.readSnapshotContent(snap1)!!))
            assertEquals(snaps.last(), repo.settings.value.pendingVersionId)
            assertTrue(repo.useBaseline().isSuccess)
            assertTrue(repo.activeVersion.value.isBaseline)
            // 基线不在快照列表和目录里，也没有被改动
            assertTrue(CityCatalogValidator.validate(CityBaseline.entries).isSuccess)
            assertTrue(f.dir.listFiles()!!.none { it.name.contains("baseline") })
        } finally {
            f.close()
        }
    }

    @Test
    fun catchUp_onlyWhenAutoEnabled_andIntervalDue() = runBlocking {
        val f = Fixture()
        try {
            f.handler = { success(versionData(1)) }
            val repo = f.repo()
            repo.ensureLoaded()

            // 自动更新关闭：前台补齐不触发
            assertNull(repo.checkCatchUp())
            assertEquals(0, f.calls)

            // 开启自动更新且从未同步过：到期补齐一次
            repo.setAutoSyncEnabled(true)
            val first = repo.checkCatchUp()
            assertNotNull(first)
            assertEquals(CitySyncTrigger.FOREGROUND_CATCHUP, first!!.trigger)
            assertEquals(1, f.calls)
            assertEquals(CitySyncResult.SUCCESS, first.result)

            // 未到间隔：跳过
            assertNull(repo.checkCatchUp())
            assertEquals(1, f.calls)

            // 超过间隔：再次补齐（数据未变 -> UNCHANGED）
            f.now += 60 * 60_000L + 1
            val second = repo.checkCatchUp()
            assertNotNull(second)
            assertEquals(CitySyncTrigger.FOREGROUND_CATCHUP, second!!.trigger)
            assertEquals(CitySyncResult.UNCHANGED, second.result)
            assertEquals(2, f.calls)

            // 关闭自动更新后，即使超过间隔也不再补齐
            repo.setAutoSyncEnabled(false)
            f.now += 10 * 60 * 60_000L
            assertNull(repo.checkCatchUp())
            assertEquals(2, f.calls)
        } finally {
            f.close()
        }
    }

    @Test
    fun manualAndBackgroundSync_doNotOverlap() = runBlocking {
        val f = Fixture()
        try {
            val started = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            f.handler = {
                started.complete(Unit)
                gate.await()
                success(versionData(1))
            }
            val repo = f.repo()
            repo.ensureLoaded()
            repo.setAutoSyncEnabled(true)

            val manual = async { repo.syncNow(CitySyncTrigger.MANUAL) }
            started.await()
            // 手动同步持锁期间：前台补齐直接跳过（tryLock 失败，不排队不并发）
            assertNull(repo.checkCatchUp())
            assertEquals(1, f.calls)

            gate.complete(Unit)
            val result = manual.await()
            assertEquals(CitySyncResult.SUCCESS, result.result)
            assertEquals(1, f.calls)
            assertEquals(1, repo.attempts.value.size)
            assertEquals(1, repo.snapshots.value.size)
            assertFalse(repo.isSyncing.value)
        } finally {
            f.close()
        }
    }

    @Test
    fun useSnapshot_rejectsMissingOrCorruptedFile_keepingActive() = runBlocking {
        val f = Fixture()
        try {
            val repo = f.repo()
            f.handler = { success(versionData(1)) }
            val snap1 = repo.syncNow().versionId!!
            f.now += 60_000L
            f.handler = { success(versionData(2)) }
            val snap2 = repo.syncNow().versionId!!

            // 不存在
            val missing = repo.useSnapshot("snap-missing")
            assertTrue(missing.isFailure)
            assertEquals(snap2, repo.activeVersion.value.id)

            // 文件损坏 / 校验和不匹配：拒绝切换，保留当前生效数据
            f.files.write("city_snapshot_$snap1.json", "{broken").let { }
            val corrupted = repo.useSnapshot(snap1)
            assertTrue(corrupted.isFailure)
            assertEquals(snap2, repo.activeVersion.value.id)
            assertEquals(versionData(2).map { it.cityId }, repo.activeCities.value.map { it.cityId })
            assertEquals(versionData(2), CityDataSnapshotCodec.decode(repo.readSnapshotContent(snap2)!!))
        } finally {
            f.close()
        }
    }

    @Test
    fun attempts_areTrimmedToLimit() = runBlocking {
        val f = Fixture()
        try {
            f.handler = { success(versionData(1)) }
            val repo = f.repo()
            repeat(CityUpdateDefaults.MAX_RETAINED_ATTEMPTS + 5) {
                f.now += 1_000L
                repo.syncNow()
            }
            assertEquals(CityUpdateDefaults.MAX_RETAINED_ATTEMPTS, repo.attempts.value.size)
            assertEquals(CityUpdateDefaults.MAX_RETAINED_ATTEMPTS, f.meta.attempts(1_000).size)
            assertEquals(1, repo.snapshots.value.size)
            assertEquals(f.now, repo.attempts.value.first().startedAtMillis)
            assertEquals((CityUpdateDefaults.MAX_RETAINED_ATTEMPTS + 5).toLong(), repo.attempts.value.first().id)
        } finally {
            f.close()
        }
    }
}
