package com.trackr.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.trackr.core.database.entity.CitySnapshotEntity
import com.trackr.core.database.entity.CitySyncAttemptEntity
import kotlinx.coroutines.flow.Flow

/** 城市数据快照元数据与同步记录（库版本 7） */
@Dao
interface CityDataDao {
    @Query("SELECT * FROM city_snapshot ORDER BY createdAtMillis DESC, versionId DESC")
    suspend fun getSnapshots(): List<CitySnapshotEntity>

    @Query("SELECT * FROM city_snapshot ORDER BY createdAtMillis DESC, versionId DESC")
    fun observeSnapshots(): Flow<List<CitySnapshotEntity>>

    @Query("SELECT * FROM city_snapshot WHERE versionId = :versionId LIMIT 1")
    suspend fun findSnapshot(versionId: String): CitySnapshotEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSnapshot(snapshot: CitySnapshotEntity)

    @Query("DELETE FROM city_snapshot WHERE versionId = :versionId")
    suspend fun deleteSnapshot(versionId: String)

    @Query("SELECT * FROM city_sync_attempt ORDER BY startedAtMillis DESC, id DESC LIMIT :limit")
    suspend fun getAttempts(limit: Int): List<CitySyncAttemptEntity>

    @Query("SELECT * FROM city_sync_attempt ORDER BY startedAtMillis DESC, id DESC LIMIT :limit")
    fun observeAttempts(limit: Int): Flow<List<CitySyncAttemptEntity>>

    @Insert
    suspend fun insertAttempt(attempt: CitySyncAttemptEntity): Long

    @Query(
        "DELETE FROM city_sync_attempt WHERE id NOT IN (" +
            "SELECT id FROM city_sync_attempt ORDER BY startedAtMillis DESC, id DESC LIMIT :keep)"
    )
    suspend fun trimAttempts(keep: Int)
}
