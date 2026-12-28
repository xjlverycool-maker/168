package com.trackr.core.data.repository

import com.trackr.core.model.CityDataSnapshotMeta
import com.trackr.core.model.CityDataVersionInfo
import com.trackr.core.model.CityDataSourceInfo
import com.trackr.core.model.CitySyncAttempt
import com.trackr.core.model.CitySyncTrigger
import com.trackr.core.model.CityUpdateSettings
import com.trackr.core.model.TransitCity
import kotlinx.coroutines.flow.StateFlow

/**
 * 城市数据仓库（城市数据更新中心）：城市选择器与所有读取城市列表的业务都经它取当前生效数据。
 *
 * 数据分层：
 * - 随包基线（只读，永不修改）；
 * - 远端快照（App 私有目录中的独立版本文件 + Room 元数据）；
 * - 当前生效版本（基线或某个快照），默认自动采用最新有效快照；用户手动选择后持久化，后续新快照只提示不覆盖。
 *
 * 变更通知：[activeCities] / [activeVersion] / [snapshots] / [attempts] / [settings] / [isSyncing] 均为 StateFlow，
 * 切换版本或同步完成会立即发射新值，城市选择器据此刷新。
 */
interface CityRepository {
    /** 当前生效的城市列表（城市选择器、定位匹配等只读它） */
    val activeCities: StateFlow<List<TransitCity>>

    /** 当前生效版本描述（内置基线或某个快照） */
    val activeVersion: StateFlow<CityDataVersionInfo>

    /** 当前配置的远端数据源描述（未配置 / 协议 v1 主机 / 本地规则名；不含任何敏感信息） */
    val sourceInfo: StateFlow<CityDataSourceInfo>

    /** 已拉取快照列表（新→旧） */
    val snapshots: StateFlow<List<CityDataSnapshotMeta>>

    /** 最近同步尝试记录（新→旧） */
    val attempts: StateFlow<List<CitySyncAttempt>>

    /** 自动更新设置与持久化状态（开关、间隔、生效版本、最近成功时间、下次计划时间、新版本提示） */
    val settings: StateFlow<CityUpdateSettings>

    /** 是否有同步（手动或后台）正在进行 */
    val isSyncing: StateFlow<Boolean>

    /**
     * 当前生效城市列表的新鲜度（与 [RealtimeRepository.cacheFreshness] 同一套 SWR 语义）：
     * - 来自内置基线 / 本地快照 / `remote_cache` 磁盘目录时 `fromCache = true`，`fetchedAtMillis` 为对应抓取时间
     *   （内置基线为 0，界面不显示「更新于…」）；
     * - 远端同步成功并切到新目录后变为 `fromCache = false` 并带新的墙钟时间；
     * - 同步失败保留旧值与原新鲜度，不把旧目录标成新鲜。
     */
    val cacheFreshness: StateFlow<CacheFreshness> get() = NoCacheFreshness

    /** 读取持久化状态并恢复当前生效数据（幂等；页面 / 应用启动时调用） */
    suspend fun ensureLoaded()

    /** 重新从 DataStore / Room / 快照文件加载状态（回到前台或配置变化后刷新） */
    suspend fun refreshFromStorage()

    /** 自动更新总开关；开启 / 关闭时同步更新平台周期任务 */
    suspend fun setAutoSyncEnabled(enabled: Boolean)

    /** 设置同步间隔（夹到允许范围并返回实际值）；自动开启时重排周期任务 */
    suspend fun setSyncIntervalMinutes(minutes: Int): Int

    /**
     * 立即同步一次（手动或平台后台触发）；始终可用，不受自动开关影响。
     * 与后台同步用同一把互斥锁串行，不会并发重复写入；失败 / 超时 / 非法数据保留当前生效数据与旧快照。
     */
    suspend fun syncNow(trigger: CitySyncTrigger = CitySyncTrigger.MANUAL): CitySyncAttempt

    /**
     * 前台到期补齐：仅在自动同步开启、且距上次尝试超过当前间隔时执行一次。
     * 已有同步在进行时直接跳过并返回 null（不等待、不并发）。
     */
    suspend fun checkCatchUp(): CitySyncAttempt?

    /** 使用指定历史快照（手动选择持久化，后续新快照不静默覆盖） */
    suspend fun useSnapshot(versionId: String): Result<CityDataVersionInfo>

    /** 回滚到内置基线（手动选择持久化） */
    suspend fun useBaseline(): Result<CityDataVersionInfo>

    /** 读取某份快照的 JSON 原文（导出 / 分享用）；不可用时返回 null */
    suspend fun readSnapshotContent(versionId: String): String?
}
