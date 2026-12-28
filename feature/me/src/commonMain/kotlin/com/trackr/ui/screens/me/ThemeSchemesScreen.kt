@file:OptIn(ExperimentalMaterial3Api::class)

package com.trackr.ui.screens.me

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.trackr.core.designsystem.resources.Res as DsRes
import com.trackr.core.designsystem.resources.action_back
import com.trackr.core.designsystem.resources.ic_back
import com.trackr.core.designsystem.resources.ic_check
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.designsystem.theme.toColorScheme
import com.trackr.core.model.ThemeRole
import com.trackr.core.model.ThemeScheme
import com.trackr.ui.components.celebration.CelebrationConfettiOverlay
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource

/** 设置卡片统一 24dp 圆角；卡片内边距 16dp → 内层色样 8dp（红线 8） */
private val SchemeCardShape = RoundedCornerShape(24.dp)

/**
 * 「导入的主题」页：导出当前主题成 JSON 模板（发给 AI 改色）、导入改好的文件或粘贴内容、
 * 在保存的几套之间切换 / 导出 / 删除；随 App 打包的 aShellYou 主题可一键添加。
 *
 * @param current 当前生效的配色（页面层从 `MaterialTheme.colorScheme` 取），导出「当前主题」用
 * @param builtIns 内置的 aShellYou 主题（读取失败时为空，整块不显示）
 * @param canPickFile 平台能调起文件选择器
 * @param canExport 平台能调起保存 / 分享
 */
@Composable
fun ThemeSchemesScreen(
    state: ThemeSchemesUiState,
    current: ThemeScheme,
    builtIns: List<ThemeScheme> = emptyList(),
    canPickFile: Boolean,
    canExport: Boolean,
    onEvent: (ThemeSchemesEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dimens = TrackrTheme.dimens
    var pendingDelete by rememberSaveable { mutableStateOf<String?>(null) }

    Box(modifier = modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                TopAppBar(
                    title = { Text("导入的主题") },
                    navigationIcon = {
                        IconButton(onClick = { onEvent(ThemeSchemesEvent.Back) }) {
                            Icon(vectorResource(DsRes.drawable.ic_back), stringResource(DsRes.string.action_back))
                        }
                    },
                )
            },
        ) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).testTag("theme_schemes"),
                contentPadding = PaddingValues(dimens.cardPadding),
                verticalArrangement = Arrangement.spacedBy(dimens.spaceL),
            ) {
                item("intro") {
                    Text(
                        "导出当前主题成 JSON 模板，发给 AI 改色后再导入；也可以直接导入 aShellYou 的 .ashellyoucolorscheme 主题文件。" +
                            "导出的文件保存在 Download/zhuike_theme/aShellYouThemeFile/，导入文件时也会先打开这个文件夹。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (builtIns.isNotEmpty()) {
                    item("builtin_header") {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("内置主题", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                            Text("${builtIns.size} 套", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    items(builtIns, key = { "builtin_${it.id}" }) { scheme ->
                        val saved = state.schemes.any { sameScheme(it, scheme) }
                        val active = saved && sameScheme(state.schemes.firstOrNull { it.id == state.activeId }, scheme)
                        BuiltInRow(scheme, active, saved, onAdd = { onEvent(ThemeSchemesEvent.AddBuiltIn(scheme)) })
                    }
                }
                item("current") {
                    CurrentThemeCard(current, canPickFile, canExport, onEvent)
                }
                state.notice?.let { notice ->
                    item("notice") {
                        NoticeCard(notice, state.noticeIsError) { onEvent(ThemeSchemesEvent.DismissNotice) }
                    }
                }
                item("saved_header") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("已保存的主题", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        Text("${state.schemes.size} / ${ThemeScheme.MAX_SAVED}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (state.schemes.isEmpty()) {
                    item("empty") {
                        Text("还没有导入的主题。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                items(state.schemes, key = { it.id }) { scheme ->
                    SchemeCard(
                        scheme = scheme,
                        active = scheme.id == state.activeId,
                        canExport = canExport,
                        onApply = { onEvent(ThemeSchemesEvent.Apply(scheme.id)) },
                        onExport = { onEvent(ThemeSchemesEvent.Export(scheme.id)) },
                        onDelete = { pendingDelete = scheme.id },
                    )
                }
                item("hint") {
                    Text(
                        "把导出的 JSON 发给 AI 时，可以顺带说明想要的背景色、按钮颜色、边框线条颜色和主要色调搭配，改完再导入。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // 最外层 Box 顶部：彩带不拦截点击，也不被底栏 / 弹框遮挡
        CelebrationConfettiOverlay(
            triggerKey = state.themeImportCelebrationId.takeIf { it > 0L },
        )
    }

    if (state.pasteOpen) PasteDialog(state.pasteText, onEvent)

    val deleting = state.schemes.firstOrNull { it.id == pendingDelete }
    if (deleting != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除主题") },
            text = { Text("删除「${deleting.name}」？想再用需要重新导入。") },
            confirmButton = {
                TextButton(onClick = { onEvent(ThemeSchemesEvent.Delete(deleting.id)); pendingDelete = null }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } },
        )
    }
}

/** 同款主题判定：导入时可能就是同一套（渲染值一致就算） */
private fun sameScheme(a: ThemeScheme?, b: ThemeScheme): Boolean =
    a != null && a.name == b.name && a.isDark == b.isDark && a.colors == b.colors

@Composable
private fun BuiltInRow(
    scheme: ThemeScheme,
    active: Boolean,
    saved: Boolean,
    onAdd: () -> Unit,
) {
    val dimens = TrackrTheme.dimens
    val swatch = remember(scheme) {
        Color(scheme.colors[ThemeRole.Primary.key] ?: scheme.colors[ThemeRole.Background.key] ?: 0xFF888888.toInt())
    }
    OutlinedCard(Modifier.fillMaxWidth().testTag("builtin_${scheme.id}"), shape = SchemeCardShape) {
        Row(
            Modifier.padding(horizontal = dimens.cardPadding, vertical = dimens.spaceS).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(dimens.spaceM),
        ) {
            Box(Modifier.size(28.dp).background(swatch, CircleShape))
            Column(Modifier.weight(1f)) {
                Text(scheme.name, style = MaterialTheme.typography.titleSmall)
                Text(
                    if (scheme.isDark) "深色" else "浅色",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(
                onClick = onAdd,
                enabled = !active,
                modifier = Modifier.testTag("builtin_add_${scheme.id}"),
            ) {
                Text(
                    when {
                        active -> "使用中"
                        saved -> "启用"
                        else -> "添加"
                    },
                    color = if (active) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun CurrentThemeCard(
    current: ThemeScheme,
    canPickFile: Boolean,
    canExport: Boolean,
    onEvent: (ThemeSchemesEvent) -> Unit,
) {
    val dimens = TrackrTheme.dimens
    val scheme = remember(current) { current.toColorScheme() }
    OutlinedCard(Modifier.fillMaxWidth(), shape = SchemeCardShape) {
        Column(Modifier.padding(dimens.cardPadding), verticalArrangement = Arrangement.spacedBy(dimens.spaceS)) {
            Text("当前主题", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            SchemeSpecimen(scheme)
            Text(current.name, style = MaterialTheme.typography.titleMedium)
            Text(if (current.isDark) "深色" else "浅色", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(dimens.spaceS)) {
                FilledTonalButton(
                    onClick = { onEvent(ThemeSchemesEvent.ExportCurrent) },
                    enabled = canExport,
                    modifier = Modifier.weight(1f).testTag("theme_export_current"),
                ) { Text("导出") }
                OutlinedButton(
                    onClick = { onEvent(ThemeSchemesEvent.PickFile) },
                    enabled = canPickFile,
                    modifier = Modifier.weight(1f).testTag("theme_import_file"),
                ) { Text("导入文件") }
            }
            TextButton(
                onClick = { onEvent(ThemeSchemesEvent.OpenPaste) },
                modifier = Modifier.fillMaxWidth().testTag("theme_import_paste"),
            ) { Text("粘贴主题内容导入") }
        }
    }
}

@Composable
private fun SchemeCard(
    scheme: ThemeScheme,
    active: Boolean,
    canExport: Boolean,
    onApply: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    val dimens = TrackrTheme.dimens
    val colors = remember(scheme) { scheme.toColorScheme() }
    OutlinedCard(
        onClick = { if (!active) onApply() },
        modifier = Modifier.fillMaxWidth().testTag("theme_scheme_${scheme.id}"),
        shape = SchemeCardShape,
        border = BorderStroke(
            if (active) 2.dp else 1.dp,
            if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column(Modifier.padding(dimens.cardPadding), verticalArrangement = Arrangement.spacedBy(dimens.spaceS)) {
            SchemeSpecimen(colors)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(scheme.name, style = MaterialTheme.typography.titleMedium)
                    Text(if (scheme.isDark) "深色" else "浅色", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (active) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(dimens.spaceXs)) {
                        Icon(vectorResource(DsRes.drawable.ic_check), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("使用中", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(dimens.spaceS)) {
                TextButton(onClick = onExport, enabled = canExport, modifier = Modifier.testTag("theme_export_${scheme.id}")) { Text("导出") }
                TextButton(onClick = onDelete, modifier = Modifier.testTag("theme_delete_${scheme.id}")) { Text("删除") }
            }
        }
    }
}

/** 装饰性的配色小样：没有任何现成组件能代表一套缩小的配色。 */
@Composable
private fun SchemeSpecimen(scheme: ColorScheme) {
    Surface(color = scheme.surface, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
        Box(Modifier.height(64.dp).padding(8.dp)) {
            Surface(color = scheme.secondaryContainer, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxSize()) {
                Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.fillMaxWidth(0.5f).height(5.dp).background(scheme.onSecondaryContainer, MaterialTheme.shapes.small))
                    Box(Modifier.width(40.dp).height(14.dp).background(scheme.primary, MaterialTheme.shapes.small))
                }
            }
            Box(Modifier.align(Alignment.BottomEnd).padding(6.dp).size(18.dp).background(scheme.tertiary, MaterialTheme.shapes.small))
        }
    }
}

@Composable
private fun NoticeCard(text: String, isError: Boolean, onDismiss: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().testTag("theme_notice"),
        shape = SchemeCardShape,
        colors = CardDefaults.cardColors(
            containerColor = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
            contentColor = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    ) {
        Row(Modifier.fillMaxWidth().padding(TrackrTheme.dimens.cardPadding), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onDismiss) { Text("知道了") }
        }
    }
}

@Composable
private fun PasteDialog(text: String, onEvent: (ThemeSchemesEvent) -> Unit) {
    val fieldState = rememberTextFieldState(initialText = text)
    val latestText by rememberUpdatedState(text)
    LaunchedEffect(text) {
        if (fieldState.text.toString() != text) {
            fieldState.setTextAndPlaceCursorAtEnd(text)
        }
    }
    LaunchedEffect(fieldState) {
        snapshotFlow { fieldState.text.toString() }.collect { current ->
            if (current != latestText) onEvent(ThemeSchemesEvent.PasteChanged(current))
        }
    }
    AlertDialog(
        onDismissRequest = { onEvent(ThemeSchemesEvent.DismissPaste) },
        title = { Text("粘贴主题内容") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    state = fieldState,
                    placeholder = { Text("{\"format\": \"trackr-theme\", …}") },
                    lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 6, maxHeightInLines = 12),
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth().testTag("theme_paste_input"),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val current = fieldState.text.toString()
                    if (current != latestText) onEvent(ThemeSchemesEvent.PasteChanged(current))
                    onEvent(ThemeSchemesEvent.ImportPasted)
                },
                enabled = fieldState.text.isNotBlank(),
                modifier = Modifier.testTag("theme_paste_import"),
            ) { Text("导入") }
        },
        dismissButton = { TextButton(onClick = { onEvent(ThemeSchemesEvent.DismissPaste) }) { Text("取消") } },
    )
}
