package com.trackr.feature.weather

import com.trackr.core.data.local.RemoteCacheStore
import com.trackr.core.data.local.RemoteWeatherDiskCache
import com.trackr.core.data.repository.CachedCityCatalogRepository
import com.trackr.core.data.repository.CityCatalogRepository
import com.trackr.core.data.repository.InMemoryWeatherPlaceRepository
import com.trackr.core.data.repository.WeatherPlaceRepository
import com.trackr.core.network.weather.CachedWeatherRepository
import com.trackr.core.network.weather.DefaultWeatherApi
import com.trackr.core.network.weather.NoWeatherDiskCache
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
 * - 网络客户端复用应用共享的 `HttpClient`（总超时 20 秒），不另外建连接池；
 * - [CachedWeatherRepository] 统一封装天气/限行/逆地理的 30 分钟新鲜期、24 小时内离线 SWR 与并发合并；
 *   宿主注册了 [RemoteCacheStore] 时（Android / iOS 均已注册）把天气快照落到 `remote_cache` 供离线兜底。
 */
@OptIn(ExperimentalResourceApi::class)
val weatherModule = module {
    single<CityCatalogRepository> {
        CachedCityCatalogRepository { Res.readBytes("files/cities.json").decodeToString() }
    }
    single<WeatherPlaceRepository> { InMemoryWeatherPlaceRepository() }
    single<WeatherApi> {
        val config = getOrNull<WeatherConfig>() ?: WeatherConfig.NONE
        DefaultWeatherApi(
            http = get(),
            config = config,
            cityCatalogProvider = { get<CityCatalogRepository>().get() },
        )
    }
    single {
        CachedWeatherRepository(
            weatherApi = get(),
            diskCache = getOrNull<RemoteCacheStore>()?.let(::RemoteWeatherDiskCache) ?: NoWeatherDiskCache,
        )
    }
    viewModel { (args: WeatherArgs) ->
        WeatherViewModel(
            repository = get(),
            cityCatalogRepository = get(),
            locationRepository = getOrNull(),
            args = args,
            placeRepository = getOrNull(),
            settingsRepository = getOrNull(),
            locationSanitizer = getOrNull(),
            locationPrivacyRepository = getOrNull(),
            locationConsentRequester = getOrNull(),
        )
    }
}
