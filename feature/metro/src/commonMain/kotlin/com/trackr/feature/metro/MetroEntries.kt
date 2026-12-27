package com.trackr.feature.metro

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.trackr.core.navigation.ScreenKey
import com.trackr.core.navigation.TrackrNavigator
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import org.koin.core.qualifier.named

/** 地铁相关页面：公交首页入口、『我的』地铁城市目录、以及点选城市后带 citycode 的线网页。 */
fun EntryProviderScope<NavKey>.metroEntries(navigator: TrackrNavigator) {
    entry<ScreenKey.Metro> {
        val viewModel: MetroViewModel = koinViewModel()
        MetroNetworkRoute(viewModel = viewModel, navigator = navigator)
    }

    entry<ScreenKey.MetroCities> {
        val viewModel: MetroCityListViewModel = koinViewModel()
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        MetroCityListScreen(
            state = state,
            onBack = { navigator.popChildPage() },
            onRetry = viewModel::retry,
            onOpenCity = { city -> navigator.open(ScreenKey.MetroCity(city.cityCode)) },
        )
    }

    entry<ScreenKey.MetroCity> { key ->
        val viewModel: MetroViewModel = koinViewModel(
            key = "metro_fixed_city_${key.cityCode}",
            qualifier = named(METRO_FIXED_CITY_VM),
        ) { parametersOf(key.cityCode) }
        MetroNetworkRoute(viewModel = viewModel, navigator = navigator)
    }
}

@androidx.compose.runtime.Composable
private fun MetroNetworkRoute(viewModel: MetroViewModel, navigator: TrackrNavigator) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    MetroScreen(
        state = state,
        onEvent = viewModel::onEvent,
        onBack = { navigator.popChildPage() },
        onOpenBusStop = { stop, city ->
            navigator.open(
                ScreenKey.StopDetail(
                    cityId = city.cityId,
                    stopId = stop.stopId,
                    stopName = stop.name,
                    physicalStId = stop.physicalStId.orEmpty(),
                    namesakeStId = stop.namesakeStId.orEmpty(),
                    lat = stop.wgsLat,
                    lng = stop.wgsLng,
                )
            )
        },
    )
}
