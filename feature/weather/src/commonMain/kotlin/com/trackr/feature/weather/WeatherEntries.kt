package com.trackr.feature.weather

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.trackr.core.navigation.ScreenKey
import com.trackr.core.navigation.TrackrNavigator
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/**
 * 天气页的导航入口。页面在 commonMain，Android 与 iOS 共用；长辈版也复用同一页。
 * `ScreenKey.Weather` 里的参数（`?cityId=` 或 `?lng=&lat=&name=`）原样交给 ViewModel 作为初始位置。
 * 一次性副作用（Snackbar 提示、同步城市到公交模块）在这里统一消费。
 */
fun EntryProviderScope<NavKey>.weatherEntries(navigator: TrackrNavigator) {
    entry<ScreenKey.Weather> { key ->
        val args = remember(key) {
            WeatherArgs(cityId = key.cityId, lng = key.lng, lat = key.lat, name = key.name)
        }
        val viewModel: WeatherViewModel = koinViewModel { parametersOf(args) }
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        val snackbarHostState = remember { SnackbarHostState() }

        LaunchedEffect(viewModel) {
            viewModel.sideEffects.collect { effect ->
                when (effect) {
                    is WeatherSideEffect.ShowSnackbar -> snackbarHostState.showSnackbar(effect.message)
                    is WeatherSideEffect.SyncCityToBusModule -> Unit
                }
            }
        }

        WeatherScreen(
            state = state,
            onEvent = { event ->
                if (event is WeatherEvent.Back) navigator.popChildPage() else viewModel.onEvent(event)
            },
            onNavigateBack = { navigator.popChildPage() },
            snackbarHostState = snackbarHostState,
        )
    }
}
