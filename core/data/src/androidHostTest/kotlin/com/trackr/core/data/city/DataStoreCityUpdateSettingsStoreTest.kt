package com.trackr.core.data.city

import androidx.datastore.preferences.core.Preferences
import com.trackr.core.datastore.createPreferencesDataStore
import com.trackr.core.model.CityUpdateSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.nio.file.Files

/** 城市更新设置用独立 DataStore Preferences 持久化：字段读写一致、间隔夹紧、重启后能恢复。 */
@RunWith(RobolectricTestRunner::class)
class DataStoreCityUpdateSettingsStoreTest {

    private fun tempDir(): File = Files.createTempDirectory("trackr-city-settings").toFile()

    private fun newScope() = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private suspend fun CoroutineScope.close() {
        coroutineContext[Job]?.cancelAndJoin()
    }

    @Test
    fun defaultSettings_whenFileEmpty() = runBlocking {
        val dir = tempDir()
        val scope = newScope()
        try {
            val store = DataStoreCityUpdateSettingsStore(
                createPreferencesDataStore(File(dir, "trackr_city_update.preferences_pb").absolutePath, scope)
            )
            assertEquals(CityUpdateSettings(), store.load())
        } finally {
            scope.close()
            dir.deleteRecursively()
        }
    }

    @Test
    fun saveThenReopen_restoresAllFields() = runBlocking {
        val dir = tempDir()
        val path = File(dir, "trackr_city_update.preferences_pb").absolutePath
        val saved = CityUpdateSettings(
            autoSyncEnabled = true,
            intervalMinutes = 180,
            activeVersionId = "snap-1000-abcd1234",
            manualSelection = true,
            lastAttemptAtMillis = 1_000L,
            lastSuccessAtMillis = 900L,
            nextScheduledAtMillis = 2_000L,
            pendingVersionId = "snap-1100-ffff0000"
        )
        var scope = newScope()
        try {
            val store = DataStoreCityUpdateSettingsStore(createPreferencesDataStore(path, scope))
            store.save(saved)
            assertEquals(saved, store.load())

            // 间隔低于最小值 / 高于上限时夹到允许范围
            store.save(saved.copy(intervalMinutes = 5))
            assertEquals(15, store.load().intervalMinutes)
            store.save(saved.copy(intervalMinutes = 999_999))
            assertEquals(7 * 24 * 60, store.load().intervalMinutes)

            // 恢复原值并模拟重启：取消旧 DataStore 作用域后重新打开同一文件
            store.save(saved)
            scope.close()
            scope = newScope()
            val reopened = DataStoreCityUpdateSettingsStore(createPreferencesDataStore(path, scope))
            assertEquals(saved, reopened.load())

            // 清空 pendingVersionId 后重启仍为 null（键被移除而不是留空串）
            reopened.save(saved.copy(pendingVersionId = null, manualSelection = false))
            scope.close()
            scope = newScope()
            val again = DataStoreCityUpdateSettingsStore(createPreferencesDataStore(path, scope)).load()
            assertNull(again.pendingVersionId)
            assertEquals(false, again.manualSelection)
            assertEquals(saved.activeVersionId, again.activeVersionId)
        } finally {
            scope.close()
            dir.deleteRecursively()
        }
    }
}
