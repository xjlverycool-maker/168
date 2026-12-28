package com.trackr.core.data.city

import com.trackr.core.database.dao.CityDataDao
import com.trackr.core.database.entity.CitySnapshotEntity
import com.trackr.core.database.entity.CitySyncAttemptEntity
import com.trackr.core.model.CityDataSnapshotMeta
import com.trackr.core.model.CitySyncAttempt
import com.trackr.core.model.CitySyncResult
import com.trackr.core.model.CitySyncTrigger
import com.trackr.core.model.CityUpdateSettings
import com.trackr.core.model.CityUpdateDefaults
import com.trackr.core.datastore.CityUpdateKeys
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.first

/** 快照元数据与同步记录的持久化抽象：正常走 Room（库版本 7），旧存储兜底或测试可用内存实现 */
interface CityDataMetaStore {
    suspend fun snapshots(): List<CityDataSnapshotMeta>
    suspend fun snapshot(versionId: String): CityDataSnapshotMeta?
    suspend fun saveSnapshot(meta: CityDataSnapshotMeta)
    suspend fun deleteSnapshot(versionId: String)
    suspend fun attempts(limit: Int): List<CitySyncAttempt>
    suspend fun addAttempt(attempt: CitySyncAttempt): CitySyncAttempt
    suspend fun trimAttempts(keep: Int)
}

class RoomCityDataMetaStore(private val dao: CityDataDao) : CityDataMetaStore {

    override suspend fun snapshots(): List<CityDataSnapshotMeta> =
        dao.getSnapshots().map { it.toModel() }

    override suspend fun snapshot(versionId: String): CityDataSnapshotMeta? =
        dao.findSnapshot(versionId)?.toModel()

    override suspend fun saveSnapshot(meta: CityDataSnapshotMeta) {
        dao.upsertSnapshot(meta.toEntity())
    }

    override suspend fun deleteSnapshot(versionId: String) {
        dao.deleteSnapshot(versionId)
    }

    override suspend fun attempts(limit: Int): List<CitySyncAttempt> =
        dao.getAttempts(limit).map { it.toModel() }

    override suspend fun addAttempt(attempt: CitySyncAttempt): CitySyncAttempt {
        val id = dao.insertAttempt(attempt.toEntity())
        return attempt.copy(id = id)
    }

    override suspend fun trimAttempts(keep: Int) {
        dao.trimAttempts(keep)
    }
}

/** 内存实现（旧存储兜底、单元测试） */
class InMemoryCityDataMetaStore : CityDataMetaStore {
    private val snapshots = LinkedHashMap<String, CityDataSnapshotMeta>()
    private val attempts = ArrayList<CitySyncAttempt>()
    private var nextAttemptId = 1L

    override suspend fun snapshots(): List<CityDataSnapshotMeta> =
        snapshots.values.sortedWith(compareByDescending<CityDataSnapshotMeta> { it.createdAtMillis }.thenByDescending { it.versionId })

    override suspend fun snapshot(versionId: String): CityDataSnapshotMeta? = snapshots[versionId]

    override suspend fun saveSnapshot(meta: CityDataSnapshotMeta) {
        snapshots[meta.versionId] = meta
    }

    override suspend fun deleteSnapshot(versionId: String) {
        snapshots.remove(versionId)
    }

    override suspend fun attempts(limit: Int): List<CitySyncAttempt> =
        attempts.sortedWith(compareByDescending<CitySyncAttempt> { it.startedAtMillis }.thenByDescending { it.id }).take(limit)

    override suspend fun addAttempt(attempt: CitySyncAttempt): CitySyncAttempt {
        val saved = attempt.copy(id = nextAttemptId++)
        attempts += saved
        return saved
    }

    override suspend fun trimAttempts(keep: Int) {
        if (attempts.size <= keep) return
        val keepIds = attempts.sortedWith(
            compareByDescending<CitySyncAttempt> { it.startedAtMillis }.thenByDescending { it.id }
        ).take(keep).map { it.id }.toSet()
        attempts.removeAll { it.id !in keepIds }
    }
}

/** 城市数据自动更新设置存储（DataStore Preferences `trackr_city_update.preferences_pb`） */
interface CityUpdateSettingsStore {
    suspend fun load(): CityUpdateSettings
    suspend fun save(settings: CityUpdateSettings)
}

class DataStoreCityUpdateSettingsStore(
    private val dataStore: DataStore<Preferences>
) : CityUpdateSettingsStore {

    override suspend fun load(): CityUpdateSettings {
        val prefs = dataStore.data.first()
        return CityUpdateSettings(
            autoSyncEnabled = prefs[CityUpdateKeys.AUTO_SYNC_ENABLED] ?: false,
            intervalMinutes = normalizeCitySyncInterval(
                prefs[CityUpdateKeys.SYNC_INTERVAL_MINUTES] ?: CityUpdateDefaults.DEFAULT_INTERVAL_MINUTES
            ),
            activeVersionId = prefs[CityUpdateKeys.ACTIVE_VERSION_ID]?.takeIf { it.isNotBlank() }
                ?: com.trackr.core.model.CITY_DATA_BASELINE_VERSION_ID,
            manualSelection = prefs[CityUpdateKeys.MANUAL_SELECTION] ?: false,
            lastAttemptAtMillis = prefs[CityUpdateKeys.LAST_ATTEMPT_AT_MILLIS] ?: 0L,
            lastSuccessAtMillis = prefs[CityUpdateKeys.LAST_SUCCESS_AT_MILLIS] ?: 0L,
            nextScheduledAtMillis = prefs[CityUpdateKeys.NEXT_SCHEDULED_AT_MILLIS] ?: 0L,
            pendingVersionId = prefs[CityUpdateKeys.PENDING_VERSION_ID]?.takeIf { it.isNotBlank() }
        )
    }

    override suspend fun save(settings: CityUpdateSettings) {
        dataStore.edit { prefs ->
            prefs[CityUpdateKeys.AUTO_SYNC_ENABLED] = settings.autoSyncEnabled
            prefs[CityUpdateKeys.SYNC_INTERVAL_MINUTES] = normalizeCitySyncInterval(settings.intervalMinutes)
            prefs[CityUpdateKeys.ACTIVE_VERSION_ID] = settings.activeVersionId
            prefs[CityUpdateKeys.MANUAL_SELECTION] = settings.manualSelection
            prefs[CityUpdateKeys.LAST_ATTEMPT_AT_MILLIS] = settings.lastAttemptAtMillis
            prefs[CityUpdateKeys.LAST_SUCCESS_AT_MILLIS] = settings.lastSuccessAtMillis
            prefs[CityUpdateKeys.NEXT_SCHEDULED_AT_MILLIS] = settings.nextScheduledAtMillis
            val pending = settings.pendingVersionId?.takeIf { it.isNotBlank() }
            if (pending == null) prefs.remove(CityUpdateKeys.PENDING_VERSION_ID)
            else prefs[CityUpdateKeys.PENDING_VERSION_ID] = pending
        }
    }
}

/** 内存设置存储（测试 / 极端兜底） */
class InMemoryCityUpdateSettingsStore(
    initial: CityUpdateSettings = CityUpdateSettings()
) : CityUpdateSettingsStore {
    private var current = initial
    override suspend fun load(): CityUpdateSettings = current
    override suspend fun save(settings: CityUpdateSettings) {
        current = settings
    }
}

/** 同步间隔夹到允许范围（不低于平台最小值 15 分钟，不高于 7 天） */
fun normalizeCitySyncInterval(minutes: Int): Int =
    minutes.coerceIn(CityUpdateDefaults.MIN_INTERVAL_MINUTES, CityUpdateDefaults.MAX_INTERVAL_MINUTES)

/** 平台周期调度钩子：Android 用 WorkManager 唯一周期任务；iOS 没有后台调度时为 Noop（靠前台补齐） */
fun interface CitySyncScheduler {
    fun apply(autoSyncEnabled: Boolean, intervalMinutes: Int)

    companion object {
        val Noop: CitySyncScheduler = CitySyncScheduler { _, _ -> }
    }
}

internal fun CityDataSnapshotMeta.toEntity(): CitySnapshotEntity = CitySnapshotEntity(
    versionId = versionId,
    fileName = fileName,
    createdAtMillis = createdAtMillis,
    cityCount = cityCount,
    sizeBytes = sizeBytes,
    sha256 = sha256,
    sourceLabel = sourceLabel
)

internal fun CitySnapshotEntity.toModel(): CityDataSnapshotMeta = CityDataSnapshotMeta(
    versionId = versionId,
    fileName = fileName,
    createdAtMillis = createdAtMillis,
    cityCount = cityCount,
    sizeBytes = sizeBytes,
    sha256 = sha256,
    sourceLabel = sourceLabel
)

internal fun CitySyncAttempt.toEntity(): CitySyncAttemptEntity = CitySyncAttemptEntity(
    id = id,
    startedAtMillis = startedAtMillis,
    finishedAtMillis = finishedAtMillis,
    trigger = trigger.name,
    result = result.name,
    cityCount = cityCount,
    createdSnapshot = createdSnapshot,
    elapsedMillis = elapsedMillis,
    errorMessage = errorMessage,
    versionId = versionId,
    fileName = fileName
)

internal fun CitySyncAttemptEntity.toModel(): CitySyncAttempt = CitySyncAttempt(
    id = id,
    startedAtMillis = startedAtMillis,
    finishedAtMillis = finishedAtMillis,
    trigger = CitySyncTrigger.entries.firstOrNull { it.name == trigger } ?: CitySyncTrigger.MANUAL,
    result = CitySyncResult.entries.firstOrNull { it.name == result } ?: CitySyncResult.FAILED,
    cityCount = cityCount,
    createdSnapshot = createdSnapshot,
    elapsedMillis = elapsedMillis,
    errorMessage = errorMessage,
    versionId = versionId,
    fileName = fileName
)
