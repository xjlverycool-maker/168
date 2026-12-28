package com.trackr.feature.discover

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.trackr.core.navigation.ScreenKey
import com.trackr.core.navigation.TrackrNavigator
import com.trackr.ui.platform.plainTextClipEntry
import kotlinx.coroutines.flow.collect
import org.koin.compose.viewmodel.koinViewModel

/**
 * 发现页的一级入口：只装入所在页签的返回栈（其自身是 Discover 页签的根）。
 * 天气详情通过同一个 Navigator push 到发现页栈顶；切到其他页签时本栈（含天气详情）原样保留。
 * 一次性副作用（复制段子 / 公交乘车指引）在这里消费：写入跨平台剪贴板并在页面底部弹 Snackbar。
 */
fun EntryProviderScope<NavKey>.discoverEntries(navigator: TrackrNavigator) {
    entry<ScreenKey.Discover> {
        val viewModel: DiscoverViewModel = koinViewModel()
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        val uriHandler = LocalUriHandler.current
        val clipboard = LocalClipboard.current
        val snackbarHostState = remember { SnackbarHostState() }

        LaunchedEffect(viewModel) {
            viewModel.sideEffects.collect { effect ->
                when (effect) {
                    is DiscoverSideEffect.CopyText -> {
                        val copied = runCatching { clipboard.setClipEntry(plainTextClipEntry(effect.text)) }.isSuccess
                        snackbarHostState.showSnackbar(if (copied) effect.message else "复制失败，请稍后重试")
                    }
                }
            }
        }

        DiscoverScreen(
            state = state,
            onEvent = viewModel::onEvent,
            onOpenWeather = { city ->
                // 只传目录里的真实 cityId，让天气详情直接定位到同一城市
                navigator.open(ScreenKey.Weather(cityId = city.id, name = city.name))
            },
            onOpenLink = { raw ->
                // 页面内已禁掉非 http/https 点击；此处再校验一次，才交给平台 UriHandler（Android ACTION_VIEW / iOS UIApplication.open）
                DiscoverLinkPolicy.safeHttpUrl(raw)?.let { safe ->
                    runCatching { uriHandler.openUri(safe) }.let { }
                }
            },
            onOpenDataSource = { navigator.open(ScreenKey.DataSource) },
            snackbarHostState = snackbarHostState,
        )
    }
}
