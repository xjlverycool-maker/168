package com.trackr.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.trackr.core.data.repository.InMemoryLocationPrivacyRepository
import com.trackr.core.data.repository.LocationConsentRequester
import com.trackr.core.data.repository.LocationPrivacyRepository
import com.trackr.core.navigation.Navigator
import com.trackr.ui.components.LocationConsentDialog
import com.trackr.core.designsystem.icon.TrackrIcons
import com.trackr.core.designsystem.theme.TrackrTheme
import com.trackr.core.navigation.ScreenKey
import com.trackr.ui.navigation.LocalAppViewModelStoreOwner
import com.trackr.ui.navigation.dropUnlessResumed
import com.trackr.feature.bus.home.BusHomeViewModel
import com.trackr.ui.screens.routeplan.ProvideAmapMapSession
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

/**
 * 始终包一层 [ProvideAmapMapSession]，`enabled` 交给它决定建不建地图会话。
 *
 * 不能写成 `if (enabled) ProvideAmapMapSession(content) else content()`：那样 consent 从 false 翻成 true 时，
 * `content` 的调用位置在两支之间切换，整棵 `TrackrNavApp` 子树被销毁重建，`rememberSaveable` 的返回栈丢失，
 * 「同意并继续」里的 `navigator.selectTab(RoutePlan)` 作用在旧实例上，用户实际停在上一个页面。
 */
@Composable
internal actual fun PlatformHost(enabled: Boolean, content: @Composable () -> Unit) {
    val activity = LocalActivity.current as? ComponentActivity
    val darkTheme = TrackrTheme.isDark
    LaunchedEffect(activity, darkTheme) {
        activity?.let {
            val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { darkTheme }
            it.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                it.window.isNavigationBarContrastEnforced = false
            }
        }
    }
    ProvideAmapMapSession(enabled = enabled, content = content)
}

@Composable
internal actual fun bottomTabIcon(key: ScreenKey, selected: Boolean): ImageVector = when (key) {
    ScreenKey.Home -> if (selected) TrackrIcons.DirectionsBusFilled else TrackrIcons.DirectionsBus
    ScreenKey.RoutePlan -> if (selected) TrackrIcons.AltRouteFilled else TrackrIcons.AltRoute
    ScreenKey.Discover -> if (selected) TrackrIcons.ExploreFilled else TrackrIcons.ExploreOutlined
    ScreenKey.More -> if (selected) TrackrIcons.PersonFilled else TrackrIcons.Person
    else -> error("$key 不是顶层页签")
}

/**
 * 权限引导：首次进入必须先展示第三方定位明示告知（[LocationConsentDialog]），
 * 用户同意后才申请系统定位权限并激活自动定位；拒绝则只落 OFF、不申请定位权限。
 */
@Composable
internal actual fun PermissionOnboarding(afterOnboarding: @Composable () -> Unit) {
    // 首页 ViewModel 是 Activity 级的，和首页拿到的是同一个实例
    val homeViewModel: BusHomeViewModel = koinViewModel(viewModelStoreOwner = LocalAppViewModelStoreOwner.current)
    val privacyRepository: LocationPrivacyRepository = org.koin.compose.koinInject()
    val consentRequester: LocationConsentRequester = org.koin.compose.koinInject()
    LocationPermissionOnboarding(
        onLocationGranted = homeViewModel::refreshLocationAndNearby,
        afterOnboarding = afterOnboarding,
        privacyRepository = privacyRepository,
        consentRequester = consentRequester,
    )
}

/** [PermissionOnboarding] 去掉 ViewModel / Koin 的部分（测试直接传内存仓库） */
@Composable
internal fun LocationPermissionOnboarding(
    onLocationGranted: () -> Unit,
    afterOnboarding: @Composable () -> Unit,
    privacyRepository: LocationPrivacyRepository? = null,
    consentRequester: LocationConsentRequester? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val fallbackRepository = remember { InMemoryLocationPrivacyRepository() }
    val repository = privacyRepository ?: fallbackRepository
    val privacyState by repository.state.collectAsState()

    // 已经发出、还没回来的系统权限申请：系统弹窗盖在上面，后面的对话框先不弹
    var awaitingPermissionResult by rememberSaveable { mutableStateOf(false) }
    // 正在把同意 / 拒绝写入 DataStore：写盘完成前不要弹后续提示
    var consentWriteInFlight by remember { mutableStateOf(false) }
    // 下面的 LaunchedEffect 跑完（且隐私状态已从 DataStore 读出）前还不知道要不要弹告知：先别组合后面的内容，免得闪一帧
    var checked by remember { mutableStateOf(false) }
    var showConsentDialog by rememberSaveable { mutableStateOf(false) }
    // 系统回调报已授权，但复查真实状态仍为拒绝（ROM 永久拒绝 / 设置页无效，不能当成授权成功）
    var permissionRecheckFailed by rememberSaveable { mutableStateOf(false) }
    // Manifest 未声明待申请权限，或设置页跳转失败：给手动路径，避免「点了没反应」
    var showManualSettingsHint by rememberSaveable { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        awaitingPermissionResult = false
        val locationGranted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (locationGranted) {
            if (AndroidPermissionChecks.isLocationActuallyGranted(context)) {
                permissionRecheckFailed = false
                onLocationGranted()
            } else {
                // 回调与实际授权不一致：不激活自动定位，改走手动设置引导
                permissionRecheckFailed = true
            }
        }
    }
    val requestPermissions: (Array<String>) -> Unit = { requested ->
        val declared = AndroidPermissionChecks.filterDeclared(context, requested)
        if (declared.isNotEmpty()) {
            awaitingPermissionResult = true
            permissionLauncher.launch(declared)
        } else {
            showManualSettingsHint = true
        }
    }

    val needsLocation = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED
    val needsNotification = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    fun requestLocationAndNotification() {
        val needed = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (needsNotification) needed.add(Manifest.permission.POST_NOTIFICATIONS)
        requestPermissions(needed.toTypedArray())
    }

    fun requestNotificationOnly() {
        if (needsNotification) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
    }

    LaunchedEffect(privacyState.isLoaded, privacyState.consent, privacyState.consentVersion) {
        if (checked || !privacyState.isLoaded) return@LaunchedEffect
        checked = true
        when {
            // 从未告知，或同意书版本升级：必须重新明示告知
            privacyState.consent == null || privacyState.needsConsentRenewal -> {
                showConsentDialog = true
            }
            privacyState.consent == true -> {
                // 已同意：缺系统定位权限就去申请；已授权过则只需要补通知权限
                if (needsLocation) requestLocationAndNotification() else requestNotificationOnly()
            }
            else -> {
                // 曾拒绝：不申请定位权限，仅按需申请通知权限
                requestNotificationOnly()
            }
        }
    }

    // 设置页 / 天气页拦截自动或手动定位时，重新唤起明示告知；
    // 已同意（含版本已更新）时不重复打扰，系统权限弹窗未回来前不叠加展示。
    if (consentRequester != null) {
        LaunchedEffect(consentRequester) {
            consentRequester.requests.collect {
                val state = repository.state.value
                if (!awaitingPermissionResult && (state.consent != true || state.needsConsentRenewal)) {
                    showConsentDialog = true
                }
            }
        }
    }

    if (showConsentDialog) {
        LocationConsentDialog(
            onAgree = {
                if (!consentWriteInFlight) {
                    consentWriteInFlight = true
                    showConsentDialog = false
                    scope.launch {
                        repository.setConsent(true)
                        // 等 StateFlow 反映新同意态再刷新附近站点，避免首帧仍被隐私拦截层判为 OFF
                        repository.state.filter { it.consent == true }.first()
                        consentWriteInFlight = false
                        if (needsLocation) {
                            requestLocationAndNotification()
                        } else {
                            requestNotificationOnly()
                            onLocationGranted()
                        }
                    }
                }
            },
            onDecline = {
                if (!consentWriteInFlight) {
                    consentWriteInFlight = true
                    showConsentDialog = false
                    scope.launch {
                        repository.setConsent(false)
                        consentWriteInFlight = false
                        requestNotificationOnly()
                    }
                }
            },
        )
    }

    // 「说明 → 申请 → 复查」闭环的最后一环：复查失败或无法发请求时，给可执行的设置路径，不静默吞掉
    if (permissionRecheckFailed || showManualSettingsHint) {
        val recheckFailed = permissionRecheckFailed
        AlertDialog(
            onDismissRequest = {
                permissionRecheckFailed = false
                showManualSettingsHint = false
            },
            title = {
                Text(if (recheckFailed) "定位权限未生效" else "需要手动开启权限")
            },
            text = {
                Text(
                    if (recheckFailed) {
                        "系统返回已授权，但当前仍无法读取位置。请到系统设置中关闭再重新打开定位权限；若仍不生效，可清除应用数据后重试。"
                    } else {
                        "无法直接打开系统权限设置，请手动进入：设置 → 应用管理 → 追客 → 权限 → 位置信息 / 通知。"
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val opened = AndroidPermissionChecks.openAppSettings(context)
                        permissionRecheckFailed = false
                        showManualSettingsHint = !opened
                    }
                ) { Text("去设置") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        permissionRecheckFailed = false
                        showManualSettingsHint = false
                    }
                ) { Text("知道了") }
            },
        )
    }

    if (checked && !showConsentDialog && !awaitingPermissionResult && !consentWriteInFlight &&
        !permissionRecheckFailed && !showManualSettingsHint
    ) {
        afterOnboarding()
    }
}
