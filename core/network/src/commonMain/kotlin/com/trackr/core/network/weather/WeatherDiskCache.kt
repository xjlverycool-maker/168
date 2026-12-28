package com.trackr.core.network.weather

/**
 * 天气类磁盘快照的分类桶（与 `:core:data` 的 `RemoteCacheCategory` 三个天气分类一一对应）。
 *
 * 放在 `:core:network` 是为了不让网络层反向依赖 `:core:data`：
 * 真实的 Room 落盘由 `:core:data` 的适配器转发到现有 `RemoteCacheStore`。
 */
enum class WeatherCacheBucket {
    /** 天气报告中的实况 / 预报部分（`CaiyunWeatherResponse`） */
    REPORT,

    /** 天气报告中的生活指数部分（`CaiyunLifeIndexResponse`） */
    LIFE,

    /** 车辆尾号限行（`CaiyunVehicleLimitResponse`） */
    VEHICLE_LIMIT,
}

/** 磁盘里的一条天气快照记录：JSON 原文 + 原始抓取墙钟毫秒 */
data class WeatherDiskRecord(
    val payloadJson: String,
    val fetchedAtMillis: Long,
)

/**
 * 天气离线快照的磁盘缓存端口（离线 SWR 兜底用）。
 *
 * 实现必须「读写失败一律当没有缓存」，不因磁盘异常打断天气请求。
 */
interface WeatherDiskCache {
    suspend fun read(key: String): WeatherDiskRecord?

    suspend fun write(
        key: String,
        bucket: WeatherCacheBucket,
        payloadJson: String,
        fetchedAtMillis: Long,
    )
}

/** 没有磁盘快照（测试 / 不落盘宿主）：等价于纯内存 30 分钟缓存 */
object NoWeatherDiskCache : WeatherDiskCache {
    override suspend fun read(key: String): WeatherDiskRecord? = null

    override suspend fun write(key: String, bucket: WeatherCacheBucket, payloadJson: String, fetchedAtMillis: Long) = Unit
}
