package com.trackr.core.data.local

import android.content.Context
import androidx.room.Room
import com.trackr.core.database.TrackrDatabase
import com.trackr.core.database.TrackrDatabaseConstructor
import com.trackr.core.database.buildTrackrDatabase
import com.trackr.core.database.entity.RemoteCacheEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * `RoomRemoteCacheStore` 的读写、分类裁剪、定期清理与统计（Robolectric + 临时库文件）。
 */
@RunWith(RobolectricTestRunner::class)
class RemoteCacheStoreTest {

    private lateinit var context: Context
    private lateinit var dbFile: File
    private var db: TrackrDatabase? = null

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        dbFile = context.getDatabasePath("remote-cache-store-test.db")
        dbFile.parentFile?.mkdirs()
        deleteDbFiles()
    }

    @After
    fun tearDown() {
        db?.close()
        deleteDbFiles()
    }

    private fun deleteDbFiles() {
        listOf("", "-wal", "-shm", "-journal").forEach { File(dbFile.path + it).delete() }
    }

    private fun openDatabase(): TrackrDatabase =
        Room.databaseBuilder<TrackrDatabase>(
            context = context,
            name = dbFile.absolutePath,
            factory = { TrackrDatabaseConstructor.initialize() }
        ).buildTrackrDatabase().also { db = it }

    @Test
    fun writeReadOverwriteAndDelete() = runBlocking {
        val store = RoomRemoteCacheStore(openDatabase().remoteCache()) { 1_000L }
        assertNull(store.read("k"))

        store.write("k", RemoteCacheCategory.CITY_LIST, "[1]", fetchedAtMillis = 100L)
        assertEquals(RemoteCacheRecord("[1]", 100L), store.read("k"))

        store.write("k", RemoteCacheCategory.CITY_LIST, "[1,2]", fetchedAtMillis = 200L)
        assertEquals(RemoteCacheRecord("[1,2]", 200L), store.read("k"))

        store.delete("k")
        assertNull(store.read("k"))
    }

    @Test
    fun write_prunesCategoryBeyondCap_andKeepsOtherCategories() = runBlocking {
        val store = RoomRemoteCacheStore(
            dao = openDatabase().remoteCache(),
            nowMillis = { 1_000L },
            maxEntriesPerCategory = 2
        )
        store.write("a", RemoteCacheCategory.CITY_LINES, "[1]", fetchedAtMillis = 100L)
        store.write("b", RemoteCacheCategory.CITY_LINES, "[2]", fetchedAtMillis = 200L)
        store.write("c", RemoteCacheCategory.CITY_LINES, "[3]", fetchedAtMillis = 300L)

        // 只保留最新的 2 条（按 fetchedAt 倒序）
        assertNull(store.read("a"))
        assertEquals("[2]", store.read("b")?.payloadJson)
        assertEquals("[3]", store.read("c")?.payloadJson)

        // 别的分类不受影响
        store.write("other", RemoteCacheCategory.CITY_LIST, "[9]", fetchedAtMillis = 50L)
        assertEquals("[9]", store.read("other")?.payloadJson)
    }

    @Test
    fun periodicPrune_dropsEntriesOlderThanMaxAge() = runBlocking {
        val db = openDatabase()
        val dao = db.remoteCache()
        dao.upsert(RemoteCacheEntity("old", RemoteCacheCategory.CITY_LINES.name, "[]", fetchedAt = 0L, sizeBytes = 2))
        val store = RoomRemoteCacheStore(
            dao = dao,
            nowMillis = { 10_000L },
            maxEntriesPerCategory = 0,
            maxAgeMillis = 1_000L
        )

        repeat(RoomRemoteCacheStore.PRUNE_EVERY_WRITES - 1) { i ->
            store.write("k$i", RemoteCacheCategory.CITY_LINES, "[]", fetchedAtMillis = 9_000L + i)
        }
        assertEquals("[]", store.read("old")?.payloadJson)

        // 第 PRUNE_EVERY_WRITES 次写入顺带清掉 fetchedAt < now - maxAge 的条目（9000）
        store.write("last", RemoteCacheCategory.CITY_LINES, "[]", fetchedAtMillis = 9_999L)
        assertNull(store.read("old"))
        assertEquals("[]", store.read("k0")?.payloadJson)
    }

    @Test
    fun stats_aggregatesKnownCategories_andIgnoresUnknownRows() = runBlocking {
        val db = openDatabase()
        val store = RoomRemoteCacheStore(db.remoteCache()) { 1_000L }
        store.write("a", RemoteCacheCategory.CITY_LINES, "[1]", fetchedAtMillis = 100L)
        store.write("b", RemoteCacheCategory.CITY_LINES, "[12345]", fetchedAtMillis = 200L)
        store.write("c", RemoteCacheCategory.CITY_LIST, "[2]", fetchedAtMillis = 300L)
        // 未来版本写入的未知分类：不参与统计，也不影响其它分类
        db.remoteCache().upsert(
            RemoteCacheEntity("future", "FUTURE_CATEGORY", "[]", fetchedAt = 1L, sizeBytes = 2)
        )

        val stats = store.stats().associateBy { it.category }
        assertEquals(setOf(RemoteCacheCategory.CITY_LINES, RemoteCacheCategory.CITY_LIST), stats.keys)
        val lines = stats.getValue(RemoteCacheCategory.CITY_LINES)
        assertEquals(2, lines.count)
        assertEquals(10L, lines.totalBytes)
        assertEquals(100L, lines.oldestFetchedAtMillis)
        assertEquals(1, stats.getValue(RemoteCacheCategory.CITY_LIST).count)

        store.clearCategory(RemoteCacheCategory.CITY_LINES)
        assertTrue(store.stats().none { it.category == RemoteCacheCategory.CITY_LINES })
        assertTrue(store.read("a") == null && store.read("b") == null)
        assertEquals("[2]", store.read("c")?.payloadJson)
    }
}
