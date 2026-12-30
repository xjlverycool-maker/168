package com.trackr.core.data.repository

import com.trackr.core.model.DiscoverFeed
import com.trackr.core.model.DiscoverHotItem
import com.trackr.core.model.DiscoverWeather
import com.trackr.core.network.discover.DiscoverApi
import com.trackr.core.testing.FakeClock
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

private class FakeDiscoverApi : DiscoverApi {
    var calls = 0
    var delayMillis = 0L
    var failure: Throwable? = null
    var weatherProvider: (Int) -> DiscoverWeather? = { null }
    override suspend fun getFeed(cityId: String, cityName: String): DiscoverFeed {
        calls++
        if (delayMillis > 0) delay(delayMillis.milliseconds)
        failure?.let { throw it }
        return DiscoverFeed(
            title = "$cityName-$calls",
            cityName = cityName,
            weather = weatherProvider(calls) ?: DiscoverWeather(),
            hots = listOf(DiscoverHotItem(title = "hot")),
        )
    }
}

class DiscoverRepositoryTest {
    @Test
    fun concurrentRequestsForSameCity_areMerged_andSuccessIsCached() = runBlocking {
        val api = FakeDiscoverApi().apply { delayMillis = 80 }
        val repo = DefaultDiscoverRepository(api)
        val results = coroutineScope {
            List(5) { async { repo.getFeed("076", "西安") } }.awaitAll()
        }
        assertTrue(results.all { it.isSuccess })
        assertEquals(1, api.calls)
        assertEquals("西安-1", results.first().getOrThrow().title)

        val cached = repo.getFeed("076", "西安").getOrThrow()
        assertEquals("西安-1", cached.title)
        assertEquals(1, api.calls)

        val refreshed = repo.getFeed("076", "西安", forceRefresh = true).getOrThrow()
        assertEquals("西安-2", refreshed.title)
        assertEquals(2, api.calls)
    }

    @Test
    fun failuresAreNotCached_andNextAttemptRecovers() = runBlocking {
        val api = FakeDiscoverApi()
        api.failure = IllegalStateException("temporary")
        val repo = DefaultDiscoverRepository(api)
        assertTrue(repo.getFeed("027", "北京").isFailure)
        api.failure = null
        assertTrue(repo.getFeed("027", "北京").isSuccess)
        assertEquals(2, api.calls)
    }

    @Test
    fun feedExpiresAfterTenMinutes_weatherSurvivesThirtyMinutes_andBackfillsRefresh() = runBlocking {
        val clock = FakeClock()
        val api = FakeDiscoverApi().apply {
            weatherProvider = { call ->
                if (call == 1) DiscoverWeather(tempHigh = "28°C", tempLow = "19°C", sunRise = "06:12", sunSet = "18:40") else null
            }
        }
        val repo = DefaultDiscoverRepository(api = api, clock = clock)

        val first = repo.getFeed("019", "南京").getOrThrow()
        assertTrue(first.hasWeather)
        assertEquals("19°C", first.weather.tempLow)

        // 10 分钟内命中发现流缓存，不打接口
        clock.advanceBy(9.minutes)
        assertEquals("南京-1", repo.getFeed("019", "南京").getOrThrow().title)
        assertEquals(1, api.calls)

        // 第 11 分钟：发现流已过期重新请求，但接口未下发 weather，用 30 分钟天气缓存兜底
        clock.advanceBy(2.minutes)
        val refreshed = repo.getFeed("019", "南京").getOrThrow()
        assertEquals(2, api.calls)
        assertEquals("南京-2", refreshed.title)
        assertTrue(refreshed.hasWeather, "未过期的天气缓存应补回天气卡片")
        assertEquals("28°C", refreshed.weather.tempHigh)

        // 第 31 分钟：天气缓存也过期且接口仍无天气，不再兜底
        clock.advanceBy(20.minutes)
        val expired = repo.getFeed("019", "南京", forceRefresh = true).getOrThrow()
        assertEquals(3, api.calls)
        assertFalse(expired.hasWeather)
    }

    @Test
    fun forceRefresh_doesNotWipeWeatherBackfill() = runBlocking {
        val clock = FakeClock()
        val api = FakeDiscoverApi().apply {
            weatherProvider = { call -> if (call == 1) DiscoverWeather(tempHigh = "31°C", tempLow = "22°C") else null }
        }
        val repo = DefaultDiscoverRepository(api = api, clock = clock)

        assertTrue(repo.getFeed("019", "南京").getOrThrow().hasWeather)
        clock.advanceBy(1.minutes)
        val manual = repo.getFeed("019", "南京", forceRefresh = true).getOrThrow()
        assertEquals(2, api.calls)
        assertTrue(manual.hasWeather, "手动刷新只失效发现流，天气兜底仍有效")
        assertEquals("31°C", manual.weather.tempHigh)
    }

    @Test
    fun cacheKeyIncludesSourceId_soDifferentSourcesNeverCollide() = runBlocking {
        val api = FakeDiscoverApi()
        var source = "rule:other"
        val repo = DefaultDiscoverRepository(api = api, sourceKey = { source })

        assertEquals("南京-1", repo.getFeed("019", "南京").getOrThrow().title)
        assertEquals(1, api.calls)

        source = "rule:abc123"
        assertEquals("南京-2", repo.getFeed("019", "南京").getOrThrow().title)
        assertEquals(2, api.calls, "切换数据源后必须使用独立缓存键")

        // 回到原数据源仍可命中各自缓存
        source = "rule:other"
        assertEquals("南京-1", repo.getFeed("019", "南京").getOrThrow().title)
        assertEquals(2, api.calls)
        assertEquals(
            "discovery:rule:abc123:019:南京",
            DefaultDiscoverRepository.cacheKey(" rule:abc123 ", " 019 ", " 南京 "),
        )
    }
}
