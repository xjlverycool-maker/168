package com.trackr.feature.discover

import com.trackr.core.data.repository.DefaultDiscoverRepository
import com.trackr.core.data.repository.DiscoverRepository
import com.trackr.core.data.repository.SettingsRepository
import com.trackr.core.model.CustomSourceMode
import com.trackr.core.network.discover.DiscoverApi
import com.trackr.core.network.discover.RuleAwareDiscoverApi
import io.ktor.client.HttpClient
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/**
 * 发现页依赖装配：
 * - [DiscoverApi] 只走 [RuleAwareDiscoverApi]：当前激活本地规则且规则声明了 `endpoints.discovery`
 *   时按规则发请求并映射；未配置或规则未声明时由页面展示功能引导空态。
 * - [DiscoverRepository] 缓存键带上当前数据源标识（规则用摘要），切换规则 / 城市不会串缓存。
 */
val discoverModule = module {
    single<DiscoverApi> {
        val http: HttpClient = get()
        val settings: SettingsRepository = get()
        RuleAwareDiscoverApi(
            httpClient = http,
            configProvider = { settings.customSource.value },
        )
    }
    single<DiscoverRepository> {
        val settings: SettingsRepository = get()
        DefaultDiscoverRepository(
            api = get(),
            sourceKey = {
                val source = settings.customSource.value
                when (source.mode) {
                    CustomSourceMode.LOCAL_RULE ->
                        "rule:${source.ruleDigest.ifBlank { source.ruleName.ifBlank { "local" } }}"
                    CustomSourceMode.PROTOCOL_V1 -> "v1:${source.normalizedBaseUrl}"
                }
            },
        )
    }
    viewModel {
        DiscoverViewModel(
            discoverRepository = get(),
            weatherApi = get(),
            cityCatalogRepository = get(),
            settings = get(),
            placeRepository = get(),
            locationRepository = getOrNull(),
            locationSanitizer = getOrNull(),
            locationPrivacyRepository = getOrNull(),
        )
    }
}
