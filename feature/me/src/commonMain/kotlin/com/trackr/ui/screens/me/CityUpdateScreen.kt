@file:OptIn(ExperimentalMaterial3Api::class)

package com.trackr.ui.screens.me

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.trackr.core.designsystem.resources.Res as DsRes
import com.trackr.core.designsystem.resources.action_back
import com.trackr.core.designsystem.resources.ic_back
import com.trackr.core.model.CityDataSnapshotMeta
import com.trackr.core.model.CitySyncAttempt
import com.trackr.core.model.CitySyncResult
import com.trackr.core.model.CityUpdateDefaults
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.number

/** 设置分组卡片统一 24dp 圆角（红线 8 的外层半径） */
private val CityUpdateCardShape = RoundedCornerShape(24.dp)

/**
 * 「城市数据更新」页：当前数据源与生效版本、自动更新开关与间隔、立即同步、上次结果、拉取记录、
 * 快照列表（使用此版本 / 导出分享）与回滚内置基线。
 *
 * 无状态（状态在 [CityUpdateViewModel]），只有自定义间隔对话框与「展开全部记录」是页内状态。
 */
@Composable
fun CityUpdateScreen(
    state: CityUpdateUiState,
    onEvent: (CityUpdateEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    var showCustomInterval by rememberSaveable { mutableStateOf(false) }
    val customIntervalField = rememberTextFieldState()
    val snackbarHostState = remember { SnackbarHostState() }

    Scaffold(
        modifier = modifier.testTag("city_update_screen"),
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(text = "城市数据更新", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = { onEvent(CityUpdateEvent.Back) }) {
                        Icon(
                            imageVector = vectorResource(DsRes.drawable.ic_back),
                            contentDescription = stringResource(DsRes.string.action_back)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = innerPadding.calculateTopPadding() + 8.dp,
                end = 16.dp,
                bottom = innerPadding.calculateBottomPadding() + 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            item(key = "source") {
                SourceAndVersionSection(state = state, onEvent = onEvent)
            }

            item(key = "auto_sync") {
                AutoSyncSection(
                    state = state,
                    onEvent = onEvent,
                    onCustomInterval = {
                        customIntervalField.setTextAndPlaceCursorAtEnd(state.settings.intervalMinutes.toString())
                        showCustomInterval = true
                    }
                )
            }

            item(key = "last_result") {
                LastResultSection(state = state)
            }

            item(key = "attempts") {
                AttemptsSection(state = state)
            }

            item(key = "snapshots_title") {
                SectionHeader(
                    title = "已拉取快照",
                    trailing = "${state.snapshots.size} / ${CityUpdateDefaults.MAX_RETAINED_SNAPSHOTS}"
                )
            }

            if (state.snapshots.isEmpty()) {
                item(key = "snapshots_empty") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = CityUpdateCardShape,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
                    ) {
                        Text(
                            text = "还没有拉取过快照。远端同步成功且数据有变化时，会在这里生成独立版本。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(state.snapshots, key = { it.versionId }, contentType = { "city_snapshot" }) { meta ->
                    SnapshotCard(
                        meta = meta,
                        active = state.activeVersion.id == meta.versionId,
                        pending = state.settings.pendingVersionId == meta.versionId,
                        isBusy = state.isBusy,
                        busyAction = state.busyAction,
                        onUse = { onEvent(CityUpdateEvent.UseSnapshot(meta.versionId)) },
                        onExport = { onEvent(CityUpdateEvent.ExportSnapshot(meta.versionId)) }
                    )
                }
            }

            item(key = "snapshots_note") {
                Text(
                    text = "快照最多保留最近 ${CityUpdateDefaults.MAX_RETAINED_SNAPSHOTS} 份；当前生效版本与随包内置基线永远不会被清理。" +
                        "切换版本或回滚基线会保存为手动选择，之后拉取到新版本只会提示，不会静默覆盖。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }
    }

    // 一次性提示：Snackbar 一条条显示，显示完删掉
    val currentMessage = state.userMessages.firstOrNull()
    if (currentMessage != null) {
        LaunchedEffect(currentMessage.id) {
            snackbarHostState.showSnackbar(currentMessage.text)
            onEvent(CityUpdateEvent.MessageShown(currentMessage.id))
        }
    }

    if (showCustomInterval) {
        // 只保留数字、最多 5 位（超过后回写清洗结果）
        LaunchedEffect(customIntervalField) {
            snapshotFlow { customIntervalField.text.toString() }.collect { raw ->
                val clean = raw.filter { it.isDigit() }.take(5)
                if (raw != clean) customIntervalField.setTextAndPlaceCursorAtEnd(clean)
            }
        }
        val customIntervalText = customIntervalField.text.toString().filter { it.isDigit() }.take(5)
        val parsed = customIntervalText.toIntOrNull()
        val inRange = parsed != null && parsed in CityUpdateDefaults.MIN_INTERVAL_MINUTES..CityUpdateDefaults.MAX_INTERVAL_MINUTES
        AlertDialog(
            onDismissRequest = { showCustomInterval = false },
            title = { Text("自定义同步间隔") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        state = customIntervalField,
                        label = { Text("间隔（分钟）") },
                        lineLimits = TextFieldLineLimits.SingleLine,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isError = customIntervalText.isNotEmpty() && !inRange,
                        supportingText = {
                            Text("允许 ${CityUpdateDefaults.MIN_INTERVAL_MINUTES}–${CityUpdateDefaults.MAX_INTERVAL_MINUTES} 分钟；低于下限会按最小间隔保存")
                        },
                        modifier = Modifier.testTag("city_custom_interval_input")
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val minutes = parsed ?: return@TextButton
                        onEvent(CityUpdateEvent.SetInterval(minutes))
                        showCustomInterval = false
                    },
                    enabled = parsed != null && parsed > 0,
                    modifier = Modifier.testTag("city_custom_interval_confirm")
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showCustomInterval = false }) { Text("取消") }
            }
        )
    }

}

@Composable
private fun SourceAndVersionSection(state: CityUpdateUiState, onEvent: (CityUpdateEvent) -> Unit) {
    val info = state.sourceInfo
    Section(title = "当前数据源与版本", trailing = if (info.configured) "已配置" else "未配置") {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = info.title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (info.configured) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.errorContainer
                ) {
                    Text(
                        text = if (info.configured) "远端可用" else "未配置 / 不可用",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (info.configured) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            if (info.detail.isNotBlank()) {
                Text(
                    text = info.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = "随包基线：${info.baselineLabel}（只读，永不修改）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!info.configured) {
                Text(
                    text = "尚未配置远端城市数据源：请先到「我的 → 数据源」填写服务地址或导入本地规则。当前使用内置基线。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 4.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            )
            Text(
                text = "当前生效版本",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = state.activeVersion.label,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.testTag("city_active_version")
            )
            Text(
                text = "版本 id：${state.activeVersion.id} · 城市 ${state.activeCityCount} 个",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            state.activeVersion.snapshot?.let { meta ->
                Text(
                    text = "文件：${meta.fileName} · 大小 ${formatBytes(meta.sizeBytes)} · 校验和 ${meta.shortChecksum}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (state.onBaseline) {
                Text(
                    text = "正在使用随包内置基线。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(
                onClick = { onEvent(CityUpdateEvent.UseBaseline) },
                enabled = !state.onBaseline && !state.isBusy,
                modifier = Modifier.testTag("city_use_baseline")
            ) {
                if (state.busyAction == CityUpdateAction.UsingBaseline) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("切换中…")
                } else {
                    Text("使用内置基线")
                }
            }
        }
    }
}

@Composable
private fun AutoSyncSection(
    state: CityUpdateUiState,
    onEvent: (CityUpdateEvent) -> Unit,
    onCustomInterval: () -> Unit
) {
    val settings = state.settings
    Section(title = "自动更新", trailing = if (settings.autoSyncEnabled) "已开启" else "已关闭") {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("city_auto_sync_switch")
                    .toggleable(
                        value = settings.autoSyncEnabled,
                        role = Role.Switch,
                        onValueChange = { onEvent(CityUpdateEvent.SetAutoSync(it)) }
                    )
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("自动更新城市数据", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "按间隔自动拉取远端城市列表；数据变化时生成新快照，不覆盖手动选择的版本。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = settings.autoSyncEnabled, onCheckedChange = null)
            }
            CityRowDivider()
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "同步间隔",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    CityUpdateDefaults.INTERVAL_PRESETS.forEach { preset ->
                        FilterChip(
                            selected = settings.intervalMinutes == preset,
                            onClick = { onEvent(CityUpdateEvent.SetInterval(preset)) },
                            label = { Text("$preset 分钟") },
                            modifier = Modifier.testTag("city_interval_$preset")
                        )
                    }
                    val isPreset = settings.intervalMinutes in CityUpdateDefaults.INTERVAL_PRESETS
                    FilterChip(
                        selected = !isPreset,
                        onClick = onCustomInterval,
                        label = { Text(if (isPreset) "自定义…" else "自定义 ${settings.intervalMinutes} 分钟") },
                        modifier = Modifier.testTag("city_interval_custom")
                    )
                }
                Text(
                    text = "允许 ${CityUpdateDefaults.MIN_INTERVAL_MINUTES}–${CityUpdateDefaults.MAX_INTERVAL_MINUTES} 分钟；默认 ${CityUpdateDefaults.DEFAULT_INTERVAL_MINUTES} 分钟。间隔与开关变化会立即更新系统周期任务。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            CityRowDivider()
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onEvent(CityUpdateEvent.SyncNow) },
                    enabled = !state.isSyncing,
                    modifier = Modifier.fillMaxWidth().testTag("city_sync_now")
                ) {
                    if (state.isSyncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = LocalContentColor.current
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("同步中…")
                    } else {
                        Text("立即同步")
                    }
                }
                Text(
                    text = "「立即同步」始终可用，不受自动更新开关影响；同一时间只会有一个同步在运行。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = if (settings.autoSyncEnabled) {
                        "下次计划同步：${formatTime(settings.nextScheduledAtMillis)}"
                    } else {
                        "下次计划同步：自动更新已关闭"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = if (settings.lastSuccessAtMillis > 0L) {
                        "最近成功同步：${formatTime(settings.lastSuccessAtMillis)}"
                    } else {
                        "最近成功同步：暂无"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = state.platformNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun LastResultSection(state: CityUpdateUiState) {
    val attempt = state.lastAttempt
    Section(title = "上次结果", trailing = attempt?.result?.displayName) {
        if (attempt == null) {
            Text(
                text = "还没有同步记录。点「立即同步」或开启自动更新后会在这里显示结果。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp)
            )
        } else {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ResultChip(attempt.result)
                    Text(
                        text = attempt.trigger.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = formatTime(attempt.finishedAtMillis),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = "城市 ${attempt.cityCount} 个 · 耗时 ${attempt.elapsedMillis} ms · " +
                        if (attempt.createdSnapshot) "已生成快照" else "未生成新快照",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                attempt.versionId?.let { versionId ->
                    Text(
                        text = "版本：$versionId" + (attempt.fileName?.let { " · 文件：$it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                attempt.errorMessage?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun AttemptsSection(state: CityUpdateUiState) {
    Section(
        title = "拉取记录",
        trailing = "${state.attempts.size} / ${CityUpdateDefaults.MAX_RETAINED_ATTEMPTS}"
    ) {
        if (state.attempts.isEmpty()) {
            Text(
                text = "暂无拉取记录（成功、失败与未变化都会记录，最多保留最近 ${CityUpdateDefaults.MAX_RETAINED_ATTEMPTS} 条）。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp)
            )
        } else {
            Column {
                state.attempts.forEachIndexed { index, attempt ->
                    if (index > 0) CityRowDivider()
                    AttemptRow(attempt)
                }
            }
        }
    }
}

@Composable
private fun AttemptRow(attempt: CitySyncAttempt) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("city_attempt_${attempt.id}")
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ResultChip(attempt.result)
            Text(
                text = attempt.trigger.displayName,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = formatTime(attempt.startedAtMillis),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            text = "城市 ${attempt.cityCount} 个 · 耗时 ${attempt.elapsedMillis} ms" +
                if (attempt.createdSnapshot) " · 新快照 ${attempt.versionId ?: ""}".trimEnd() else " · 无新快照",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        attempt.fileName?.let { fileName ->
            Text(
                text = "文件：$fileName",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        attempt.errorMessage?.let { error ->
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
private fun SnapshotCard(
    meta: CityDataSnapshotMeta,
    active: Boolean,
    pending: Boolean,
    isBusy: Boolean,
    busyAction: CityUpdateAction?,
    onUse: () -> Unit,
    onExport: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().testTag("city_snapshot_${meta.versionId}"),
        shape = CityUpdateCardShape,
        colors = CardDefaults.cardColors(
            containerColor = if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = meta.versionId,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                if (active) {
                    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.primary) {
                        Text(
                            text = "当前生效",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                } else if (pending) {
                    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.tertiaryContainer) {
                        Text(
                            text = "有新版本",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
            Text(
                text = "文件：${meta.fileName}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "时间：${formatTime(meta.createdAtMillis)} · 城市 ${meta.cityCount} 个 · 大小 ${formatBytes(meta.sizeBytes)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "校验和短码：${meta.shortChecksum} · 来源：${meta.sourceLabel.ifBlank { "远端数据源" }}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onUse,
                    enabled = !active && !isBusy,
                    modifier = Modifier.testTag("city_snapshot_use_${meta.versionId}")
                ) {
                    if (busyAction == CityUpdateAction.UsingSnapshot(meta.versionId)) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = LocalContentColor.current
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("切换中…")
                    } else {
                        Text(if (active) "正在使用" else "使用此版本")
                    }
                }
                OutlinedButton(
                    onClick = onExport,
                    enabled = !isBusy,
                    modifier = Modifier.testTag("city_snapshot_export_${meta.versionId}")
                ) {
                    Text("导出 / 分享")
                }
            }
        }
    }
}

@Composable
private fun ResultChip(result: CitySyncResult) {
    val container = when (result) {
        CitySyncResult.SUCCESS -> MaterialTheme.colorScheme.primaryContainer
        CitySyncResult.UNCHANGED -> MaterialTheme.colorScheme.secondaryContainer
        CitySyncResult.FAILED -> MaterialTheme.colorScheme.errorContainer
    }
    val content = when (result) {
        CitySyncResult.SUCCESS -> MaterialTheme.colorScheme.onPrimaryContainer
        CitySyncResult.UNCHANGED -> MaterialTheme.colorScheme.onSecondaryContainer
        CitySyncResult.FAILED -> MaterialTheme.colorScheme.onErrorContainer
    }
    Surface(shape = MaterialTheme.shapes.small, color = container) {
        Text(
            text = result.displayName,
            style = MaterialTheme.typography.labelSmall,
            color = content,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun SectionHeader(title: String, trailing: String? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f)
        )
        if (trailing != null) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 一组：小号主色组标题 + 圆角卡片 */
@Composable
private fun Section(
    title: String,
    trailing: String?,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader(title = title, trailing = trailing)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = CityUpdateCardShape,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            content = content
        )
    }
}

@Composable
private fun CityRowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    )
}

private fun formatTime(millis: Long): String {
    if (millis <= 0L) return "—"
    return runCatching {
        val local = Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.currentSystemDefault())
        val month = local.month.number.toString().padStart(2, '0')
        val day = local.day.toString().padStart(2, '0')
        val hour = local.hour.toString().padStart(2, '0')
        val minute = local.minute.toString().padStart(2, '0')
        "${local.year}-$month-$day $hour:$minute"
    }.getOrDefault("—")
}

private fun formatBytes(bytes: Long): String = when {
    bytes < 0L -> "—"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> {
        val kb = bytes / 1024.0
        (kotlin.math.round(kb * 10) / 10).toString().removeSuffix(".0") + " KB"
    }
    else -> {
        val mb = bytes / (1024.0 * 1024.0)
        (kotlin.math.round(mb * 100) / 100).toString() + " MB"
    }
}
