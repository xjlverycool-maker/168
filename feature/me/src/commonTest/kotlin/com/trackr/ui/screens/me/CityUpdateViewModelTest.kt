package com.trackr.ui.screens.me

import com.trackr.core.data.city.CityFetchResult
import com.trackr.core.data.city.CityRemoteDataSource
import com.trackr.core.data.city.CitySnapshotFileStore
import com.trackr.core.data.city.CitySnapshotStore
import com.trackr.core.data.city.CitySyncScheduler
import com.trackr.core.data.city.DefaultCityRepository
import com.trackr.core.data.city.InMemoryCityDataMetaStore
import com.trackr.core.data.city.InMemoryCityUpdateSettingsStore
import com.trackr.core.model.CityDataEntry
import com.trackr.core.model.CityDataSourceInfo
import com.trackr.core.model.CitySyncResult
import com.trackr.core.testing.MainDispatcherHolder
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 「城市数据更新」页 ViewModel：事件驱动仓库设置 / 同步 / 版本切换 / 导出请求，
 * 并把结果折叠成页面提示（不暴露任何令牌或敏感配置）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CityUpdateViewModelTest {

    private val main = MainDispatcherHolder()

    /** 仅用于测试的内存快照存储（摘要只要求确定性一致，不用于生产） */
    private class MemorySnapshotStore : CitySnapshotStore {
        val files = LinkedHashMap<String, String>()

        private fun digest(text: String): String =
            (text.hashCode().toLong() and 0xffffffffL).toString(16).padStart(8, '0').repeat(8)

        override fun sha256Hex(bytes: ByteArray): String = digest(bytes.decodeToString())
        override fun sha256Hex(text: String): String = digest(text)
        override suspend fun write(fileName: String, content: String): Result<CitySnapshotFileStore.Written> {
            files[fileName] = content
            return Result.success(CitySnapshotFileStore.Written(fileName, content.encodeToByteArray().size.toLong(), digest(content)))
        }
        override suspend fun read(fileName: String, maxBytes: Int): Result<String> =
            files[fileName]?.let { Result.success(it) } ?: Result.failure(IllegalArgumentException("快照文件不存在"))
        override suspend fun delete(fileName: String) { files.remove(fileName) }
        override suspend fun exists(fileName: String): Boolean = files.containsKey(fileName)
    }

    private class Harness {
        var fetch: suspend () -> CityFetchResult = { CityFetchResult.NotConfigured }
        val remote = object : CityRemoteDataSource {
            override fun sourceInfo(): CityDataSourceInfo =
                CityDataSourceInfo(configured = true, title = "测试远端", detail = "服务主机：bus.example.com")
            override suspend fun fetchCities(): CityFetchResult = fetch()
        }
        val snapshotStore = MemorySnapshotStore()
        var now = 10_000L
        val repo = DefaultCityRepository(
            metaStore = InMemoryCityDataMetaStore(),
            snapshotStore = snapshotStore,
            settingsStore = InMemoryCityUpdateSettingsStore(),
            remote = remote,
            scheduler = CitySyncScheduler.Noop,
            clock = { now }
        )
        val viewModel = CityUpdateViewModel(repo)
    }

    private fun entry(id: String, name: String = "城市$id") = CityDataEntry(
        cityId = id, cityName = name, pinyin = "Chengshi", province = "测试省",
        latitude = 30.0, longitude = 120.0
    )

    @BeforeTest
    fun setUp() = main.install()

    @AfterTest
    fun tearDown() = main.reset()

    @Test
    fun initialLoad_reflectsRepositoryDefaults() = runTest(main.dispatcher) {
        val h = Harness()
        testScheduler.advanceUntilIdle()
        val state = h.viewModel.uiState.value
        assertTrue(state.onBaseline)
        assertEquals("内置基线", state.activeVersion.label)
        assertEquals("测试远端", state.sourceInfo.title)
        assertTrue(state.sourceInfo.configured)
        assertFalse(state.settings.autoSyncEnabled)
        assertEquals(60, state.settings.intervalMinutes)
        assertTrue(state.snapshots.isEmpty())
        assertNull(state.lastAttempt)
        assertTrue(state.platformNote.isNotBlank())
    }

    @Test
    fun autoSyncAndInterval_eventsPersistAndShowFeedback() = runTest(main.dispatcher) {
        val h = Harness()
        testScheduler.advanceUntilIdle()

        h.viewModel.onEvent(CityUpdateEvent.SetAutoSync(true))
        testScheduler.advanceUntilIdle()
        assertTrue(h.repo.settings.value.autoSyncEnabled)
        assertTrue(h.viewModel.uiState.value.settings.autoSyncEnabled)
        assertTrue(h.viewModel.uiState.value.userMessages.last().text.contains("已开启自动更新"))

        h.viewModel.onEvent(CityUpdateEvent.SetInterval(5))
        testScheduler.advanceUntilIdle()
        assertEquals(15, h.repo.settings.value.intervalMinutes)
        assertTrue(h.viewModel.uiState.value.userMessages.last().text.contains("15"))

        h.viewModel.onEvent(CityUpdateEvent.SetInterval(180))
        testScheduler.advanceUntilIdle()
        assertEquals(180, h.repo.settings.value.intervalMinutes)
        assertTrue(h.viewModel.uiState.value.userMessages.last().text.contains("180 分钟"))

        // 提示显示完就移除
        val id = h.viewModel.uiState.value.userMessages.first().id
        h.viewModel.onEvent(CityUpdateEvent.MessageShown(id))
        testScheduler.advanceUntilIdle()
        assertTrue(h.viewModel.uiState.value.userMessages.none { it.id == id })
    }

    @Test
    fun syncNow_successCreatesSnapshot_andRequestsExport() = runTest(main.dispatcher) {
        val h = Harness()
        h.fetch = { CityFetchResult.Success(listOf(entry("x1", "甲市")), "测试远端") }
        testScheduler.advanceUntilIdle()

        h.viewModel.onEvent(CityUpdateEvent.SyncNow)
        testScheduler.advanceUntilIdle()
        val state = h.viewModel.uiState.value
        val syncMessage = state.userMessages.last().text
        assertTrue(syncMessage.contains("同步成功"), syncMessage)
        assertEquals(1, state.snapshots.size)
        assertEquals(1, state.attempts.size)
        assertEquals(CitySyncResult.SUCCESS, state.lastAttempt?.result)
        assertFalse(state.onBaseline)
        assertEquals(listOf("x1"), h.repo.activeCities.value.map { it.cityId })
        assertTrue(state.userMessages.none { it.text.contains("token", ignoreCase = true) })

        // 导出请求：带出文件名与快照 JSON 原文，交给 Route 调起平台分享
        val meta = state.snapshots.single()
        h.viewModel.onEvent(CityUpdateEvent.ExportSnapshot(meta.versionId))
        testScheduler.advanceUntilIdle()
        val request = h.viewModel.uiState.value.exportRequest
        assertNotNull(request)
        assertEquals(meta.fileName, request.fileName)
        assertTrue(request.content.contains("x1"))
        h.viewModel.onEvent(CityUpdateEvent.ExportLaunched(request.id))
        testScheduler.advanceUntilIdle()
        assertNull(h.viewModel.uiState.value.exportRequest)

        // 导出不存在的快照：不产生请求，给出提示
        h.viewModel.onEvent(CityUpdateEvent.ExportSnapshot("missing"))
        testScheduler.advanceUntilIdle()
        assertNull(h.viewModel.uiState.value.exportRequest)
        assertTrue(h.viewModel.uiState.value.userMessages.last().text.contains("无法导出"))
    }

    @Test
    fun syncFailure_showsErrorAndKeepsData() = runTest(main.dispatcher) {
        val h = Harness()
        h.fetch = { CityFetchResult.Failure("远端请求失败（已脱敏）") }
        testScheduler.advanceUntilIdle()

        h.viewModel.onEvent(CityUpdateEvent.SyncNow)
        testScheduler.advanceUntilIdle()
        val state = h.viewModel.uiState.value
        assertEquals(CitySyncResult.FAILED, state.lastAttempt?.result)
        assertTrue(state.onBaseline)
        assertTrue(state.snapshots.isEmpty())
        val message = state.userMessages.last().text
        assertTrue(message.contains("同步失败"), message)
        assertTrue(message.contains("已保留当前生效数据"), message)
        assertTrue(message.contains("远端请求失败"), message)
    }

    @Test
    fun useBaselineAndSnapshot_eventsReportSuccessOrFailure() = runTest(main.dispatcher) {
        val h = Harness()
        h.fetch = { CityFetchResult.Success(listOf(entry("x1", "甲市")), "测试远端") }
        testScheduler.advanceUntilIdle()
        h.viewModel.onEvent(CityUpdateEvent.SyncNow)
        testScheduler.advanceUntilIdle()
        val versionId = h.repo.activeVersion.value.id

        h.viewModel.onEvent(CityUpdateEvent.UseBaseline)
        testScheduler.advanceUntilIdle()
        assertTrue(h.viewModel.uiState.value.onBaseline)
        assertTrue(h.viewModel.uiState.value.userMessages.last().text.contains("已切回内置基线"))

        h.viewModel.onEvent(CityUpdateEvent.UseSnapshot(versionId))
        testScheduler.advanceUntilIdle()
        assertEquals(versionId, h.viewModel.uiState.value.activeVersion.id)
        assertTrue(h.viewModel.uiState.value.userMessages.last().text.contains("已切换到快照"))

        h.viewModel.onEvent(CityUpdateEvent.UseSnapshot("missing"))
        testScheduler.advanceUntilIdle()
        assertTrue(h.viewModel.uiState.value.userMessages.last().text.contains("无法使用该快照"))
        assertTrue(h.viewModel.uiState.value.exportRequest == null)
    }
}
