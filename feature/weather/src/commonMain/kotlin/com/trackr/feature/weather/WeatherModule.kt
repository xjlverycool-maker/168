package com.trackr.feature.weather

import com.trackr.core.network.weather.DefaultWeatherApi
import com.trackr.core.network.weather.WeatherApi
import com.trackr.core.network.weather.WeatherConfig
import com.trackr.feature.weather.resources.Res
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/**
 * 天气与生活指数的依赖装配（`:composeApp` 汇入 `trackrModules`）。
 *
 * - 城市表只读打包资源 `files/cities.json`，解析一次后缓存；
 * - 高德 key 从平台注入的 [WeatherConfig] 读取，平台没注册时回退 [WeatherConfig.NONE]，
 *   定位名称直接走彩云 `coord2text`；
 * - 网络客户端复用应用共享的 `HttpClient`（总超时 20 秒），不另外建连接池。
 */
@OptIn(ExperimentalResourceApi::class)
val weatherModule = module {
    single<CityCatalogRepository> {
        CachedCityCatalogRepository { Res.readBytes("files/cities.json").decodeToString() }
    }
    single<WeatherApi> {
        val config = getOrNull<WeatherConfig>() ?: WeatherConfig.NONE
        DefaultWeatherApi(
            http = get(),
            config = config,
            cityCatalogProvider = { get<CityCatalogRepository>().get() },
        )
    }
    viewModel { (args: WeatherArgs) ->
        WeatherViewModel(
            api = get(),
            cityCatalogRepository = get(),
            locationRepository = getOrNull(),
            args = args,
        )
    }
}
