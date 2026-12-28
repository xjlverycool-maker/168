package com.trackr.core.domain.discovery

import com.trackr.core.model.DiscoverFeed

/**
 * 发现页数据网关：由数据层（`:core:data` 的 DiscoverRepository）实现。
 * 领域层只关心「拿到当前城市的发现流」，不依赖 Ktor / 规则文件 / 缓存实现细节。
 */
interface DiscoveryFeedGateway {
    suspend fun getFeed(cityId: String, cityName: String, forceRefresh: Boolean = false): Result<DiscoverFeed>
}

/**
 * 获取当前城市发现流的领域用例：
 * - 入参校验（缺城市直接失败，绝不把 `current` 之类的占位值发给上游）；
 * - 交给网关执行 SingleFlight 并发合并与缓存（发现流 10 分钟，天气兜底 30 分钟）。
 */
class GetDiscoveryFeedUseCase(
    private val gateway: DiscoveryFeedGateway,
) {
    suspend operator fun invoke(
        cityId: String,
        cityName: String,
        forceRefresh: Boolean = false,
    ): Result<DiscoverFeed> {
        val id = cityId.trim()
        val name = cityName.trim()
        if (id.isEmpty() || name.isEmpty()) {
            return Result.failure(IllegalArgumentException("缺少有效的城市信息"))
        }
        return gateway.getFeed(id, name, forceRefresh)
    }
}

/**
 * 当前发现流是否至少有一个可展示模块（段子型城市只有 memes 也算有效内容）。
 * 与 UI 的「空模块零占位折叠」同一口径。
 */
fun DiscoverFeed.hasAnyVisibleModule(): Boolean = !isEmpty
