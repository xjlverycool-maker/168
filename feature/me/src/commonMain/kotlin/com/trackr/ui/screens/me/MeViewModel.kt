package com.trackr.ui.screens.me

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.trackr.core.data.repository.AmapKeyRepository
import com.trackr.core.data.repository.LocationConsentRequester
import com.trackr.core.data.repository.LocationPrivacyRepository
import com.trackr.core.data.repository.SettingsRepository
import com.trackr.core.domain.platform.BoardingTraceLog
import com.trackr.core.domain.platform.DeviceInfoProvider
import com.trackr.core.domain.math.NearbyLocationPolicy
import com.trackr.core.domain.platform.LocationSource
import com.trackr.core.domain.privacy.LocationPrivacyDefaults
import com.trackr.core.domain.privacy.NearbyLocateMode
import com.trackr.core.model.CustomSourceConfig
import com.trackr.core.model.ScheduledReminder
import com.trackr.core.model.TransitCodeProvider
import com.trackr.core.model.RailMode
import com.trackr.core.model.ThemeMode
import com.trackr.core.model.UiMode
import com.trackr.data.repository.IScheduledReminderRepository
import com.trackr.ui.platform.LiveUpdateAccess
import com.trackr.ui.platform.LiveUpdateStatus
import com.trackr.ui.platform.NotificationHealth
import com.trackr.ui.platform.NotificationHealthAccess
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 「我的」页状态（v3 分组：出行、通知、地图、关于）。
 *
 * @param alertThresholdStops 到站前提醒：车离上车站还有几站时提醒（1–3）
 * @param remindersSubtitle 「定时提醒」那一行的副标题（最早一条开着的提醒）；没有提醒为 null
 * @param liveUpdate 实时活动通知支持没支持、开没开；平台没有这项（iOS）或实时通知关着时为 null，不显示那一行
 * @param notificationHealth 通知可靠性体检；全正常或平台没有这项（iOS）时为 null，不显示那一行
 * @param amapKeyStatus 「高德 Key」那一行的状态文字
 * @param versionName 「关于」那一行显示的版本号；读不到为 null
 * @param showTransitCodeButton 「乘车码」按钮显不显示：首页悬浮按钮和线路页、站点页底栏的圆钮都听它（`SettingsRepository.showTransitCodeButton`）
 * @param autoStopAfterBoarding 上车后自动结束追踪（issue #32）：单线路和一起等判出已上车就结束，路线不受影响
 * @param canExportBoardingTrace 有没有「导出上车判定记录」那一行（issue #49）：平台没有判定记录（iOS）时不显示
 * @param voiceAlerts 语音播报提醒（issue #52）：追踪提醒同时朗读出来
 * @param elderMode 长辈版开关（`SettingsRepository.uiMode` 是不是 Elder）
 */
data class MeUiState(
    /** 用户自行接入的数据源；Trackr 不内置任何数据源 */
    val customSource: CustomSourceConfig = CustomSourceConfig(),
    val preferredTransitCode: TransitCodeProvider = TransitCodeProvider.ASK_ALWAYS,
    val showTransitCodeButton: Boolean = true,
    val autoStopAfterBoarding: Boolean = true,
    /** 后台定位（「始终允许」）：true = 已开启，false = 未开启，null = 不需要显示（未开自动结束或平台不需要） */
    val backgroundLocationGranted: Boolean? = null,
    val canExportBoardingTrace: Boolean = false,
    /** 有没有「关于本机」入口：平台提供本机信息采集能力（Android）时才显示 */
    val canShowAboutDevice: Boolean = false,
    val voiceAlerts: Boolean = false,
    val alertThresholdStops: Int = 2,
    val reminders: List<ScheduledReminder> = emptyList(),
    val remindersSubtitle: String? = null,
    val isLiveNotificationEnabled: Boolean = true,
    val showOnLockScreen: Boolean = true,
    val liveUpdate: LiveUpdateStatus? = null,
    /** 只在系统那边确实断了（没权限 / 渠道被降级）时才有值，正常时 null */
    val notificationHealth: NotificationHealth? = null,
    val amapKeyStatus: String = amapKeyStatusText(hasMapKey = false, canShowMap = false),
    val versionName: String? = null,
    val elderMode: Boolean = false,
    val railMode: RailMode = RailMode.Horizontal,
    /** 预测性返回手势（Android 14+ 侧滑实时预览上一级），默认开 */
    val predictiveBackGesture: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.System,
    /** 出网坐标精度档位：精准定位 / 街区模糊（默认）/ 仅城市中心 */
    val locationPolicy: NearbyLocationPolicy = NearbyLocationPolicy.DEFAULT,
    /** 附近站点定位模式：AUTO 自动（90 秒 + 100 米阈值）/ MANUAL 仅手动 / OFF 关闭 */
    val locateMode: NearbyLocateMode = NearbyLocateMode.OFF,
    /** 是否已同意第三方定位告知（未同意时自动 / 手动定位不可选，需先重新同意） */
    val locationConsented: Boolean = false,
    val userMessages: List<UserMessage> = emptyList()
)

/** 「我的」页的事件。`Open*` 由 Route 处理（导航），其余交给 [MeViewModel.onEvent] */
sealed interface MeEvent {
    data class SetTransitCode(val provider: TransitCodeProvider) : MeEvent
    data class SetShowTransitCodeButton(val visible: Boolean) : MeEvent
    data class SetAutoStopAfterBoarding(val enabled: Boolean) : MeEvent
    /** 申请「始终允许」后台定位权限（issue #49） */
    data object RequestBackgroundLocation : MeEvent
    /** 把判上车的判定记录交给系统分享面板（issue #49） */
    data object ExportBoardingTrace : MeEvent
    data class SetVoiceAlerts(val enabled: Boolean) : MeEvent
    data class SetAlertThresholdStops(val stops: Int) : MeEvent
    data class ToggleReminder(val id: String, val enabled: Boolean) : MeEvent
    data class SetLiveNotificationEnabled(val enabled: Boolean) : MeEvent
    data class SetShowOnLockScreen(val enabled: Boolean) : MeEvent
    data object OpenLiveUpdateSettings : MeEvent

    /** 到站强提醒被系统降级 / 关掉时，那一行的「去开启」 */
    data object OpenAlertChannelSettings : MeEvent
    data class SetElderMode(val enabled: Boolean) : MeEvent
    data class SetRailMode(val mode: RailMode) : MeEvent
    data class SetPredictiveBackGesture(val enabled: Boolean) : MeEvent
    data class SetThemeMode(val mode: ThemeMode) : MeEvent
    /** 切换出网位置精度档位（精准定位 / 街区模糊 / 仅城市中心） */
    data class SetLocationPolicy(val policy: NearbyLocationPolicy) : MeEvent
    /** 切换附近站点定位模式（自动 / 仅手动 / 关闭） */
    data class SetLocateMode(val mode: NearbyLocateMode) : MeEvent
    data class MessageShown(val id: Long) : MeEvent

    /** 「我的」页数据源胶囊：直接切到已导入的某份规则 */
    data class UseDataSourceRule(val digest: String) : MeEvent
    data class OpenReminder(val id: String) : MeEvent
    data object OpenAmapKey : MeEvent
    data object OpenDataSource : MeEvent
    data object OpenAbout : MeEvent

    /** 「关于本机」（从「关于」分组进，Android 提供） */
    data object OpenAboutDevice : MeEvent
    /** 返回手势动画预览（从「交互体验优化」分组进）：展示官方预测性返回手势示意 GIF 与图注 */
    data object OpenPredictiveBackPreview : MeEvent
    data object OpenThemeSettings : MeEvent
    /** 天气与生活指数（`:feature:weather`，从「出行」分组进） */
    data object OpenWeather : MeEvent
    /** 城市数据自动更新中心（从「出行」分组进） */
    data object OpenCityDataUpdate : MeEvent

    /** 地铁城市目录（从「出行」分组进）：展示高德地铁城市表全部城市（城市名 + 行政码 + 首字圆标） */
    data object OpenMetroCities : MeEvent
}

/** 点了「导出上车判定记录」但还没有记录（或分享面板打不开）时的提示 */
const val NO_BOARDING_TRACE_MESSAGE = "还没有判定记录：开着「上车后自动结束追踪」追一次车之后再导出"

/** 系统通知设置页打不开时的兜底指引：不能让「去开启」静默无响应 */
const val NOTIFICATION_SETTINGS_OPEN_FAILED = "打不开系统通知设置，请手动进入：系统设置 → 应用 → 追客 → 通知，打开「允许通知」"

/** 到站前提醒能选的站数（和通知上「切换」按钮的 1 → 2 → 3 一致） */
val ALERT_THRESHOLD_CHOICES: List<Int> = listOf(1, 2, 3)

class MeViewModel(
    private val settings: SettingsRepository,
    private val reminderRepository: IScheduledReminderRepository,
    private val amapKeys: AmapKeyRepository,
    private val notices: MeNotices,
    private val liveUpdateAccess: LiveUpdateAccess? = null,
    private val versionName: String? = null,
    private val notificationHealthAccess: NotificationHealthAccess? = null,
    private val boardingTrace: BoardingTraceLog? = null,
    private val locationSource: LocationSource? = null,
    private val switcher: DataSourceSwitcher? = null,
    private val deviceInfoProvider: DeviceInfoProvider? = null,
    /** 位置隐私状态（同意 / 模式 / 精度档位）；iOS 未绑定时为 null，相关行仍可展示但修改不生效 */
    private val locationPrivacyRepository: LocationPrivacyRepository? = null,
    /** 未同意时重新弹出第三方定位明示告知的跨层信号；未绑定时只显示提示文字 */
    private val locationConsentRequester: LocationConsentRequester? = null,
) : ViewModel() {

    private val locationPrivacyState = locationPrivacyRepository?.state
        ?: MutableStateFlow(LocationPrivacyDefaults.INITIAL)

    private val liveUpdateStatus = MutableStateFlow(liveUpdateAccess?.status())

    private val notificationHealthStatus = MutableStateFlow(notificationHealthAccess?.status())

    private val backgroundLocationGranted = MutableStateFlow(locationSource?.hasBackgroundLocationPermission())

    /** 三个平台状态的合流：`combine` 的 5 参数重载已经用满，先把这几个并成一个 */
    private val platformStatus = combine(
        liveUpdateStatus,
        notificationHealthStatus,
        backgroundLocationGranted
    ) { live, health, bgLoc -> PlatformStatus(live, health, bgLoc) }

    private val settingsPart = combine(
        settings.customSource,
        settings.preferredTransitCodeProvider,
        settings.alertThresholdStops,
        settings.isLiveNotificationEnabled,
        settings.showOnLockScreen
    ) { source, code, stops, live, lock -> SettingsPart(source, code, stops, live, lock) }
        .combine(settings.showTransitCodeButton) { part, visible -> part.copy(showTransitCodeButton = visible) }
        .combine(settings.autoStopAfterBoarding) { part, enabled -> part.copy(autoStopAfterBoarding = enabled) }
        .combine(settings.voiceAlerts) { part, enabled -> part.copy(voiceAlerts = enabled) }
        .combine(settings.uiMode) { part, mode -> part.copy(elderMode = mode == UiMode.Elder) }
        .combine(settings.railMode) { part, mode -> part.copy(railMode = mode) }
        .combine(settings.predictiveBackGesture) { part, enabled -> part.copy(predictiveBackGesture = enabled) }
        .combine(settings.themeMode) { part, mode -> part.copy(themeMode = mode) }
        .combine(locationPrivacyState) { part, privacy ->
            part.copy(
                locationPolicy = privacy.policy,
                locateMode = privacy.mode,
                locationConsented = privacy.consent == true
            )
        }

    private val mapKeyStatus = combine(amapKeys.hasMapKey, amapKeys.canShowMap) { has, canShow ->
        amapKeyStatusText(has, canShow)
    }

    val uiState: StateFlow<MeUiState> = combine(
        settingsPart,
        reminderRepository.reminders,
        platformStatus,
        mapKeyStatus,
        notices.messages
    ) { part, reminders, platform, keyStatus, messages ->
        buildState(part, reminders, platform, keyStatus, messages)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = buildState(
            SettingsPart(
                settings.customSource.value,
                settings.preferredTransitCodeProvider.value,
                settings.alertThresholdStops.value,
                settings.isLiveNotificationEnabled.value,
                settings.showOnLockScreen.value,
                settings.showTransitCodeButton.value,
                settings.uiMode.value == UiMode.Elder,
                settings.railMode.value,
                settings.predictiveBackGesture.value,
                settings.autoStopAfterBoarding.value,
                settings.themeMode.value,
                settings.voiceAlerts.value
            ),
            reminderRepository.reminders.value,
            PlatformStatus(liveUpdateStatus.value, notificationHealthStatus.value, backgroundLocationGranted.value),
            amapKeyStatusText(amapKeys.hasMapKey.value, amapKeys.canShowMap.value),
            notices.messages.value
        )
    )

    init {
        notificationHealthAccess?.changes?.let { changes ->
            viewModelScope.launch { changes.collect { notificationHealthStatus.value = it } }
        }
    }

    fun onEvent(event: MeEvent) {
        when (event) {
            is MeEvent.SetTransitCode -> viewModelScope.launch {
                settings.setPreferredTransitCodeProvider(event.provider)
            }
            is MeEvent.SetAlertThresholdStops -> settings.setAlertThresholdStops(event.stops)
            is MeEvent.SetShowTransitCodeButton -> settings.setShowTransitCodeButton(event.visible)
            is MeEvent.SetAutoStopAfterBoarding -> settings.setAutoStopAfterBoarding(event.enabled)
            MeEvent.ExportBoardingTrace -> viewModelScope.launch {
                if (boardingTrace?.share() != true) notices.post(NO_BOARDING_TRACE_MESSAGE)
            }
            is MeEvent.SetVoiceAlerts -> settings.setVoiceAlerts(event.enabled)
            is MeEvent.ToggleReminder -> viewModelScope.launch {
                try {
                    reminderRepository.toggleReminder(event.id, event.enabled)
                } catch (error: Exception) {
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    notices.post(error.message ?: "提醒更新失败，请重试")
                }
            }
            is MeEvent.SetLiveNotificationEnabled -> settings.setLiveNotificationEnabled(event.enabled)
            is MeEvent.SetShowOnLockScreen -> settings.setShowOnLockScreen(event.enabled)
            MeEvent.OpenLiveUpdateSettings -> liveUpdateAccess?.openSettings()
            MeEvent.OpenAlertChannelSettings -> {
                val opened = notificationHealthAccess?.openAlertChannelSettings() ?: false
                if (!opened) notices.post(NOTIFICATION_SETTINGS_OPEN_FAILED)
            }
            // 第 30 步只换主题；长辈版导航和页面在第 31–34 步
            is MeEvent.SetElderMode -> settings.setUiMode(if (event.enabled) UiMode.Elder else UiMode.Standard)
            is MeEvent.SetRailMode -> settings.setRailMode(event.mode)
            is MeEvent.SetPredictiveBackGesture -> settings.setPredictiveBackGesture(event.enabled)
            is MeEvent.SetThemeMode -> settings.setThemeMode(event.mode)
            is MeEvent.SetLocationPolicy -> viewModelScope.launch {
                locationPrivacyRepository?.setPolicy(event.policy)
            }
            is MeEvent.SetLocateMode -> viewModelScope.launch {
                val repo = locationPrivacyRepository ?: return@launch
                if (event.mode != NearbyLocateMode.OFF && repo.state.value.consent != true) {
                    // 系统定位权限已授 ≠ 应用内已同意第三方定位告知；重新唤起告知，避免死锁。
                    // 告知弹窗本身就是明确反馈，避免背后再叠一条 Snackbar。
                    val requester = locationConsentRequester
                    if (requester != null) {
                        requester.requestConsent()
                    } else {
                        notices.post("需要先同意位置授权才能开启自动 / 手动定位")
                    }
                    return@launch
                }
                repo.setMode(event.mode)
            }
            is MeEvent.MessageShown -> notices.consume(event.id)
            is MeEvent.UseDataSourceRule -> {
                val dataSources = switcher ?: return
                val current = dataSources.current
                val rule = current.ruleLibrary.firstOrNull { it.ruleDigest == event.digest } ?: return
                if (current.isActiveRule(rule)) return
                dataSources.save(activateSavedRule(current, rule))
                notices.post("已切换到「${rule.displayName()}」")
            }
            // 导航与系统权限申请由 Route 处理
            is MeEvent.OpenReminder,
            MeEvent.OpenAmapKey,
            MeEvent.OpenDataSource,
            MeEvent.OpenAbout,
            MeEvent.OpenAboutDevice,
            MeEvent.OpenPredictiveBackPreview,
            MeEvent.OpenThemeSettings,
            MeEvent.OpenWeather,
            MeEvent.OpenCityDataUpdate,
            MeEvent.OpenMetroCities,
            MeEvent.RequestBackgroundLocation -> Unit
        }
    }

    /** 回到前台时重查实时活动通知的权限、通知体检与后台定位权限（用户可能刚从系统设置回来） */
    fun onScreenResumed() {
        liveUpdateStatus.value = liveUpdateAccess?.status()
        notificationHealthStatus.value = notificationHealthAccess?.status()
        backgroundLocationGranted.value = locationSource?.hasBackgroundLocationPermission()
    }

    private fun buildState(
        part: SettingsPart,
        reminders: List<ScheduledReminder>,
        platform: PlatformStatus,
        keyStatus: String,
        messages: List<UserMessage>
    ) = MeUiState(
        customSource = part.customSource,
        preferredTransitCode = part.transitCode,
        showTransitCodeButton = part.showTransitCodeButton,
        autoStopAfterBoarding = part.autoStopAfterBoarding,
        backgroundLocationGranted = platform.backgroundLocationGranted.takeIf { part.autoStopAfterBoarding },
        canExportBoardingTrace = boardingTrace != null,
        canShowAboutDevice = deviceInfoProvider != null,
        voiceAlerts = part.voiceAlerts,
        alertThresholdStops = part.alertThresholdStops,
        reminders = reminders,
        remindersSubtitle = remindersRowSubtitle(reminders),
        isLiveNotificationEnabled = part.liveNotification,
        showOnLockScreen = part.showOnLockScreen,
        elderMode = part.elderMode,
        railMode = part.railMode,
        predictiveBackGesture = part.predictiveBackGesture,
        themeMode = part.themeMode,
        locationPolicy = part.locationPolicy,
        locateMode = part.locateMode,
        locationConsented = part.locationConsented,
        // 实时通知关着、或系统通知总开关没开时不显示「实时活动通知」行：
        // 系统通知都没开时它无从生效，通知区只留一条明确的「提醒可能收不到」行动项，避免两条入口互相干扰。
        liveUpdate = platform.liveUpdate?.takeIf {
            part.liveNotification && platform.notificationHealth?.notificationsEnabled != false
        },
        // 只在真有问题时出现，正常时那一行不该占地方
        notificationHealth = platform.notificationHealth?.takeIf { !it.healthy },
        amapKeyStatus = keyStatus,
        versionName = versionName,
        userMessages = messages
    )

    private data class PlatformStatus(
        val liveUpdate: LiveUpdateStatus?,
        val notificationHealth: NotificationHealth?,
        val backgroundLocationGranted: Boolean?
    )

    private data class SettingsPart(
        val customSource: CustomSourceConfig,
        val transitCode: TransitCodeProvider,
        val alertThresholdStops: Int,
        val liveNotification: Boolean,
        val showOnLockScreen: Boolean,
        val showTransitCodeButton: Boolean = true,
        val elderMode: Boolean = false,
        val railMode: RailMode = RailMode.Horizontal,
        val predictiveBackGesture: Boolean = true,
        val autoStopAfterBoarding: Boolean = true,
        val themeMode: ThemeMode = ThemeMode.System,
        val voiceAlerts: Boolean = false,
        val locationPolicy: NearbyLocationPolicy = NearbyLocationPolicy.DEFAULT,
        val locateMode: NearbyLocateMode = NearbyLocateMode.OFF,
        val locationConsented: Boolean = false
    )
}
