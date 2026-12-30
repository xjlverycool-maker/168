package com.trackr.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.trackr.core.data.repository.LocationPrivacyRepository
import com.trackr.core.designsystem.icon.TrackrIcons
import com.trackr.core.navigation.Navigator
import com.trackr.ui.components.LocationConsentDialog
import com.trackr.core.navigation.ScreenKey
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

@Composable
internal actual fun PlatformHost(enabled: Boolean, content: @Composable () -> Unit) = content()

/**
 * iOS 权限引导：与 Android 共用同一套隐私门控——先展示第三方定位明示告知，
 * 同意后才向系统申请定位权限；拒绝则不申请，只落 OFF 并走手动选城。
 */
@Composable
internal actual fun PermissionOnboarding(afterOnboarding: @Composable () -> Unit) {
    val source = koinInject<com.trackr.app.platform.IosLocationSource>()
    val repository = koinInject<LocationPrivacyRepository>()
    val consentRequester = koinInject<com.trackr.core.data.repository.LocationConsentRequester>()
    val privacyState by repository.state.collectAsState()
    val scope = rememberCoroutineScope()
    var showConsentDialog by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf(false) }

    val home = org.koin.compose.viewmodel.koinViewModel<com.trackr.feature.bus.home.BusHomeViewModel>(
        viewModelStoreOwner = com.trackr.ui.navigation.LocalAppViewModelStoreOwner.current
    )

    LaunchedEffect(privacyState.isLoaded, privacyState.consent, privacyState.consentVersion) {
        if (checked || !privacyState.isLoaded) return@LaunchedEffect
        checked = true
        when {
            privacyState.consent == null || privacyState.needsConsentRenewal -> showConsentDialog = true
            privacyState.consent == true -> {
                source.requestPermission()
                source.authorizationChanges.collect {
                    if (source.hasAnyPermission()) home.retryLocationIfFailed()
                }
            }
            else -> Unit // 曾拒绝：不申请定位权限
        }
    }

    LaunchedEffect(consentRequester) {
        consentRequester.requests.collect {
            val state = repository.state.value
            if (state.consent != true || state.needsConsentRenewal) {
                showConsentDialog = true
            }
        }
    }

    if (showConsentDialog) {
        LocationConsentDialog(
            onAgree = {
                showConsentDialog = false
                scope.launch {
                    repository.setConsent(true)
                    source.requestPermission()
                }
            },
            onDecline = {
                showConsentDialog = false
                scope.launch { repository.setConsent(false) }
            },
        )
    }

    afterOnboarding()
}

@Composable
internal actual fun bottomTabIcon(key: ScreenKey, selected: Boolean): ImageVector = when (key) {
    ScreenKey.Home -> TrackrIcons.DirectionsBus
    ScreenKey.RoutePlan -> TrackrIcons.Route
    ScreenKey.Discover -> if (selected) TrackrIcons.ExploreFilled else TrackrIcons.ExploreOutlined
    ScreenKey.More -> TrackrIcons.Person
    else -> error("$key 不是顶层页签")
}
