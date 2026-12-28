package com.trackr.core.data.city

import com.trackr.core.data.local.NoRemoteCacheStore
import com.trackr.core.data.local.RemoteCacheCategory
import com.trackr.core.data.local.RemoteCacheStore
import com.trackr.core.data.repository.CacheFreshness
import com.trackr.core.data.repository.CityRepository
import com.trackr.core.domain.platform.MonotonicClock
import com.trackr.core.domain.platform.ProcessMonotonicClock
import com.trackr.core.model.CITY_DATA_BASELINE_VERSION_ID
import com.trackr.core.model.CityBaseline
import com.trackr.core.model.CityCatalogValidator
import com.trackr.core.model.CityDataEntry
import com.trackr.core.model.CityDataSnapshotCodec
import com.trackr.core.model.CityDataSnapshotMeta
import com.trackr.core.model.CityDataVersionInfo
import com.trackr.core.model.CityDataSourceInfo
import com.trackr.core.model.CitySyncAttempt
import com.trackr.core.model.CitySyncResult
import com.trackr.core.model.CitySyncTrigger
import com.trackr.core.model.CityUpdateDefaults
import com.trackr.core.model.CityUpdateSettings
import com.trackr.core.model.TransitCity
import com.trackr.core.network.remote.common.NetworkErrors
import com.trackr.core.network.remote.common.StaleWhileRevalidateCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock

/**
 * [CityRepository] 的默认实现：基线与快照的分层、同步尝试记录、手动版本选择与保留策略都在这里。
 *
 * - 随包基线来自 [CityBaseline]（只读，不写文件、不入库）；
 * - 快照文件走 [CitySnapshotFileStore]（临时文件 + 原子替换，App 私有目录），元数据与记录走 [CityDataMetaStore]（Room）；
 * - 设置（自动开关、间隔、生效版本、最近同步时间等）走 [CityUpdateSettingsStore]（DataStore Preferences）；
 * - 所有状态变更共用同一把 [Mutex]：手动同步与后台同步互斥，切换版本 / 改开关也不会与写入交叉。
 *
 * SWR 体系（与 [com.trackr.core.data.repository.DefaultRealtimeRepository] 的城市列表 / 全城线路同一套）：
 * - 每次成功拉取的远端城市目录都写入 `remote_cache`（[RemoteCacheCategory.CITY_LIST]）并放进内存
 *   [StaleWhileRevalidateCache]（新鲜 24 小时、7 天内可返回旧值）；
 * - [cacheFreshness] 对外发布当前生效列表的新鲜度：内置基线 / 本地快照 / 离线目录为 `fromCache = true`，
 *   同步成功切到新目录（或确认远端未变化）后为 `fromCache = false`；
 * - 传入 [swrScope] 且开启自动更新时，[ensureLoaded] / [refreshFromStorage] 发现目录已过新鲜期（> 24 小时）
 *   会先返回旧目录，再在后台经同一套同步流程刷新（与手动 / 定时同步共用互斥锁，失败静默保留旧值与旧新鲜度）。
 *
 * @param remoteCacheStore 静态数据磁盘缓存（城市目录镜像）；默认没有（旧存储模式 / 测试）
 * @param swrScope 后台 SWR 刷新使用的作用域；不传时不自动后台刷新（测试 / 旧装配）
 * @param monotonicClock SWR 内存缓存计算新鲜度用的单调时钟；测试可注入
 */
class DefaultCityRepository(
    private val metaStore: CityDataMetaStore,
    private val snapshotStore: CitySnapshotStore,
    private val settingsStore: CityUpdateSettingsStore,
    private val remote: CityRemoteDataSource,
    private val scheduler: CitySyncScheduler = CitySyncScheduler.Noop,
    private val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val baselineEntries: () -> List<CityDataEntry> = { CityBaseline.entries },
    private val remoteCacheStore: RemoteCacheStore = NoRemoteCacheStore,
    private val swrScope: CoroutineScope? = null,
    monotonicClock: MonotonicClock = ProcessMonotonicClock
) : CityRepository {

    private val mutex = Mutex()

    /**
     * 城市目录 SWR 内存缓存（新鲜 24 小时 / 7 天内可返回旧值）。
     * 值类型为远端目录条目列表，与快照文件同一份 JSON 编码；后台刷新走 [revalidateCatalogLocked]。
     */
    private val catalogCache = StaleWhileRevalidateCache<String, List<CityDataEntry>>(
        freshTtlMillis = CATALOG_FRESH_MS,
        staleTtlMillis = CATALOG_STALE_MS,
        maxEntries = 4,
        scope = swrScope ?: CoroutineScope(SupervisorJob() + Dispatchers.Default),
        clock = monotonicClock,
        wallClock = clock,
        cacheable = { it.isNotEmpty() }
    )

    /** 最近一次同步成功拉到的目录（[performSyncLocked] 内写、后台 SWR 刷新读取；受 [mutex] 保护） */
    private var lastFetchedCatalog: List<CityDataEntry>? = null

    private val _activeCities = MutableStateFlow(baselineEntries().map { it.toTransitCity() })
    override val activeCities: StateFlow<List<TransitCity>> = _activeCities.asStateFlow()

    private val _activeVersion = MutableStateFlow(CityDataVersionInfo())
    override val activeVersion: StateFlow<CityDataVersionInfo> = _activeVersion.asStateFlow()

    private val _sourceInfo = MutableStateFlow(CityDataSourceInfo())
    override val sourceInfo: StateFlow<CityDataSourceInfo> = _sourceInfo.asStateFlow()

    private val _snapshots = MutableStateFlow<List<CityDataSnapshotMeta>>(emptyList())
    override val snapshots: StateFlow<List<CityDataSnapshotMeta>> = _snapshots.asStateFlow()

    private val _attempts = MutableStateFlow<List<CitySyncAttempt>>(emptyList())
    override val attempts: StateFlow<List<CitySyncAttempt>> = _attempts.asStateFlow()

    private val _settings = MutableStateFlow(CityUpdateSettings())
    override val settings: StateFlow<CityUpdateSettings> = _settings.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    override val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    /** 当前生效城市列表的新鲜度（初始为内置基线的值：fromCache = true、时间戳 0 不显示「更新于…」） */
    private val _cacheFreshness = MutableStateFlow(CacheFreshness(fromCache = true, fetchedAtMillis = 0L))
    override val cacheFreshness: StateFlow<CacheFreshness> = _cacheFreshness.asStateFlow()

    private var loaded = false

    override suspend fun ensureLoaded() {
        mutex.withLock { if (!loaded) reloadLocked() }
        maybeRevalidateCatalogInBackground()
    }

    override suspend fun refreshFromStorage() {
        mutex.withLock { reloadLocked() }
        maybeRevalidateCatalogInBackground()
    }

    override suspend fun setAutoSyncEnabled(enabled: Boolean) {
        mutex.withLock {
            ensureLoadedLocked()
            val current = _settings.value
            val now = clock()
            val updated = current.copy(
                autoSyncEnabled = enabled,
                nextScheduledAtMillis = if (enabled) now + current.intervalMinutes * 60_000L else 0L
            )
            persistSettingsLocked(updated)
            scheduler.apply(enabled, updated.intervalMinutes)
        }
    }

    override suspend fun setSyncIntervalMinutes(minutes: Int): Int {
        val clamped = normalizeCitySyncInterval(minutes)
        mutex.withLock {
            ensureLoadedLocked()
            val current = _settings.value
            val now = clock()
            val updated = current.copy(
                intervalMinutes = clamped,
                nextScheduledAtMillis = if (current.autoSyncEnabled) now + clamped * 60_000L else 0L
            )
            persistSettingsLocked(updated)
            scheduler.apply(updated.autoSyncEnabled, clamped)
        }
        return clamped
    }

    override suspend fun syncNow(trigger: CitySyncTrigger): CitySyncAttempt = mutex.withLock {
        ensureLoadedLocked()
        performSyncLocked(trigger)
    }

    override suspend fun checkCatchUp(): CitySyncAttempt? {
        // 已经有同步在跑：直接跳过，不排队、不并发写入
        if (!mutex.tryLock()) return null
        try {
            ensureLoadedLocked()
            val current = _settings.value
            if (!current.autoSyncEnabled) return null
            val now = clock()
            val intervalMillis = current.intervalMinutes * 60_000L
            val last = current.lastAttemptAtMillis
            if (last > 0L && now - last < intervalMillis) return null
            return performSyncLocked(CitySyncTrigger.FOREGROUND_CATCHUP)
        } finally {
            mutex.unlock()
        }
    }

    override suspend fun useSnapshot(versionId: String): Result<CityDataVersionInfo> = mutex.withLock {
        ensureLoadedLocked()
        val meta = metaStore.snapshot(versionId)
            ?: return@withLock Result.failure(IllegalArgumentException("快照不存在或已被清理"))
        val text = snapshotStore.read(meta.fileName).getOrElse {
            return@withLock Result.failure(IllegalArgumentException("快照文件不可读取，已保留当前生效数据"))
        }
        val entries = runCatching { CityDataSnapshotCodec.decode(text) }.getOrElse {
            return@withLock Result.failure(IllegalArgumentException("快照文件已损坏，已保留当前生效数据"))
        }
        val validated = CityCatalogValidator.validate(entries).getOrElse {
            return@withLock Result.failure(IllegalArgumentException("快照校验未通过：${it.message}"))
        }
        updateActiveLocked(meta.versionId, validated, meta)
        _cacheFreshness.value = CacheFreshness(fromCache = true, fetchedAtMillis = meta.createdAtMillis)
        seedCatalogCacheLocked(validated, meta.createdAtMillis)
        persistSettingsLocked(
            _settings.value.copy(
                activeVersionId = meta.versionId,
                manualSelection = true,
                pendingVersionId = null
            )
        )
        Result.success(_activeVersion.value)
    }

    override suspend fun useBaseline(): Result<CityDataVersionInfo> = mutex.withLock {
        ensureLoadedLocked()
        val entries = baselineEntries()
        _activeVersion.value = CityDataVersionInfo()
        _activeCities.value = entries.map { it.toTransitCity() }
        _cacheFreshness.value = CacheFreshness(fromCache = true, fetchedAtMillis = 0L)
        catalogCache.invalidate(CATALOG_CACHE_KEY)
        // 用户手动回滚到基线后，如果已经存在快照，只提示有新版本，不自动覆盖基线
        val newest = _snapshots.value.firstOrNull()?.versionId
        persistSettingsLocked(
            _settings.value.copy(
                activeVersionId = CITY_DATA_BASELINE_VERSION_ID,
                manualSelection = true,
                pendingVersionId = newest?.takeIf { it != CITY_DATA_BASELINE_VERSION_ID }
            )
        )
        Result.success(_activeVersion.value)
    }

    override suspend fun readSnapshotContent(versionId: String): String? {
        val meta = runCatching { metaStore.snapshot(versionId) }.getOrNull() ?: return null
        return snapshotStore.read(meta.fileName).getOrNull()
    }

    // ---- 内部实现（都在 mutex 内调用） ----

    private suspend fun ensureLoadedLocked() {
        if (!loaded) reloadLocked()
    }

    private suspend fun reloadLocked() {
        val stored = settingsStore.load()
        var current = stored.copy(intervalMinutes = normalizeCitySyncInterval(stored.intervalMinutes))
        val snapshotList = metaStore.snapshots()
        val attemptList = metaStore.attempts(CityUpdateDefaults.MAX_RETAINED_ATTEMPTS)

        var activeId = current.activeVersionId.ifBlank { CITY_DATA_BASELINE_VERSION_ID }
        var activeEntries = baselineEntries()
        var versionInfo = CityDataVersionInfo()
        var freshness = CacheFreshness(fromCache = true, fetchedAtMillis = 0L)

        if (activeId != CITY_DATA_BASELINE_VERSION_ID) {
            val meta = snapshotList.firstOrNull { it.versionId == activeId }
            val restored = meta?.let { restoreSnapshot(it) }
            if (meta != null && restored != null) {
                activeEntries = restored
                versionInfo = CityDataVersionInfo(
                    id = meta.versionId,
                    isBaseline = false,
                    label = snapshotLabel(meta),
                    snapshot = meta
                )
                freshness = CacheFreshness(fromCache = true, fetchedAtMillis = meta.createdAtMillis)
            } else {
                // 生效快照不存在或损坏：先用 remote_cache 里的离线目录兜底（7 天内），没有才退回内置基线。
                // 用户手动选定基线的场景（manualSelection = true）尊重用户选择，不拿离线目录覆盖。
                val offline = if (current.manualSelection) null else readOfflineCatalogLocked()
                if (offline != null) {
                    activeEntries = offline.entries
                    versionInfo = CityDataVersionInfo(
                        id = OFFLINE_CACHE_VERSION_ID,
                        isBaseline = false,
                        label = OFFLINE_CACHE_LABEL,
                        snapshot = null
                    )
                    freshness = CacheFreshness(fromCache = true, fetchedAtMillis = offline.fetchedAtMillis)
                } else {
                    activeId = CITY_DATA_BASELINE_VERSION_ID
                }
            }
        }

        val pending = current.pendingVersionId?.takeIf { id ->
            id != activeId && snapshotList.any { it.versionId == id }
        }
        current = current.copy(activeVersionId = activeId, pendingVersionId = pending)
        if (current != stored) runCatching { settingsStore.save(current) }.let { }

        loaded = true
        _settings.value = current
        _snapshots.value = snapshotList
        _attempts.value = attemptList
        _activeVersion.value = versionInfo
        _activeCities.value = activeEntries.map { it.toTransitCity() }
        _cacheFreshness.value = freshness
        seedCatalogCacheLocked(activeEntries, freshness.fetchedAtMillis)
        _sourceInfo.value = remote.sourceInfo()
        // 恢复已开启的自动同步周期任务（进程重启 / 应用升级后 WorkManager 任务可能不在）
        runCatching { scheduler.apply(current.autoSyncEnabled, current.intervalMinutes) }.let { }
    }

    /** SWR 内存缓存与当前生效目录对齐：基线（时间戳 0）或超过 7 天的旧目录直接清掉；否则按剩余寿命放入 */
    private fun seedCatalogCacheLocked(entries: List<CityDataEntry>, fetchedAtMillis: Long) {
        if (fetchedAtMillis <= 0L || entries.isEmpty()) {
            catalogCache.invalidate(CATALOG_CACHE_KEY)
            return
        }
        val age = (clock() - fetchedAtMillis).coerceAtLeast(0L)
        if (age >= CATALOG_STALE_MS) {
            catalogCache.invalidate(CATALOG_CACHE_KEY)
            return
        }
        catalogCache.put(
            key = CATALOG_CACHE_KEY,
            value = entries,
            freshForMillis = (CATALOG_FRESH_MS - age).coerceAtLeast(0L),
            usableForMillis = CATALOG_STALE_MS - age,
            fetchedAtMillis = fetchedAtMillis
        )
    }

    private class OfflineCatalog(val entries: List<CityDataEntry>, val fetchedAtMillis: Long)

    /** 读 `remote_cache` 里的离线城市目录（[RemoteCacheCategory.CITY_LIST]，7 天内有效）；不可用返回 null */
    private suspend fun readOfflineCatalogLocked(): OfflineCatalog? {
        val record = remoteCacheStore.read(CATALOG_CACHE_KEY) ?: return null
        val age = (clock() - record.fetchedAtMillis).coerceAtLeast(0L)
        if (age >= CATALOG_STALE_MS) return null
        val entries = runCatching { CityDataSnapshotCodec.decode(record.payloadJson) }.getOrNull() ?: return null
        val validated = CityCatalogValidator.validate(entries).getOrNull() ?: return null
        return OfflineCatalog(validated, record.fetchedAtMillis)
    }

    /**
     * Stale-while-revalidate：当前生效目录已过新鲜期（> 24 小时）时，先让调用方拿到旧目录，
     * 再在后台经同一套同步流程刷新。只在传入 [swrScope]、开启自动更新、远端已配置且用户未手动锁定版本时触发；
     * 失败静默，旧目录与旧新鲜度保留。
     */
    private fun maybeRevalidateCatalogInBackground() {
        val scope = swrScope ?: return
        val current = _settings.value
        if (!current.autoSyncEnabled || current.manualSelection) return
        if (!_sourceInfo.value.configured) return
        // 内置基线（时间戳 0）：没同步过或用户回滚过，不在这里自动联网，交给手动同步 / 前台到期补齐
        if (_cacheFreshness.value.fetchedAtMillis <= 0L) return
        val cached = catalogCache.getCached(CATALOG_CACHE_KEY) ?: return
        if (!cached.isStale) return
        scope.launch {
            try {
                catalogCache.get(CATALOG_CACHE_KEY) { revalidateCatalogLocked() }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // 后台刷新失败静默：旧目录保留到可返回寿命结束
            }
        }
    }

    /**
     * SWR 后台刷新的 loader：与手动 / 定时同步共用同一把 [mutex] 与同一套快照流程。
     * 已有同步在跑时直接返回空列表（不可缓存，不覆盖旧值）；刷新成功返回新拉到的目录条目。
     */
    private suspend fun revalidateCatalogLocked(): List<CityDataEntry> {
        if (!mutex.tryLock()) return emptyList()
        try {
            ensureLoadedLocked()
            val cached = catalogCache.getCached(CATALOG_CACHE_KEY)
            if (cached != null && !cached.isStale) return cached.value
            performSyncLocked(CitySyncTrigger.FOREGROUND_CATCHUP)
            return lastFetchedCatalog ?: emptyList()
        } finally {
            mutex.unlock()
        }
    }

    /** 读快照文件并校验；文件缺失、JSON 损坏、字段不合法或校验和不一致都返回 null */
    private suspend fun restoreSnapshot(meta: CityDataSnapshotMeta): List<CityDataEntry>? {
        val text = snapshotStore.read(meta.fileName).getOrNull() ?: return null
        if (snapshotStore.sha256Hex(text) != meta.sha256) return null
        val entries = runCatching { CityDataSnapshotCodec.decode(text) }.getOrNull() ?: return null
        return CityCatalogValidator.validate(entries).getOrNull()
    }

    private suspend fun performSyncLocked(trigger: CitySyncTrigger): CitySyncAttempt {
        val startedAt = clock()
        _isSyncing.value = true
        lastFetchedCatalog = null
        var resultKind = CitySyncResult.FAILED
        var cityCount = 0
        var createdSnapshot = false
        var errorMessage: String? = null
        var versionId: String? = null
        var fileName: String? = null
        var fetchedOk = false

        try {
            when (val fetched = remote.fetchCities()) {
                CityFetchResult.NotConfigured -> {
                    errorMessage = "未配置可用的远端城市数据源：请先在「我的 → 数据源」填写服务地址或导入规则"
                }
                is CityFetchResult.Failure -> {
                    errorMessage = fetched.message
                }
                is CityFetchResult.Success -> {
                    val validated = CityCatalogValidator.validate(fetched.entries)
                    if (validated.isFailure) {
                        errorMessage = "远端城市数据校验未通过：${validated.exceptionOrNull()?.message ?: "数据不合法"}"
                    } else {
                        val entries = validated.getOrThrow()
                        lastFetchedCatalog = entries
                        val content = CityDataSnapshotCodec.encode(entries)
                        val bytes = content.encodeToByteArray()
                        val digest = snapshotStore.sha256Hex(bytes)
                        val knownDigest = latestKnownDigestLocked()
                        if (digest == knownDigest) {
                            // 数据没有变化：只记一条「未变化」，不生成重复文件
                            resultKind = CitySyncResult.UNCHANGED
                            cityCount = entries.size
                            fetchedOk = true
                        } else {
                            val baseVersion = "snap-$startedAt-${digest.take(8)}"
                            var candidate = baseVersion
                            var suffix = 1
                            while (metaStore.snapshot(candidate) != null ||
                                snapshotStore.exists("city_snapshot_$candidate.json")
                            ) {
                                candidate = "$baseVersion-${suffix++}"
                            }
                            val snapshotFileName = "city_snapshot_$candidate.json"
                            val written = snapshotStore.write(snapshotFileName, content)
                                .getOrElse { throw IllegalStateException("快照文件写入失败：${it.message}") }
                            val meta = CityDataSnapshotMeta(
                                versionId = candidate,
                                fileName = snapshotFileName,
                                createdAtMillis = startedAt,
                                cityCount = entries.size,
                                sizeBytes = written.sizeBytes,
                                sha256 = digest,
                                sourceLabel = fetched.sourceLabel
                            )
                            metaStore.saveSnapshot(meta)

                            val current = _settings.value
                            val keepManual = current.manualSelection
                            if (!keepManual) {
                                updateActiveLocked(candidate, entries, meta)
                            }
                            val pending = if (keepManual) candidate else null
                            persistSettingsLocked(
                                _settings.value.copy(
                                    activeVersionId = if (keepManual) current.activeVersionId else candidate,
                                    pendingVersionId = pending
                                )
                            )
                            pruneSnapshotsLocked(
                                activeId = if (keepManual) current.activeVersionId else candidate,
                                pendingId = pending
                            )

                            resultKind = CitySyncResult.SUCCESS
                            cityCount = entries.size
                            createdSnapshot = true
                            versionId = candidate
                            fileName = snapshotFileName
                            fetchedOk = true
                        }
                    }
                }
            }
        } catch (ce: CancellationException) {
            _isSyncing.value = false
            throw ce
        } catch (e: Exception) {
            errorMessage = safeError(e)
        }

        val finished = clock()
        val elapsed = (finished - startedAt).coerceAtLeast(0L)
        var attempt = CitySyncAttempt(
            startedAtMillis = startedAt,
            finishedAtMillis = finished,
            trigger = trigger,
            result = resultKind,
            cityCount = cityCount,
            createdSnapshot = createdSnapshot,
            elapsedMillis = elapsed,
            errorMessage = errorMessage,
            versionId = versionId,
            fileName = fileName
        )
        attempt = runCatching { metaStore.addAttempt(attempt) }.getOrElse { attempt }
        runCatching {
            metaStore.trimAttempts(CityUpdateDefaults.MAX_RETAINED_ATTEMPTS)
            _attempts.value = metaStore.attempts(CityUpdateDefaults.MAX_RETAINED_ATTEMPTS)
        }.let { }
        val current = _settings.value
        val next = if (current.autoSyncEnabled) finished + current.intervalMinutes * 60_000L else 0L
        runCatching {
            persistSettingsLocked(
                current.copy(
                    lastAttemptAtMillis = finished,
                    lastSuccessAtMillis = if (fetchedOk) finished else current.lastSuccessAtMillis,
                    nextScheduledAtMillis = next
                )
            )
        }.let { }
        // 远端拉取成功（含「未变化」）：镜像到 SWR 内存缓存与 remote_cache 磁盘缓存；
        // 生效目录仍跟随远端（非手动锁定版本）时标成「非缓存」并带本次墙钟时间
        val fetchedEntries = if (fetchedOk) lastFetchedCatalog else null
        if (fetchedEntries != null) {
            persistCatalogCacheLocked(fetchedEntries, finished)
            if (!_settings.value.manualSelection) {
                _cacheFreshness.value = CacheFreshness(fromCache = false, fetchedAtMillis = finished)
            }
        }
        _isSyncing.value = false
        runCatching { _sourceInfo.value = remote.sourceInfo() }.let { }
        return attempt
    }

    /** 把成功拉到的城市目录写入 SWR 内存缓存（新鲜 24 小时）与 remote_cache（CITY_LIST 分类） */
    private suspend fun persistCatalogCacheLocked(entries: List<CityDataEntry>, fetchedAtMillis: Long) {
        val payload = CityDataSnapshotCodec.encode(entries)
        remoteCacheStore.write(CATALOG_CACHE_KEY, RemoteCacheCategory.CITY_LIST, payload, fetchedAtMillis)
        catalogCache.put(CATALOG_CACHE_KEY, entries, fetchedAtMillis = fetchedAtMillis)
    }

    private suspend fun latestKnownDigestLocked(): String {
        val newest = metaStore.snapshots().firstOrNull { snapshotStore.exists(it.fileName) }
        if (newest != null) return newest.sha256
        return snapshotStore.sha256Hex(CityDataSnapshotCodec.encode(baselineEntries()))
    }

    private suspend fun pruneSnapshotsLocked(activeId: String, pendingId: String?) {
        val all = metaStore.snapshots()
        val keep = HashSet<String>()
        all.take(CityUpdateDefaults.MAX_RETAINED_SNAPSHOTS).forEach { keep += it.versionId }
        if (activeId != CITY_DATA_BASELINE_VERSION_ID) keep += activeId
        pendingId?.let { keep += it }
        for (snapshot in all) {
            if (snapshot.versionId !in keep) {
                snapshotStore.delete(snapshot.fileName)
                metaStore.deleteSnapshot(snapshot.versionId)
            }
        }
        _snapshots.value = metaStore.snapshots()
    }

    private fun updateActiveLocked(
        versionId: String,
        entries: List<CityDataEntry>,
        meta: CityDataSnapshotMeta
    ) {
        _activeVersion.value = CityDataVersionInfo(
            id = versionId,
            isBaseline = false,
            label = snapshotLabel(meta),
            snapshot = meta
        )
        _activeCities.value = entries.map { it.toTransitCity() }
    }

    private suspend fun persistSettingsLocked(settings: CityUpdateSettings) {
        val normalized = settings.copy(intervalMinutes = normalizeCitySyncInterval(settings.intervalMinutes))
        settingsStore.save(normalized)
        _settings.value = normalized
    }

    private fun snapshotLabel(meta: CityDataSnapshotMeta): String = "快照 ${meta.shortChecksum}"

    /** 错误信息脱敏：去掉 URL query、常见敏感字段值，并截断长度（绝不写入 Token / 签名 / Cookie） */
    private fun safeError(error: Throwable?): String {
        val raw = error?.message?.trim().orEmpty()
        if (raw.isEmpty()) return error?.let { it::class.simpleName } ?: "未知错误"
        return NetworkErrors.redactUrls(raw)
            .replace(Regex("""(?i)(bearer|token|sign|signature|cookie)\s*[=:]\s*\S+"""), "$1=***")
            .take(180)
    }

    companion object {
        /** remote_cache 里城市目录的 key（与 RealtimeRepository 的 `source|cities` 区分，避免两种 JSON 格式互相覆盖） */
        const val CATALOG_CACHE_KEY = "city-repository|cities"

        /** 内存 SWR 新鲜期（与 RealtimeRepository 的城市列表一致） */
        const val CATALOG_FRESH_MS = 24L * 60 * 60 * 1000

        /** 内存 / 磁盘 SWR 可返回旧值的总寿命（与 RealtimeRepository 的城市列表一致） */
        const val CATALOG_STALE_MS = 7L * 24 * 60 * 60 * 1000

        /** 生效快照损坏时用离线目录兜底的版本 id（仅内存展示，不落盘） */
        const val OFFLINE_CACHE_VERSION_ID = "offline-cache"

        const val OFFLINE_CACHE_LABEL = "离线缓存（远端目录）"
    }
}
