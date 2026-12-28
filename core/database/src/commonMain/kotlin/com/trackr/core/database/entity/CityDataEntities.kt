package com.trackr.core.database.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 已拉取的城市数据快照元数据（库版本 7）。
 *
 * 快照本体（城市列表 JSON）在 App 私有目录 `city_snapshots/<fileName>`，这里只记版本、大小与校验和；
 * 随包基线不入表、永不修改。
 */
@Entity(tableName = "city_snapshot")
data class CitySnapshotEntity(
    @PrimaryKey val versionId: String,
    val fileName: String,
    val createdAtMillis: Long,
    val cityCount: Int,
    val sizeBytes: Long,
    val sha256: String,
    val sourceLabel: String
)

/**
 * 每次城市数据同步尝试的记录（库版本 7）：手动 / 定时 / 前台补齐；成功 / 失败 / 未变化。
 * 仅保留最近若干条（见 `CityUpdateDefaults.MAX_RETAINED_ATTEMPTS`），错误信息已脱敏，不含 Token / 签名 / Cookie。
 */
@Entity(tableName = "city_sync_attempt", indices = [Index("startedAtMillis")])
data class CitySyncAttemptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedAtMillis: Long,
    val finishedAtMillis: Long,
    val trigger: String,
    val result: String,
    val cityCount: Int,
    val createdSnapshot: Boolean,
    val elapsedMillis: Long,
    val errorMessage: String?,
    val versionId: String?,
    val fileName: String?
)
