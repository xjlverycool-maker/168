package com.trackr.feature.metro

import com.trackr.core.data.provider.TransitProviderCoordinator
import com.trackr.core.data.repository.DefaultMetroRepository
import com.trackr.core.data.repository.MetroRepository
import com.trackr.core.navigation.ScreenKey
import com.trackr.core.network.metro.MetroApiClient
import org.koin.core.module.dsl.viewModel
import org.koin.core.qualifier.named
import org.koin.dsl.module

/** 从城市列表点进来、固定初始 citycode 的 MetroViewModel 限定符。 */
const val METRO_FIXED_CITY_VM: String = "metroFixedCity"

/** 地铁板块的依赖装配（`:composeApp` 汇入 `trackrModules`）。HttpClient 复用应用级单例。 */
val metroModule = module {
    single { MetroApiClient(get()) }
    single<MetroRepository> { DefaultMetroRepository(get()) }
    viewModel {
        MetroViewModel(
            repository = get(),
            settings = get(),
            cityRepository = get(),
            realtime = get(),
        )
    }
    viewModel(named(METRO_FIXED_CITY_VM)) { (cityCode: String) ->
        MetroViewModel(
            repository = get(),
            settings = get(),
            cityRepository = get(),
            realtime = get(),
            initialCityCode = cityCode,
        )
    }
    viewModel { MetroCityListViewModel(repository = get()) }
    viewModel { (key: ScreenKey.MetroSegment) ->
        MetroSegmentViewModel(
            key = key,
            repository = get(),
            coordinator = get(),
            settings = get()
        )
    }
}
