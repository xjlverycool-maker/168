package com.trackr.core.data.local

import com.trackr.core.network.weather.WeatherCacheBucket
import com.trackr.core.network.weather.WeatherDiskCache
import com.trackr.core.network.weather.WeatherDiskRecord

/**
 * 把 `:core:network` 的天气磁盘快照端口适配到现有 Room [RemoteCacheStore]。
 *
 * 免升库：完全复用现有 `remote_cache` 表（库版本不变），仅新增三个分类枚举：
 * [RemoteCacheCategory.WEATHER_REPORT] / [RemoteCacheCategory.WEATHER_LIFE] / [RemoteCacheCategory.VEHICLE_LIMIT]。
 */
class RemoteWeatherDiskCache(
    private val store: RemoteCacheStore,
) : WeatherDiskCache {

    override suspend fun read(key: String): WeatherDiskRecord? =
        store.read(key)?.let { WeatherDiskRecord(payloadJson = it.payloadJson, fetchedAtMillis = it.fetchedAtMillis) }

    override suspend fun write(
        key: String,
        bucket: WeatherCacheBucket,
        payloadJson: String,
        fetchedAtMillis: Long,
    ) {
        store.write(key, bucket.toRemoteCategory(), payloadJson, fetchedAtMillis)
    }
}

/** 天气快照分类桶 → `RemoteCacheStore` 分类枚举 */
fun WeatherCacheBucket.toRemoteCategory(): RemoteCacheCategory = when (this) {
    WeatherCacheBucket.REPORT -> RemoteCacheCategory.WEATHER_REPORT
    WeatherCacheBucket.LIFE -> RemoteCacheCategory.WEATHER_LIFE
    WeatherCacheBucket.VEHICLE_LIMIT -> RemoteCacheCategory.VEHICLE_LIMIT
}
