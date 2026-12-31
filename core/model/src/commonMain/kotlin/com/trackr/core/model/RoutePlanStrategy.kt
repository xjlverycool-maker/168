package com.trackr.core.model

/**
 * 公交算路偏好（对应规则数据源 `strategyConfig` 的四档：时间短 / 少步行 / 少换乘 / 不坐地铁）。
 *
 * [webStrategy] 是高德 Web 服务 `restapi.amap.com/v3/direction/transit/integrated` 的 `strategy` 取值；
 * 高德 Android 搜索 SDK 的枚举值不同，由 `AmapSdkTransitService` 按本枚举单独映射，避免两通道串码。
 */
enum class RoutePlanStrategy(
    val label: String,
    val webStrategy: Int
) {
    /** 时间短（高德 Web 0 / SDK BUS_DEFAULT） */
    FASTEST(label = "时间短", webStrategy = 0),

    /** 少步行（高德 Web 2 / SDK BUS_LEASE_WALK） */
    LESS_WALK(label = "少步行", webStrategy = 2),

    /** 少换乘（高德 Web 1 / SDK BUS_LEASE_CHANGE） */
    LESS_TRANSFER(label = "少换乘", webStrategy = 1),

    /** 不坐地铁（高德 Web 3 / SDK BUS_NO_SUBWAY） */
    NO_SUBWAY(label = "不坐地铁", webStrategy = 3);

    companion object {
        fun fromWebStrategy(code: Int): RoutePlanStrategy =
            entries.firstOrNull { it.webStrategy == code } ?: FASTEST
    }
}
