package com.trackr.core.data.local

import com.trackr.core.network.weather.WeatherCacheBucket
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * [RemoteWeatherDiskCache] → [RemoteCacheStore] 的分类映射与读写转发（免升库：复用 remote_cache 三个天气分类）。
 */
class RemoteWeatherDiskCacheTest {

    @Test
    fun bucketsMapToDedicatedRemoteCacheCategories() {
        assertEquals(RemoteCacheCategory.WEATHER_REPORT, WeatherCacheBucket.REPORT.toRemoteCategory())
        assertEquals(RemoteCacheCategory.WEATHER_LIFE, WeatherCacheBucket.LIFE.toRemoteCategory())
        assertEquals(RemoteCacheCategory.VEHICLE_LIMIT, WeatherCacheBucket.VEHICLE_LIMIT.toRemoteCategory())
        assertEquals(RemoteCacheCategory.WEATHER_REPORT, RemoteCacheCategory.fromName("WEATHER_REPORT"))
        assertEquals(RemoteCacheCategory.WEATHER_LIFE, RemoteCacheCategory.fromName("WEATHER_LIFE"))
        assertEquals(RemoteCacheCategory.VEHICLE_LIMIT, RemoteCacheCategory.fromName("VEHICLE_LIMIT"))
    }

    @Test
    fun writeAndRead_forwardPayloadTimestampAndCategory() = runTest {
        val store = RecordingRemoteCacheStore()
        val cache = RemoteWeatherDiskCache(store)

        assertNull(cache.read("weather:report:34.073:108.968"))

        cache.write("weather:report:34.073:108.968", WeatherCacheBucket.REPORT, "{\"w\":1}", fetchedAtMillis = 100L)
        cache.write("weather:life:34.073:108.968", WeatherCacheBucket.LIFE, "{\"l\":2}", fetchedAtMillis = 100L)
        cache.write("weather:limit:34.073:108.968", WeatherCacheBucket.VEHICLE_LIMIT, "{\"v\":3}", fetchedAtMillis = 200L)

        assertEquals(
            listOf(
                "weather:report:34.073:108.968" to RemoteCacheCategory.WEATHER_REPORT,
                "weather:life:34.073:108.968" to RemoteCacheCategory.WEATHER_LIFE,
                "weather:limit:34.073:108.968" to RemoteCacheCategory.VEHICLE_LIMIT,
            ),
            store.writes,
        )

        val record = cache.read("weather:report:34.073:108.968")
        assertEquals("{\"w\":1}", record?.payloadJson)
        assertEquals(100L, record?.fetchedAtMillis)
        assertEquals(200L, cache.read("weather:limit:34.073:108.968")?.fetchedAtMillis)
    }

    private class RecordingRemoteCacheStore : RemoteCacheStore {
        private val records = LinkedHashMap<String, RemoteCacheRecord>()
        val writes = mutableListOf<Pair<String, RemoteCacheCategory>>()

        override suspend fun read(key: String): RemoteCacheRecord? = records[key]

        override suspend fun write(key: String, category: RemoteCacheCategory, payloadJson: String, fetchedAtMillis: Long) {
            records[key] = RemoteCacheRecord(payloadJson, fetchedAtMillis)
            writes += key to category
        }

        override suspend fun delete(key: String) {
            records.remove(key)
        }

        override suspend fun clearCategory(category: RemoteCacheCategory) = Unit

        override suspend fun stats(): List<RemoteCacheStat> = emptyList()
    }
}
