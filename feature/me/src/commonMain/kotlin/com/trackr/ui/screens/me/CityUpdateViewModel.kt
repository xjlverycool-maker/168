package com.trackr.ui.screens.me

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.trackr.core.data.repository.CityRepository
import com.trackr.core.model.CityDataSnapshotMeta
import com.trackr.core.model.CityDataSourceInfo
import com.trackr.core.model.CityDataVersionInfo
import com.trackr.core.model.CitySyncAttempt
import com.trackr.core.model.CitySyncResult
import com.trackr.core.model.CitySyncTrigger
import com.trackr.core.model.CityUpdateDefaults
import com.trackr.core.model.CityUpdateSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 正在执行的手动版本切换动作（禁用按钮并显示进度） */
sealed interface CityUpdateAction {
    data class UsingSnapshot(val versionId: String) : CityUpdateAction
    data object UsingBaseline : CityUpdateAction
}

/** 页面请求导出 / 分享某份快照：Route 观察它并调起平台导出能力 */
data class CitySnapshotExportRequest(
    val id: Long,
    val fileName: String,
    val content: String
)

/**
 * 「城市数据更新」页状态：全部来自 [CityRepository]（当前生效数据、数据源、设置、快照、记录），
 * 加上本页的一次性提示与正在进行的动作。
 */
data class CityUpdateUiState(
    val sourceInfo: CityDataSourceInfo = CityDataSourceInfo(),
    val activeVersion: CityDataVersionInfo = CityDataVersionInfo(),
    val settings: CityUpdateSettings = CityUpdateSettings(),
    val snapshots: List<CityDataSnapshotMeta> = emptyList(),
    val attempts: List<CitySyncAttempt> = emptyList(),
    val activeCityCount: Int = 0,
    val isSyncing: Boolean = false,
    val busyAction: CityUpdateAction? = null,
    val exportRequest: CitySnapshotExportRequest? = null,
    val platformNote: String = "",
    val userMessages: List<UserMessage> = emptyList()
) {
    val lastAttempt: CitySyncAttempt? get() = attempts.firstOrNull()

    val isBusy: Boolean get() = isSyncing || busyAction != null

    /** 当前版本是不是内置基线 */
    val onBaseline: Boolean get() = activeVersion.isBaseline
}

sealed interface CityUpdateEvent {
    data class SetAutoSync(val enabled: Boolean) : CityUpdateEvent
    data class SetInterval(val minutes: Int) : CityUpdateEvent
    data object SyncNow : CityUpdateEvent
    data class UseSnapshot(val versionId: String) : CityUpdateEvent
    data object UseBaseline : CityUpdateEvent
    data class ExportSnapshot(val versionId: String) : CityUpdateEvent
    /** Route 已把导出请求交给平台 */
    data class ExportLaunched(val requestId: Long) : CityUpdateEvent
    data object ExportUnavailable : CityUpdateEvent
    data class ExportResult(val message: String) : CityUpdateEvent
    data class MessageShown(val id: Long) : CityUpdateEvent
    data object Back : CityUpdateEvent
}

/**
 * 「城市数据更新」页 ViewModel：所有写操作都交给 [CityRepository] 串行执行，
 * 本页只负责观察状态、发起动作和给用户提示（绝不在提示中写令牌 / 签名 / Cookie）。
 */
class CityUpdateViewModel(
    private val repository: CityRepository
) : ViewModel() {

    private val busyAction = MutableStateFlow<CityUpdateAction?>(null)
    private val exportRequest = MutableStateFlow<CitySnapshotExportRequest?>(null)
    private val messages = MutableStateFlow<List<UserMessage>>(emptyList())
    private var nextExportId = 1L

    private data class RepoState(
        val sourceInfo: CityDataSourceInfo,
        val activeVersion: CityDataVersionInfo,
        val settings: CityUpdateSettings,
        val snapshots: List<CityDataSnapshotMeta>,
        val attempts: List<CitySyncAttempt>,
        val activeCityCount: Int,
        val isSyncing: Boolean
    )

    private val repoState = combine(
        combine(
            repository.sourceInfo,
            repository.activeVersion,
            repository.settings
        ) { source, version, settings -> Triple(source, version, settings) },
        combine(
            repository.snapshots,
            repository.attempts,
            repository.activeCities
        ) { snapshots, attempts, cities -> Triple(snapshots, attempts, cities.size) },
        repository.isSyncing
    ) { first, second, syncing ->
        RepoState(
            sourceInfo = first.first,
            activeVersion = first.second,
            settings = first.third,
            snapshots = second.first,
            attempts = second.second,
            activeCityCount = second.third,
            isSyncing = syncing
        )
    }

    val uiState: StateFlow<CityUpdateUiState> = combine(
        repoState,
        busyAction,
        exportRequest,
        messages
    ) { repo, busy, export, userMessages ->
        CityUpdateUiState(
            sourceInfo = repo.sourceInfo,
            activeVersion = repo.activeVersion,
            settings = repo.settings,
            snapshots = repo.snapshots,
            attempts = repo.attempts,
            activeCityCount = repo.activeCityCount,
            isSyncing = repo.isSyncing,
            busyAction = busy,
            exportRequest = export,
            platformNote = citySyncPlatformNote(),
            userMessages = userMessages
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = initialState()
    )

    init {
        viewModelScope.launch {
            runCatching { repository.ensureLoaded() }.let { }
        }
    }

    private fun initialState(): CityUpdateUiState = CityUpdateUiState(
        sourceInfo = repository.sourceInfo.value,
        activeVersion = repository.activeVersion.value,
        settings = repository.settings.value,
        snapshots = repository.snapshots.value,
        attempts = repository.attempts.value,
        activeCityCount = repository.activeCities.value.size,
        isSyncing = repository.isSyncing.value,
        platformNote = citySyncPlatformNote(),
        userMessages = messages.value
    )

    fun onEvent(event: CityUpdateEvent) {
        when (event) {
            is CityUpdateEvent.SetAutoSync -> launchAction {
                repository.setAutoSyncEnabled(event.enabled)
                post(if (event.enabled) "已开启自动更新城市数据" else "已关闭自动更新，仍可随时立即同步")
            }
            is CityUpdateEvent.SetInterval -> launchAction {
                val requested = event.minutes
                val actual = repository.setSyncIntervalMinutes(requested)
                post(
                    if (actual != requested) {
                        "同步间隔允许 ${CityUpdateDefaults.MIN_INTERVAL_MINUTES}–${CityUpdateDefaults.MAX_INTERVAL_MINUTES} 分钟，已设为 $actual 分钟"
                    } else {
                        "同步间隔已设为 $actual 分钟"
                    }
                )
            }
            CityUpdateEvent.SyncNow -> launchAction {
                val attempt = repository.syncNow(CitySyncTrigger.MANUAL)
                post(syncResultMessage(attempt))
            }
            is CityUpdateEvent.UseSnapshot -> switchVersion(CityUpdateAction.UsingSnapshot(event.versionId)) {
                val result = repository.useSnapshot(event.versionId)
                result.fold(
                    onSuccess = { post("已切换到快照 ${event.versionId}，城市列表已刷新") },
                    onFailure = { post("无法使用该快照：${it.message ?: "快照不可用"}") }
                )
            }
            CityUpdateEvent.UseBaseline -> switchVersion(CityUpdateAction.UsingBaseline) {
                val result = repository.useBaseline()
                result.fold(
                    onSuccess = {
                        val pending = repository.settings.value.pendingVersionId
                        post(
                            if (pending != null) "已切回内置基线；有新的可用快照 $pending，不会自动覆盖，可在下方手动选择"
                            else "已切回内置基线，城市列表已刷新"
                        )
                    },
                    onFailure = { post("无法切回内置基线：${it.message ?: "未知错误"}") }
                )
            }
            is CityUpdateEvent.ExportSnapshot -> prepareExport(event.versionId)
            is CityUpdateEvent.ExportLaunched -> {
                if (exportRequest.value?.id == event.requestId) exportRequest.value = null
            }
            CityUpdateEvent.ExportUnavailable -> post("当前平台暂不支持导出快照")
            is CityUpdateEvent.ExportResult -> post(event.message)
            is CityUpdateEvent.MessageShown -> messages.update { list -> list.filterNot { it.id == event.id } }
            CityUpdateEvent.Back -> Unit
        }
    }

    /** 页面回到前台时静默刷新（可能刚在「数据源」页改过配置，或后台同步刚完成） */
    fun onScreenResumed() {
        viewModelScope.launch {
            runCatching {
                repository.ensureLoaded()
                repository.refreshFromStorage()
            }.let { }
        }
    }

    private fun switchVersion(action: CityUpdateAction, block: suspend () -> Unit) {
        if (busyAction.value != null || repository.isSyncing.value) return
        busyAction.value = action
        viewModelScope.launch {
            try {
                block()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                post("操作失败，请重试")
            } finally {
                busyAction.value = null
            }
        }
    }

    private fun prepareExport(versionId: String) {
        viewModelScope.launch {
            val meta = repository.snapshots.value.firstOrNull { it.versionId == versionId }
            if (meta == null) {
                post("快照不存在或已被清理，无法导出")
                return@launch
            }
            val content = repository.readSnapshotContent(versionId)
            if (content == null) {
                post("快照文件不可读取，无法导出")
                return@launch
            }
            exportRequest.value = CitySnapshotExportRequest(nextExportId++, meta.fileName, content)
        }
    }

    private fun syncResultMessage(attempt: CitySyncAttempt): String = when (attempt.result) {
        CitySyncResult.SUCCESS ->
            "同步成功：已生成快照 ${attempt.versionId ?: ""}（${attempt.cityCount} 个城市）".trim()
        CitySyncResult.UNCHANGED ->
            "同步完成：远端数据未变化（${attempt.cityCount} 个城市），未生成重复快照"
        CitySyncResult.FAILED ->
            "同步失败：${attempt.errorMessage ?: "未知错误"}（已保留当前生效数据与旧快照）"
    }

    private fun launchAction(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                post("操作失败，请重试")
            }
        }
    }

    private fun post(text: String) {
        messages.update { it + UserMessage(id = (it.maxOfOrNull { message -> message.id } ?: 0L) + 1, text = text.take(300)) }
    }
}
