package com.trackr.feature.metro

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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

    // 路线规划 / 路线详情点地铁段进入的专属页面：不借用公交实时详情；
    // 全程站表走已有地铁线网仓库，线路识别色查离线明文重放目录，本次乘车区间来自算路明文。
    entry<ScreenKey.MetroSegment> { key ->
        val viewModel: MetroSegmentViewModel = koinViewModel { parametersOf(key) }
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        var fullLineExpanded by rememberSaveable { mutableStateOf(false) }
        MetroSegmentScreen(
            key = key,
            onBack = { navigator.popChildPage() },
            onOpenMetroNetwork = { navigator.open(ScreenKey.Metro) },
            lineInfo = state.lineInfo,
            lineColorRgb = state.lineColorRgb,
            fullLineExpanded = fullLineExpanded,
            onToggleFullLine = { fullLineExpanded = !fullLineExpanded }
        )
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
