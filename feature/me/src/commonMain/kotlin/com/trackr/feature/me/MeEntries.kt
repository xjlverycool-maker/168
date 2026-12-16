package com.trackr.feature.me

import com.trackr.ui.screens.me.ThemeSettingsScreen
import com.trackr.ui.screens.me.ThemeSettingsEvent
import com.trackr.ui.screens.me.ThemeSettingsViewModel
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.material3.MaterialTheme
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.designsystem.theme.toThemeRoleColors
import com.trackr.core.model.ThemeScheme
import com.trackr.core.model.ThemeSchemeCodec
import com.trackr.core.navigation.TrackrNavigator
import com.trackr.core.navigation.ScreenKey
import com.trackr.feature.me.resources.Res
import com.trackr.feature.me.resources.theme_current
import com.trackr.ui.screens.me.AboutEvent
import com.trackr.ui.screens.me.AboutScreen
import com.trackr.ui.screens.me.AboutViewModel
import com.trackr.ui.screens.me.AmapKeyEvent
import com.trackr.ui.screens.me.AmapKeyScreen
import com.trackr.ui.screens.me.AmapKeyViewModel
import com.trackr.ui.screens.me.DataSourceEvent
import com.trackr.ui.screens.me.DataSourceScreen
import com.trackr.ui.screens.me.DataSourceViewModel
import com.trackr.ui.screens.me.JsonFilePickResult
import com.trackr.ui.screens.me.RuleImportEvent
import com.trackr.ui.screens.me.RuleImportScreen
import com.trackr.ui.screens.me.RuleImportViewModel
import com.trackr.ui.screens.me.rememberJsonFilePicker
import com.trackr.ui.screens.me.MeEvent
import com.trackr.ui.screens.me.MeScreen
import com.trackr.ui.screens.me.MeViewModel
import com.trackr.ui.screens.me.rememberBackgroundLocationRequester
import com.trackr.ui.screens.me.ReminderEditEvent
import com.trackr.ui.screens.me.ReminderEditScreen
import com.trackr.ui.screens.me.ReminderEditViewModel
import com.trackr.ui.screens.me.ThemeExportResult
import com.trackr.ui.screens.me.ThemeSchemesEvent
import com.trackr.ui.screens.me.ThemeSchemesScreen
import com.trackr.ui.screens.me.ThemeSchemesViewModel
import com.trackr.ui.screens.me.exportFileName
import com.trackr.ui.screens.me.loadBuiltInThemes
import com.trackr.ui.screens.me.rememberThemeExporter
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/**
 * 「我的」页签的导航 entry（第 25 步：页面都在 commonMain，Android 和 iOS 同一份）：
 * 我的（根页）、定时提醒编辑、高德 Key、数据源（和它下面的导入规则）、关于。
 */
fun EntryProviderScope<NavKey>.meEntries(navigator: TrackrNavigator) {
    entry<ScreenKey.More> {
        MeRoute(viewModel = koinViewModel(), navigator = navigator)
    }

    entry<ScreenKey.ReminderEdit> { key ->
        val viewModel: ReminderEditViewModel = koinViewModel(key = "reminder_edit_${key.reminderId}") {
            parametersOf(key)
        }
        ReminderEditRoute(viewModel = viewModel, navigator = navigator)
    }

    entry<ScreenKey.AmapKey> {
        AmapKeyRoute(viewModel = koinViewModel(), navigator = navigator)
    }

    entry<ScreenKey.DataSource> {
        DataSourceRoute(viewModel = koinViewModel(), navigator = navigator)
    }

    entry<ScreenKey.DataSourceImport> {
        RuleImportRoute(viewModel = koinViewModel(), navigator = navigator)
    }

    entry<ScreenKey.ThemeSettings> {
        val viewModel: ThemeSettingsViewModel = koinViewModel()
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        val back = dropUnlessResumed { navigator.popChildPage() }
        val openSchemes = dropUnlessResumed { navigator.open(ScreenKey.ThemeSchemes) }
        ThemeSettingsScreen(state = state, onEvent = { event ->
            when (event) {
                ThemeSettingsEvent.Back -> back()
                ThemeSettingsEvent.OpenSchemes -> openSchemes()
                else -> viewModel.onEvent(event)
            }
        })
    }

    entry<ScreenKey.ThemeSchemes> {
        ThemeSchemesRoute(viewModel = koinViewModel(), navigator = navigator)
    }

    entry<ScreenKey.About> {
        AboutRoute(viewModel = koinViewModel(), navigator = navigator)
    }
}

@Composable
private fun MeRoute(viewModel: MeViewModel, navigator: TrackrNavigator) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    // 从系统设置回来时重查状态栏胶囊权限（和原来的「更多」页一样）
    LifecycleResumeEffect(viewModel) {
        viewModel.onScreenResumed()
        onPauseOrDispose { }
    }

    val bgLocationRequester = rememberBackgroundLocationRequester { viewModel.onScreenResumed() }

    // 跳转只在 RESUMED 时做（防连点压两层，和 dropUnlessResumed 一样）
    val lifecycleOwner = LocalLifecycleOwner.current
    val whenResumed: (() -> Unit) -> Unit = { block ->
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) block()
    }

    MeScreen(
        state = if (bgLocationRequester == null) state.copy(backgroundLocationGranted = null) else state,
        onEvent = { event ->
            when (event) {
                is MeEvent.OpenReminder -> whenResumed { navigator.open(ScreenKey.ReminderEdit(event.id)) }
                MeEvent.OpenAmapKey -> whenResumed { navigator.open(ScreenKey.AmapKey) }
                MeEvent.OpenDataSource -> whenResumed { navigator.open(ScreenKey.DataSource) }
                MeEvent.OpenAbout -> whenResumed { navigator.open(ScreenKey.About) }
                MeEvent.OpenThemeSettings -> whenResumed { navigator.open(ScreenKey.ThemeSettings) }
                MeEvent.OpenWeather -> whenResumed { navigator.open(ScreenKey.Weather()) }
                MeEvent.RequestBackgroundLocation -> bgLocationRequester?.request()
                else -> viewModel.onEvent(event)
            }
        }
    )
}

@Composable
private fun ReminderEditRoute(viewModel: ReminderEditViewModel, navigator: TrackrNavigator) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    // 从系统「闹钟和提醒」设置页回来时重查权限
    LifecycleResumeEffect(viewModel) {
        viewModel.onScreenResumed()
        onPauseOrDispose { }
    }

    val back = dropUnlessResumed { navigator.popChildPage() }
    // 原来提醒列表点一条去线路页；编辑页顶部那一行保留这个入口（在「我的」栈上打开，和原来一样）
    val openLine = dropUnlessResumed {
        // 线路、站这几项编辑页不改，用草稿里的就行
        val reminder = state.draft ?: return@dropUnlessResumed
        val routeId = reminder.routeGroupId?.takeIf { it.isNotBlank() }
        if (routeId != null) {
            navigator.open(ScreenKey.RouteDetail(groupId = routeId))
        } else {
            navigator.open(
                ScreenKey.LineDetail(
                    cityId = reminder.cityId,
                    lineId = reminder.lineId,
                    targetOrder = reminder.targetOrder,
                    stopId = reminder.targetStopId,
                    source = reminder.dataSourceType,
                    lineName = reminder.lineName
                )
            )
        }
    }

    // 保存 / 删除完返回「我的」（提示在「我的」页显示）
    LaunchedEffect(state.closed) {
        if (state.closed) navigator.popChildPage()
    }

    ReminderEditScreen(
        state = state,
        onEvent = { event ->
            when (event) {
                ReminderEditEvent.Back -> back()
                ReminderEditEvent.OpenLine -> openLine()
                else -> viewModel.onEvent(event)
            }
        }
    )
}

@Composable
private fun AmapKeyRoute(viewModel: AmapKeyViewModel, navigator: TrackrNavigator) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val back = dropUnlessResumed { navigator.popChildPage() }

    LaunchedEffect(state.closed) {
        if (state.closed) navigator.popChildPage()
    }

    AmapKeyScreen(
        state = state,
        onEvent = { event ->
            if (event == AmapKeyEvent.Back) back() else viewModel.onEvent(event)
        }
    )
}

@Composable
private fun DataSourceRoute(viewModel: DataSourceViewModel, navigator: TrackrNavigator) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val back = dropUnlessResumed { navigator.popChildPage() }
    val addRule = dropUnlessResumed { navigator.open(ScreenKey.DataSourceImport) }

    DataSourceScreen(
        state = state,
        onEvent = { event ->
            when (event) {
                DataSourceEvent.Back -> back()
                DataSourceEvent.AddRule -> addRule()
                else -> viewModel.onEvent(event)
            }
        }
    )
}

@Composable
private fun RuleImportRoute(viewModel: RuleImportViewModel, navigator: TrackrNavigator) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val back = dropUnlessResumed { navigator.popChildPage() }
    // 必须用具名参数：anyFileType（带默认值）在参数表末尾，尾随 lambda 会被当成它
    val filePicker = rememberJsonFilePicker(
        onResult = { result ->
            viewModel.onEvent(
                when (result) {
                    is JsonFilePickResult.Content -> RuleImportEvent.FileLoaded(result.text, result.displayName)
                    is JsonFilePickResult.Error -> RuleImportEvent.FileFailed(result.message)
                }
            )
        },
    )

    // 导入完回「数据源」页（提示在那边显示）
    LaunchedEffect(state.closed) {
        if (state.closed) navigator.popChildPage()
    }

    RuleImportScreen(
        state = state,
        canPickFile = filePicker != null,
        onEvent = { event ->
            when (event) {
                RuleImportEvent.Back -> back()
                RuleImportEvent.PickFile -> filePicker?.invoke()
                else -> viewModel.onEvent(event)
            }
        }
    )
}

@Composable
private fun AboutRoute(viewModel: AboutViewModel, navigator: TrackrNavigator) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val back = dropUnlessResumed { navigator.popChildPage() }

    // 从「安装未知应用」设置页回来：权限给了就接着装已经下好的包，不用重新下载
    LifecycleResumeEffect(viewModel) {
        viewModel.onEvent(AboutEvent.ResumeInstall)
        onPauseOrDispose { }
    }

    AboutScreen(
        state = state,
        onEvent = { event ->
            if (event == AboutEvent.Back) back() else viewModel.onEvent(event)
        }
    )
}

@Composable
private fun ThemeSchemesRoute(viewModel: ThemeSchemesViewModel, navigator: TrackrNavigator) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val back = dropUnlessResumed { navigator.popChildPage() }
    val filePicker = rememberJsonFilePicker(
        anyFileType = true,
        onResult = { result ->
            viewModel.onEvent(
                when (result) {
                    is JsonFilePickResult.Content -> ThemeSchemesEvent.FileLoaded(result.text, result.displayName)
                    is JsonFilePickResult.Error -> ThemeSchemesEvent.FileFailed(result.message)
                }
            )
        },
    )
    val exporter = rememberThemeExporter { result ->
        viewModel.onEvent(
            when (result) {
                is ThemeExportResult.Saved -> ThemeSchemesEvent.ShowNotice(result.location?.let { "已保存到 $it" } ?: "已导出主题文件")
                is ThemeExportResult.Failed -> ThemeSchemesEvent.ShowNotice(result.message, isError = true)
            }
        )
    }
    // 内置主题随包提供，读一次就缓存起来；读取失败不阻塞页面
    val builtIns by produceState(emptyList<ThemeScheme>()) { value = loadBuiltInThemes() }

    // 导出「当前主题」：导出的是界面此刻真正生效的配色（导入方案缺的色由主色补齐后也在这里）
    val currentName = state.schemes.firstOrNull { it.id == state.activeId }?.name ?: stringResource(Res.string.theme_current)
    val isDark = TrackrTheme.isDark
    val roleColors = MaterialTheme.colorScheme.toThemeRoleColors()
    val current = remember(roleColors, isDark, currentName) {
        ThemeScheme(id = "", name = currentName, isDark = isDark, colors = roleColors)
    }

    ThemeSchemesScreen(
        state = state,
        current = current,
        builtIns = builtIns,
        canPickFile = filePicker != null,
        canExport = exporter != null,
        onEvent = { event ->
            when (event) {
                ThemeSchemesEvent.Back -> back()
                ThemeSchemesEvent.PickFile -> filePicker?.invoke()
                ThemeSchemesEvent.ExportCurrent -> exporter?.invoke(current.exportFileName(), ThemeSchemeCodec.export(current))
                is ThemeSchemesEvent.Export -> state.schemes.firstOrNull { it.id == event.id }
                    ?.let { exporter?.invoke(it.exportFileName(), ThemeSchemeCodec.export(it)) }
                else -> viewModel.onEvent(event)
            }
        }
    )
}
