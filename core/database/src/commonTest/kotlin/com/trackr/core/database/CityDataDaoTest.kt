package com.trackr.core.database

import com.trackr.core.database.entity.CitySnapshotEntity
import com.trackr.core.database.entity.CitySyncAttemptEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 城市快照元数据 / 同步记录表在内存库上的读写、排序、替换与裁剪（Android 主机 + iOS 模拟器） */
class CityDataDaoTest : PlatformDatabaseTest() {

    private lateinit var db: TrackrDatabase

    @kotlin.test.BeforeTest
    fun setUp() {
        db = createTestDatabase()
    }

    @kotlin.test.AfterTest
    fun tearDown() {
        db.close()
    }

    private fun snapshot(
        versionId: String,
        createdAtMillis: Long,
        cityCount: Int = 2,
        sha256: String = versionId.hashCode().toString().padStart(64, '0').take(64)
    ) = CitySnapshotEntity(
        versionId = versionId,
        fileName = "city_snapshot_$versionId.json",
        createdAtMillis = createdAtMillis,
        cityCount = cityCount,
        sizeBytes = 512L,
        sha256 = sha256,
        sourceLabel = "Trackr 数据源协议 v1 · example.com"
    )

    private fun attempt(startedAtMillis: Long, result: String = "SUCCESS") = CitySyncAttemptEntity(
        startedAtMillis = startedAtMillis,
        finishedAtMillis = startedAtMillis + 10L,
        trigger = "SCHEDULED",
        result = result,
        cityCount = 2,
        createdSnapshot = result == "SUCCESS",
        elapsedMillis = 10L,
        errorMessage = if (result == "FAILED") "网络错误" else null,
        versionId = if (result == "SUCCESS") "snap-$startedAtMillis" else null,
        fileName = if (result == "SUCCESS") "city_snapshot_snap-$startedAtMillis.json" else null
    )

    @Test
    fun snapshots_upsert_andOrderNewestFirst() = runTest {
        val dao = db.cityData()
        assertTrue(dao.getSnapshots().isEmpty())

        dao.upsertSnapshot(snapshot("snap-a", createdAtMillis = 100L))
        dao.upsertSnapshot(snapshot("snap-c", createdAtMillis = 300L))
        dao.upsertSnapshot(snapshot("snap-b", createdAtMillis = 200L))
        assertEquals(listOf("snap-c", "snap-b", "snap-a"), dao.getSnapshots().map { it.versionId })
        // 观察查询同样按时间倒序
        assertEquals(listOf("snap-c", "snap-b", "snap-a"), dao.observeSnapshots().first().map { it.versionId })

        // 同一 versionId 再写：替换元数据而不是多出一条
        dao.upsertSnapshot(snapshot("snap-b", createdAtMillis = 200L, cityCount = 9))
        assertEquals(3, dao.getSnapshots().size)
        assertEquals(9, dao.findSnapshot("snap-b")?.cityCount)

        dao.deleteSnapshot("snap-b")
        assertNull(dao.findSnapshot("snap-b"))
        assertEquals(listOf("snap-c", "snap-a"), dao.getSnapshots().map { it.versionId })
    }

    @Test
    fun attempts_insert_ordering_limit_andTrim() = runTest {
        val dao = db.cityData()
        assertTrue(dao.getAttempts(10).isEmpty())

        // 同一时间开始的两条按 id 倒序；整体按 startedAtMillis 倒序
        dao.insertAttempt(attempt(100L, "SUCCESS"))
        dao.insertAttempt(attempt(300L, "FAILED"))
        dao.insertAttempt(attempt(200L, "UNCHANGED"))
        dao.insertAttempt(attempt(300L, "SUCCESS"))

        val all = dao.getAttempts(10)
        assertEquals(4, all.size)
        assertEquals(listOf(300L, 300L, 200L, 100L), all.map { it.startedAtMillis })
        assertTrue(all[0].id > all[1].id)
        assertEquals("网络错误", all.first { it.result == "FAILED" }.errorMessage)

        assertEquals(2, dao.getAttempts(2).size)
        assertEquals(listOf(300L, 300L), dao.getAttempts(2).map { it.startedAtMillis })

        // 只保留最新 keep 条
        dao.trimAttempts(2)
        val kept = dao.getAttempts(10)
        assertEquals(2, kept.size)
        assertEquals(listOf(300L, 300L), kept.map { it.startedAtMillis })
        assertEquals(setOf("FAILED", "SUCCESS"), kept.map { it.result }.toSet())

        // 保留数量大于总数时不删
        dao.trimAttempts(50)
        assertEquals(2, dao.getAttempts(10).size)
    }
}
