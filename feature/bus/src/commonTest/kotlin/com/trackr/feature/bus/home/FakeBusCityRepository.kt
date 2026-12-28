package com.trackr.feature.bus.home

import com.trackr.core.data.repository.CacheFreshness
import com.trackr.core.data.repository.CityRepository
import com.trackr.core.model.CityDataSnapshotMeta
import com.trackr.core.model.CityDataSourceInfo
import com.trackr.core.model.CityDataVersionInfo
import com.trackr.core.model.CitySyncAttempt
import com.trackr.core.model.CitySyncTrigger
import com.trackr.core.model.CityUpdateSettings
import com.trackr.core.model.TransitCity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 城市仓库替身：只提供 activeCities 变化，用来验证首页城市选择器跟着生效版本刷新 */
internal class FakeBusCityRepository(initial: List<TransitCity>) : CityRepository {
    val cities = MutableStateFlow(initial)
    override val activeCities: StateFlow<List<TransitCity>> = cities
    override val activeVersion = MutableStateFlow(CityDataVersionInfo())
    override val sourceInfo = MutableStateFlow(CityDataSourceInfo(configured = true, title = "测试远端"))
    override val snapshots = MutableStateFlow<List<CityDataSnapshotMeta>>(emptyList())
    override val attempts = MutableStateFlow<List<CitySyncAttempt>>(emptyList())
    override val settings = MutableStateFlow(CityUpdateSettings())
    override val isSyncing = MutableStateFlow(false)

    /** 当前生效城市列表的新鲜度（测试里直接赋值模拟快照 / 同步成功） */
    val freshness = MutableStateFlow(CacheFreshness(fromCache = true, fetchedAtMillis = 0L))
    override val cacheFreshness: StateFlow<CacheFreshness> = freshness

    var ensureLoadedCalls = 0
    var refreshCalls = 0

    override suspend fun ensureLoaded() {
        ensureLoadedCalls++
    }

    override suspend fun refreshFromStorage() {
        refreshCalls++
    }

    override suspend fun setAutoSyncEnabled(enabled: Boolean) = Unit
    override suspend fun setSyncIntervalMinutes(minutes: Int): Int = minutes
    override suspend fun syncNow(trigger: CitySyncTrigger): CitySyncAttempt = CitySyncAttempt(startedAtMillis = 0L)
    override suspend fun checkCatchUp(): CitySyncAttempt? = null
    override suspend fun useSnapshot(versionId: String): Result<CityDataVersionInfo> = Result.success(activeVersion.value)
    override suspend fun useBaseline(): Result<CityDataVersionInfo> = Result.success(activeVersion.value)
    override suspend fun readSnapshotContent(versionId: String): String? = null
}
