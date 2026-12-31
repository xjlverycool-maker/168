@file:OptIn(ExperimentalMaterial3Api::class)

package com.trackr.ui.screens.me

import com.trackr.core.domain.math.NearbyLocationPolicy
import com.trackr.core.domain.privacy.NearbyLocateMode
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberBottomSheetState
import com.trackr.ui.bottombar.LocalBottomBarHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.trackr.core.designsystem.component.TrackrBottomSheet
import com.trackr.core.designsystem.resources.Res
import com.trackr.core.designsystem.resources.action_cancel
import com.trackr.core.designsystem.resources.ic_chevron_right
import com.trackr.core.designsystem.resources.ic_clock
import com.trackr.core.designsystem.resources.transit_code
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.model.RailMode
import com.trackr.core.model.ThemeMode
import com.trackr.feature.me.resources.theme_title
import com.trackr.feature.me.resources.me_theme_system
import com.trackr.feature.me.resources.me_theme_light
import com.trackr.feature.me.resources.me_theme_dark
import com.trackr.core.model.ScheduledReminder
import com.trackr.core.model.TransitCodeProvider
import com.trackr.feature.me.resources.Res as MeRes
import com.trackr.feature.me.resources.me_about_app
import com.trackr.feature.me.resources.me_about_device_desc
import com.trackr.feature.me.resources.me_about_device_title
import com.trackr.feature.me.resources.me_about_title
import com.trackr.feature.me.resources.me_amap_title
import com.trackr.feature.me.resources.me_arrival_alert
import com.trackr.feature.me.resources.me_arrival_alert_desc
import com.trackr.feature.me.resources.me_auto_stop_after_boarding
import com.trackr.feature.me.resources.me_auto_stop_after_boarding_desc
import com.trackr.feature.me.resources.me_background_location
import com.trackr.feature.me.resources.me_background_location_desc_off
import com.trackr.feature.me.resources.me_background_location_desc_on
import com.trackr.feature.me.resources.me_export_boarding_trace
import com.trackr.feature.me.resources.me_export_boarding_trace_desc
import com.trackr.feature.me.resources.me_location_mode_title
import com.trackr.feature.me.resources.me_location_mode_desc
import com.trackr.feature.me.resources.me_location_policy_title
import com.trackr.feature.me.resources.me_location_policy_desc
import com.trackr.feature.me.resources.me_voice_alerts
import com.trackr.feature.me.resources.me_voice_alerts_desc
import com.trackr.feature.me.resources.me_data_source
import com.trackr.feature.me.resources.me_data_source_desc
import com.trackr.feature.me.resources.me_data_source_manage
import com.trackr.feature.me.resources.me_data_source_sheet_hint
import com.trackr.feature.me.resources.me_elder_mode
import com.trackr.feature.me.resources.me_elder_mode_desc
import com.trackr.feature.me.resources.me_group_display
import com.trackr.feature.me.resources.me_group_interaction
import com.trackr.feature.me.resources.me_predictive_back_gesture
import com.trackr.feature.me.resources.me_predictive_back_gesture_desc
import com.trackr.feature.me.resources.me_predictive_back_preview
import com.trackr.feature.me.resources.me_predictive_back_preview_desc
import com.trackr.feature.me.resources.me_rail_mode
import com.trackr.feature.me.resources.me_rail_mode_desc
import com.trackr.feature.me.resources.me_group_map
import com.trackr.feature.me.resources.me_group_notify
import com.trackr.feature.me.resources.me_group_travel
import com.trackr.feature.me.resources.me_city_update_desc
import com.trackr.feature.me.resources.me_city_update_title
import com.trackr.feature.me.resources.me_metro_cities_desc
import com.trackr.feature.me.resources.me_metro_cities_title
import com.trackr.feature.me.resources.me_weather_desc
import com.trackr.feature.me.resources.me_weather_title
import com.trackr.feature.me.resources.me_live_notify
import com.trackr.feature.me.resources.me_live_notify_desc
import com.trackr.feature.me.resources.me_lockscreen
import com.trackr.feature.me.resources.me_lockscreen_full
import com.trackr.feature.me.resources.me_lockscreen_hidden
import com.trackr.feature.me.resources.me_notify_broken
import com.trackr.feature.me.resources.me_notify_broken_channel
import com.trackr.feature.me.resources.me_notify_broken_live
import com.trackr.feature.me.resources.me_notify_broken_permission
import com.trackr.feature.me.resources.me_notify_fix
import com.trackr.feature.me.resources.me_reminders
import com.trackr.feature.me.resources.me_reminders_count
import com.trackr.feature.me.resources.me_reminders_empty
import com.trackr.feature.me.resources.me_reminders_empty_hint
import com.trackr.feature.me.resources.me_reminders_none
import com.trackr.feature.me.resources.me_live_update_desc
import com.trackr.feature.me.resources.me_live_update_name
import com.trackr.feature.me.resources.me_status_chip_off
import com.trackr.feature.me.resources.me_status_chip_on
import com.trackr.feature.me.resources.me_status_chip_settings
import com.trackr.feature.me.resources.me_status_chip_unsupported
import com.trackr.feature.me.resources.me_title
import com.trackr.feature.me.resources.me_transit_code_button
import com.trackr.feature.me.resources.me_transit_code_button_desc
import com.trackr.feature.me.resources.me_version
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.vectorResource

/**
 * 「我的」页（v3）：分组「显示」（长辈版开关）「出行」「通知」「地图」「关于」。
 * 无状态，只有哪个对话框 / Sheet 开着是本地状态。
 */
@Composable
fun MeScreen(
    state: MeUiState,
    onEvent: (MeEvent) -> Unit,
    modifier: Modifier = Modifier
) {
    var showTransitCodeDialog by rememberSaveable { mutableStateOf(false) }
    var showAlertThresholdDialog by rememberSaveable { mutableStateOf(false) }
    var showRailModeDialog by rememberSaveable { mutableStateOf(false) }
    var showLocationPolicyDialog by rememberSaveable { mutableStateOf(false) }
    var showLocateModeDialog by rememberSaveable { mutableStateOf(false) }
    var showRemindersSheet by rememberSaveable { mutableStateOf(false) }
    var showDataSourceSheet by rememberSaveable { mutableStateOf(false) }
    // 状态栏胶囊「去开启」的说明弹窗：只有用户自己点进来时才出现，开始追踪时不弹（issue #29）
    var showLiveUpdateGuide by rememberSaveable { mutableStateOf(false) }


    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val layoutDirection = LocalLayoutDirection.current
    val themeModeLabels = mapOf(
        ThemeMode.System to stringResource(MeRes.string.me_theme_system),
        ThemeMode.Light to stringResource(MeRes.string.me_theme_light),
        ThemeMode.Dark to stringResource(MeRes.string.me_theme_dark)
    )

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { MeMessageHost(state.userMessages, Modifier.padding(bottom = LocalBottomBarHeight.current)) { onEvent(MeEvent.MessageShown(it)) } },
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(MeRes.string.me_title), fontWeight = FontWeight.Bold) },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .consumeWindowInsets(innerPadding),
            contentPadding = PaddingValues(
                start = innerPadding.calculateStartPadding(layoutDirection) + 16.dp,
                top = innerPadding.calculateTopPadding() + 8.dp,
                end = innerPadding.calculateEndPadding(layoutDirection) + 16.dp,
                bottom = innerPadding.calculateBottomPadding() + LocalBottomBarHeight.current + 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // 长辈版开关（SettingsRepository.uiMode）
            item(key = "group_display", contentType = "settings_group") {
                SettingsGroup(title = stringResource(MeRes.string.me_group_display)) {
                    SwitchRow(
                        title = stringResource(MeRes.string.me_elder_mode),
                        subtitle = stringResource(MeRes.string.me_elder_mode_desc),
                        checked = state.elderMode,
                        onCheckedChange = { onEvent(MeEvent.SetElderMode(it)) }
                    )
                    GroupDivider()
                    SettingRow(
                        title = stringResource(MeRes.string.me_rail_mode),
                        subtitle = stringResource(MeRes.string.me_rail_mode_desc),
                        value = railModeLabel(state.railMode),
                        onClick = { showRailModeDialog = true }
                    )
                    GroupDivider()
                    SettingRow(
                        title = stringResource(MeRes.string.theme_title),
                        value = themeModeLabels.getValue(state.themeMode),
                        onClick = { onEvent(MeEvent.OpenThemeSettings) }
                    )
                }
            }

            // 交互体验优化：系统支持（Android 14+）时才显示，副标题说清楚开关管的是侧滑返回预览
            if (predictiveBackGestureSupported()) {
                item(key = "group_interaction", contentType = "settings_group") {
                    SettingsGroup(title = stringResource(MeRes.string.me_group_interaction)) {
                        SwitchRow(
                            title = stringResource(MeRes.string.me_predictive_back_gesture),
                            subtitle = stringResource(MeRes.string.me_predictive_back_gesture_desc),
                            checked = state.predictiveBackGesture,
                            onCheckedChange = { onEvent(MeEvent.SetPredictiveBackGesture(it)) },
                            modifier = Modifier.testTag("row_predictive_back_gesture")
                        )
                        GroupDivider()
                        SettingRow(
                            title = stringResource(MeRes.string.me_predictive_back_preview),
                            subtitle = stringResource(MeRes.string.me_predictive_back_preview_desc),
                            onClick = { onEvent(MeEvent.OpenPredictiveBackPreview) },
                            modifier = Modifier.testTag("row_predictive_back_preview")
                        )
                    }
                }
            }

            item(key = "group_trip", contentType = "settings_group") {
                SettingsGroup(title = stringResource(MeRes.string.me_group_travel)) {
                    SettingRow(
                        title = stringResource(MeRes.string.me_location_mode_title),
                        subtitle = stringResource(MeRes.string.me_location_mode_desc),
                        value = locateModeLabel(state.locateMode),
                        onClick = { showLocateModeDialog = true },
                        modifier = Modifier.testTag("row_location_mode")
                    )
                    GroupDivider()
                    SettingRow(
                        title = stringResource(MeRes.string.me_location_policy_title),
                        subtitle = stringResource(MeRes.string.me_location_policy_desc),
                        value = locationPolicyLabel(state.locationPolicy),
                        onClick = { showLocationPolicyDialog = true },
                        modifier = Modifier.testTag("row_location_policy")
                    )
                    GroupDivider()
                    SettingRow(
                        title = stringResource(MeRes.string.me_weather_title),
                        subtitle = stringResource(MeRes.string.me_weather_desc),
                        onClick = { onEvent(MeEvent.OpenWeather) },
                        modifier = Modifier.testTag("row_weather")
                    )
                    GroupDivider()
                    SettingRow(
                        title = stringResource(MeRes.string.me_metro_cities_title),
                        subtitle = stringResource(MeRes.string.me_metro_cities_desc),
                        onClick = { onEvent(MeEvent.OpenMetroCities) },
                        modifier = Modifier.testTag("row_metro_cities")
                    )
                    GroupDivider()
                    SettingRow(
                        title = stringResource(MeRes.string.me_city_update_title),
                        subtitle = stringResource(MeRes.string.me_city_update_desc),
                        onClick = { onEvent(MeEvent.OpenCityDataUpdate) },
                        modifier = Modifier.testTag("row_city_update")
                    )
                    GroupDivider()
                    // 数据来源与其他设置项一致：标准列表导航行，右侧只显示当前数据源名称（单行截断）
                    SettingRow(
                        title = stringResource(MeRes.string.me_data_source),
                        subtitle = stringResource(MeRes.string.me_data_source_desc),
                        value = activeSourceDisplayName(state.customSource),
                        valueColor = if (state.customSource.isConfigured) null else TrackrTheme.colors.warn,
                        onClick = {
                            if (sourceChoices(state.customSource).isEmpty()) {
                                onEvent(MeEvent.OpenDataSource)
                            } else {
                                showDataSourceSheet = true
                            }
                        },
                        modifier = Modifier.testTag("row_data_source")
                    )
                    GroupDivider()
                    SwitchRow(
                        title = stringResource(MeRes.string.me_transit_code_button),
                        subtitle = stringResource(MeRes.string.me_transit_code_button_desc),
                        checked = state.showTransitCodeButton,
                        onCheckedChange = { onEvent(MeEvent.SetShowTransitCodeButton(it)) }
                    )
                    GroupDivider()
                    SettingRow(
                        title = stringResource(Res.string.transit_code),
                        value = transitCodeLabel(state.preferredTransitCode),
                        onClick = { showTransitCodeDialog = true }
                    )
                    GroupDivider()
                    SettingRow(
                        title = stringResource(MeRes.string.me_arrival_alert),
                        subtitle = stringResource(MeRes.string.me_arrival_alert_desc),
                        value = alertThresholdLabel(state.alertThresholdStops),
                        onClick = { showAlertThresholdDialog = true }
                    )
                    GroupDivider()
                    SwitchRow(
                        title = stringResource(MeRes.string.me_auto_stop_after_boarding),
                        subtitle = stringResource(MeRes.string.me_auto_stop_after_boarding_desc),
                        checked = state.autoStopAfterBoarding,
                        onCheckedChange = { onEvent(MeEvent.SetAutoStopAfterBoarding(it)) }
                    )
                    state.backgroundLocationGranted?.let { granted ->
                        GroupDivider()
                        SettingRow(
                            title = stringResource(MeRes.string.me_background_location),
                            subtitle = stringResource(
                                if (granted) MeRes.string.me_background_location_desc_on
                                else MeRes.string.me_background_location_desc_off
                            ),
                            value = stringResource(
                                if (granted) MeRes.string.me_status_chip_on else MeRes.string.me_notify_fix
                            ),
                            valueColor = if (granted) null else TrackrTheme.colors.warn,
                            onClick = { if (!granted) onEvent(MeEvent.RequestBackgroundLocation) }
                        )
                    }
                    if (state.canExportBoardingTrace) {
                        GroupDivider()
                        SettingRow(
                            title = stringResource(MeRes.string.me_export_boarding_trace),
                            subtitle = stringResource(MeRes.string.me_export_boarding_trace_desc),
                            onClick = { onEvent(MeEvent.ExportBoardingTrace) }
                        )
                    }
                    GroupDivider()
                    SwitchRow(
                        title = stringResource(MeRes.string.me_voice_alerts),
                        subtitle = stringResource(MeRes.string.me_voice_alerts_desc),
                        checked = state.voiceAlerts,
                        onCheckedChange = { onEvent(MeEvent.SetVoiceAlerts(it)) }
                    )
                    GroupDivider()
                    SettingRow(
                        title = stringResource(MeRes.string.me_reminders),
                        subtitle = state.remindersSubtitle,
                        value = if (state.reminders.isEmpty()) stringResource(MeRes.string.me_reminders_none) else stringResource(MeRes.string.me_reminders_count, state.reminders.size),
                        onClick = { showRemindersSheet = true }
                    )
                }
            }

            item(key = "group_notification", contentType = "settings_group") {
                SettingsGroup(title = stringResource(MeRes.string.me_group_notify)) {
                    SwitchRow(
                        title = stringResource(MeRes.string.me_live_notify),
                        subtitle = stringResource(MeRes.string.me_live_notify_desc),
                        checked = state.isLiveNotificationEnabled,
                        onCheckedChange = { onEvent(MeEvent.SetLiveNotificationEnabled(it)) }
                    )
                    GroupDivider()
                    SwitchRow(
                        title = stringResource(MeRes.string.me_lockscreen),
                        subtitle = if (state.showOnLockScreen) {
                            stringResource(MeRes.string.me_lockscreen_full)
                        } else {
                            stringResource(MeRes.string.me_lockscreen_hidden)
                        },
                        checked = state.showOnLockScreen,
                        onCheckedChange = { onEvent(MeEvent.SetShowOnLockScreen(it)) }
                    )
                    // 系统那边把提醒关了 / 降级了：说清楚是哪一项，点一下直达对应设置页
                    state.notificationHealth?.let { health ->
                        GroupDivider()
                        SettingRow(
                            title = stringResource(MeRes.string.me_notify_broken),
                            subtitle = when {
                                !health.notificationsEnabled ->
                                    stringResource(MeRes.string.me_notify_broken_permission)
                                !health.alertChannelAudible ->
                                    stringResource(MeRes.string.me_notify_broken_channel)
                                else -> stringResource(MeRes.string.me_notify_broken_live)
                            },
                            value = stringResource(MeRes.string.me_notify_fix),
                            valueColor = TrackrTheme.colors.warn,
                            onClick = { onEvent(MeEvent.OpenAlertChannelSettings) },
                            modifier = Modifier.testTag("row_notify_broken")
                        )
                    }
                    state.liveUpdate?.let { liveUpdate ->
                        GroupDivider()
                        SettingRow(
                            title = stringResource(MeRes.string.me_live_update_name),
                            subtitle = if (liveUpdate.supported) {
                                stringResource(MeRes.string.me_live_update_desc)
                            } else {
                                stringResource(MeRes.string.me_status_chip_unsupported)
                            },
                            value = when {
                                !liveUpdate.supported -> stringResource(MeRes.string.me_status_chip_settings)
                                liveUpdate.allowed -> stringResource(MeRes.string.me_status_chip_on)
                                else -> stringResource(MeRes.string.me_status_chip_off)
                            },
                            valueColor = if (liveUpdate.supported && !liveUpdate.allowed) {
                                TrackrTheme.colors.warn
                            } else {
                                null
                            },
                            // 支持但没开：先说明开了有什么用，再去系统设置；已开 / 不支持直接跳设置
                            onClick = {
                                if (liveUpdate.supported && !liveUpdate.allowed) {
                                    showLiveUpdateGuide = true
                                } else {
                                    onEvent(MeEvent.OpenLiveUpdateSettings)
                                }
                            }
                        )
                    }
                }
            }

            item(key = "group_map", contentType = "settings_group") {
                SettingsGroup(title = stringResource(MeRes.string.me_group_map)) {
                    SettingRow(
                        title = stringResource(MeRes.string.me_amap_title),
                        subtitle = state.amapKeyStatus,
                        onClick = { onEvent(MeEvent.OpenAmapKey) },
                        modifier = Modifier.testTag("row_amap_key"),
                        subtitleModifier = Modifier.testTag("text_amap_key_status")
                    )
                }
            }

            item(key = "group_about", contentType = "settings_group") {
                SettingsGroup(title = stringResource(MeRes.string.me_about_title)) {
                    if (state.canShowAboutDevice) {
                        SettingRow(
                            title = stringResource(MeRes.string.me_about_device_title),
                            subtitle = stringResource(MeRes.string.me_about_device_desc),
                            onClick = { onEvent(MeEvent.OpenAboutDevice) },
                            modifier = Modifier.testTag("row_about_device")
                        )
                        GroupDivider()
                    }
                    SettingRow(
                        title = stringResource(MeRes.string.me_about_app),
                        value = state.versionName?.let { stringResource(MeRes.string.me_version, it) },
                        onClick = { onEvent(MeEvent.OpenAbout) }
                    )
                }
            }
        }
    }

    val liveUpdateStatus = state.liveUpdate
    if (showLiveUpdateGuide && liveUpdateStatus != null) {
        LiveUpdateGuideDialog(
            onDismissRequest = { showLiveUpdateGuide = false },
            onGoToSettings = {
                showLiveUpdateGuide = false
                onEvent(MeEvent.OpenLiveUpdateSettings)
            }
        )
    }

    if (showTransitCodeDialog) {
        ChoiceDialog(
            title = stringResource(Res.string.transit_code),
            options = TransitCodeProvider.entries,
            selected = state.preferredTransitCode,
            label = ::transitCodeLabel,
            onSelect = {
                onEvent(MeEvent.SetTransitCode(it))
                showTransitCodeDialog = false
            },
            onDismiss = { showTransitCodeDialog = false }
        )
    }

    if (showAlertThresholdDialog) {
        ChoiceDialog(
            title = stringResource(MeRes.string.me_arrival_alert),
            options = ALERT_THRESHOLD_CHOICES,
            selected = state.alertThresholdStops,
            label = ::alertThresholdLabel,
            onSelect = {
                onEvent(MeEvent.SetAlertThresholdStops(it))
                showAlertThresholdDialog = false
            },
            onDismiss = { showAlertThresholdDialog = false }
        )
    }

    if (showRailModeDialog) {
        ChoiceDialog(
            title = stringResource(MeRes.string.me_rail_mode),
            options = RailMode.entries,
            selected = state.railMode,
            label = ::railModeLabel,
            onSelect = {
                onEvent(MeEvent.SetRailMode(it))
                showRailModeDialog = false
            },
            onDismiss = { showRailModeDialog = false }
        )
    }

    if (showLocateModeDialog) {
        ChoiceDialog(
            title = stringResource(MeRes.string.me_location_mode_title),
            options = NearbyLocateMode.entries,
            selected = state.locateMode,
            label = ::locateModeLabel,
            onSelect = {
                onEvent(MeEvent.SetLocateMode(it))
                showLocateModeDialog = false
            },
            onDismiss = { showLocateModeDialog = false }
        )
    }

    if (showLocationPolicyDialog) {
        ChoiceDialog(
            title = stringResource(MeRes.string.me_location_policy_title),
            options = NearbyLocationPolicy.entries,
            selected = state.locationPolicy,
            label = ::locationPolicyLabel,
            onSelect = {
                onEvent(MeEvent.SetLocationPolicy(it))
                showLocationPolicyDialog = false
            },
            onDismiss = { showLocationPolicyDialog = false }
        )
    }

    if (showRemindersSheet) {
        RemindersSheet(
            reminders = state.reminders,
            onDismiss = { showRemindersSheet = false },
            onToggle = { id, enabled -> onEvent(MeEvent.ToggleReminder(id, enabled)) },
            onOpen = { id ->
                showRemindersSheet = false
                onEvent(MeEvent.OpenReminder(id))
            }
        )
    }

    if (showDataSourceSheet) {
        val choices = sourceChoices(state.customSource)
        if (choices.isEmpty()) {
            // 规则在弹窗打开期间被清空（例如外部修改）：退回管理页
            LaunchedEffect(Unit) {
                showDataSourceSheet = false
                onEvent(MeEvent.OpenDataSource)
            }
        } else {
            DataSourceSheet(
                choices = choices,
                onSelect = { digest ->
                    showDataSourceSheet = false
                    onEvent(MeEvent.UseDataSourceRule(digest))
                },
                onManage = {
                    showDataSourceSheet = false
                    onEvent(MeEvent.OpenDataSource)
                },
                onDismiss = { showDataSourceSheet = false }
            )
        }
    }
}

private fun transitCodeLabel(provider: TransitCodeProvider): String = when (provider) {
    TransitCodeProvider.ASK_ALWAYS -> "每次询问"
    TransitCodeProvider.ALIPAY -> "支付宝"
    TransitCodeProvider.UNIONPAY -> "云闪付"
}

private fun alertThresholdLabel(stops: Int): String = "提前 $stops 站"

private fun railModeLabel(mode: RailMode): String = when (mode) {
    RailMode.Horizontal -> "横排"
    RailMode.Vertical -> "竖排"
}

private fun locateModeLabel(mode: NearbyLocateMode): String = when (mode) {
    NearbyLocateMode.AUTO -> "自动定位"
    NearbyLocateMode.MANUAL -> "仅手动刷新"
    NearbyLocateMode.OFF -> "关闭定位"
}

private fun locationPolicyLabel(policy: NearbyLocationPolicy): String = when (policy) {
    NearbyLocationPolicy.PRECISE -> "精准定位"
    NearbyLocationPolicy.NEIGHBORHOOD -> "街区模糊（推荐）"
    NearbyLocationPolicy.CITY_CENTER -> "仅城市中心"
}


/** 设置分组卡片统一 24dp 圆角（红线 8 的外层半径） */
private val MeSettingsGroupShape = RoundedCornerShape(24.dp)

/** 设置行右侧值最大宽度：保证左侧标题始终留出足够空间，不被右侧长值挤压 */
private val SettingValueMaxWidth = 144.dp

/** 一组设置：小号主色组标题 + 圆角卡片；行之间由调用方放 [GroupDivider] */
@Composable
private fun SettingsGroup(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MeSettingsGroupShape,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ),
            content = content
        )
    }
}

@Composable
private fun GroupDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    )
}

/** 行的左边：标题 + 可选副标题 */
@Composable
private fun RowTexts(
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
    subtitleModifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = subtitleModifier.padding(top = 2.dp)
            )
        }
    }
}

/** 可点的行：标题、副标题，右边值 + 箭头 */
@Composable
private fun SettingRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    value: String? = null,
    valueColor: Color? = null,
    subtitleModifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RowTexts(
            title = title,
            subtitle = subtitle,
            modifier = Modifier.weight(1f),
            subtitleModifier = subtitleModifier
        )
        if (value != null) {
            Spacer(Modifier.width(12.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = valueColor ?: MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = SettingValueMaxWidth)
            )
        }
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = vectorResource(Res.drawable.ic_chevron_right),
            contentDescription = null,
            tint = valueColor ?: MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * 「数据来源」底部弹窗：每份已导入的规则独占一行，完整显示规则名称、schema 徽标、
 * 域名与「使用中」状态；底部「管理数据来源」进入已有的数据源管理页。
 */
@Composable
private fun DataSourceSheet(
    choices: List<SourceChoice>,
    onSelect: (String) -> Unit,
    onManage: () -> Unit,
    onDismiss: () -> Unit
) {
    TrackrBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 12.dp)
        ) {
            Text(
                text = stringResource(MeRes.string.me_data_source),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = stringResource(MeRes.string.me_data_source_sheet_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState())
                    .selectableGroup()
                    .testTag("data_source_sheet_list")
            ) {
                choices.forEach { choice ->
                    SourceSheetRow(choice = choice, onSelect = { onSelect(choice.digest) })
                }
            }
            HorizontalDivider(
                modifier = Modifier.padding(top = 4.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            )
            TextButton(
                onClick = onManage,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .testTag("data_source_sheet_manage")
            ) {
                Text(text = stringResource(MeRes.string.me_data_source_manage))
            }
        }
    }
}

/** 弹窗中的一份规则：单选圆点 + 规则名（最多两行）+ schema 徽标 + 域名 + 使用中 */
@Composable
private fun SourceSheetRow(
    choice: SourceChoice,
    onSelect: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("data_source_sheet_${choice.digest}")
            .selectable(selected = choice.active, role = Role.RadioButton, onClick = onSelect)
            .heightIn(min = 56.dp)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = choice.active, onClick = null)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = choice.label,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (choice.active) FontWeight.SemiBold else null,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                choice.badge?.let { badge ->
                    Spacer(Modifier.width(8.dp))
                    SourceTag(
                        text = badge,
                        container = MaterialTheme.colorScheme.secondaryContainer,
                        content = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
            if (choice.hosts.isNotBlank()) {
                Text(
                    text = choice.hosts,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
        if (choice.active) {
            Spacer(Modifier.width(8.dp))
            SourceTag(
                text = "使用中",
                container = MaterialTheme.colorScheme.primary,
                content = MaterialTheme.colorScheme.onPrimary
            )
        }
    }
}

/** 小标签：schema 版本徽标与「使用中」共用 */
@Composable
private fun SourceTag(
    text: String,
    container: Color,
    content: Color
) {
    Surface(shape = MaterialTheme.shapes.small, color = container) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = content,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}
/** 开关行：整行可点 */
@Composable
private fun SwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RowTexts(title = title, subtitle = subtitle, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** 单选对话框：点选项即选中并关闭；只有「取消」按钮 */
@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.selectableGroup()) {
                options.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(
                                selected = option == selected,
                                role = Role.RadioButton,
                                onClick = { onSelect(option) }
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = option == selected, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(text = label(option), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) }
        }
    )
}

/** 定时提醒列表：开关在这里，改和删在编辑页 */
@Composable
private fun RemindersSheet(
    reminders: List<ScheduledReminder>,
    onDismiss: () -> Unit,
    onToggle: (id: String, enabled: Boolean) -> Unit,
    onOpen: (id: String) -> Unit
) {
    // 跳过半展开：锚点只有收起 / 完全展开
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
    )
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(MeRes.string.me_reminders),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = stringResource(MeRes.string.me_reminders_count, reminders.size),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (reminders.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = vectorResource(Res.drawable.ic_clock),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(40.dp)
                )
                Text(
                    text = stringResource(MeRes.string.me_reminders_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(top = 12.dp)
                )
                Text(
                    text = stringResource(MeRes.string.me_reminders_empty_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)
            ) {
                items(
                    items = reminders,
                    key = { it.id },
                    contentType = { "reminder" }
                ) { reminder ->
                    ReminderItem(
                        reminder = reminder,
                        onToggle = { onToggle(reminder.id, it) },
                        onClick = { onOpen(reminder.id) }
                    )
                }
            }
        }
    }
}

/** 一条提醒：时间、重复标签、线路、上车站；关着的变淡 */
@Composable
private fun ReminderItem(
    reminder: ScheduledReminder,
    onToggle: (Boolean) -> Unit,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("reminder_${reminder.id}")
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .alpha(if (reminder.enabled) 1f else 0.5f)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = reminder.formatTime(),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = shortRepeatText(reminder.daysOfWeek),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Text(
                text = if (reminder.isRouteReminder) {
                    if (reminder.endStopName.isNotBlank() && !reminder.lineName.contains(reminder.endStopName)) {
                        "${reminder.lineName} · ${reminder.endStopName}"
                    } else {
                        reminder.lineName
                    }
                } else {
                    "${reminder.lineName} → ${reminder.endStopName}"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 2.dp)
            )
            Text(
                text = buildString {
                    if (reminder.targetStopName.isNotBlank()) {
                        append(if (reminder.isRouteReminder) "${reminder.targetStopName} 候车" else "${reminder.targetStopName} 上车")
                    }
                    if (reminder.autoStartLiveTracking) {
                        if (isNotEmpty()) append(" · ")
                        append("到点自动追踪")
                        if (reminder.hasEndTime) {
                            append(" · ${reminder.formatEndTime()} 结束")
                        }
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = reminder.enabled, onCheckedChange = onToggle)
    }
}
