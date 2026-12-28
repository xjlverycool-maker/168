package com.trackr.core.network.weather

import com.trackr.core.domain.platform.MonotonicClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * [CachedWeatherRepository] 的 SWR（30 分钟新鲜 / 30 分钟 ~ 24 小时旧缓存秒开 + 后台静默刷新 / 离线兜底）
 * 与磁盘快照回填测试（内存假 [WeatherDiskCache]，不发 HTTP）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CachedWeatherRepositoryTest {

    // ---------- 新鲜期 ----------

    @Test
    fun freshCacheWithinThirtyMinutes_isServedDirectly_withoutCallingApi() = runTest {
        val clock = FakeClock()
        var apiCalls = 0
        val api = object : StubWeatherApi() {
            override suspend fun report(longitude: Double, latitude: Double): WeatherReport {
                apiCalls++
                return sampleReport(temperature = 10.0 + apiCalls)
            }
        }
        val repository = repository(api, clock)

        val first = repository.getReport(longitude = 108.96799, latitude = 34.073274).getOrThrow()
        assertEquals(1, apiCalls)
        assertEquals(11.0, first.value.weather.result.realtime.temperature)
        assertFalse(first.isStale)
        assertFalse(first.isOffline)
        assertEquals(clock.wall, first.fetchedAtMillis)

        // 29 分钟后且坐标有百米内漂移：四舍五入到 3 位小数后为同一 key（34.073,108.968）
        clock.advanceBy(29.minutes)
        val second = repository.getReport(longitude = 108.96812, latitude = 34.07311).getOrThrow()
        assertEquals(1, apiCalls)
        assertEquals(11.0, second.value.weather.result.realtime.temperature)
        assertFalse(second.isStale)
        assertEquals(first.fetchedAtMillis, second.fetchedAtMillis)
    }

    // ---------- 30 分钟 ~ 24 小时：旧缓存秒开 + 后台静默刷新 ----------

    @Test
    fun staleCacheBetweenThirtyMinutesAnd24Hours_returnsOldValueImmediately_andRefreshesInBackground() = runTest {
        val clock = FakeClock()
        var apiCalls = 0
        val gate = CompletableDeferred<Unit>()
        val api = object : StubWeatherApi() {
            override suspend fun report(longitude: Double, latitude: Double): WeatherReport {
                apiCalls++
                if (apiCalls >= 2) gate.await()
                return sampleReport(temperature = 10.0 + apiCalls)
            }
        }
        val repository = repository(api, clock)
        val first = repository.getReport(108.968, 34.073).getOrThrow()
        assertEquals(11.0, first.value.weather.result.realtime.temperature)
        assertEquals(1, apiCalls)

        clock.advanceBy(31.minutes)
        val callbacks = mutableListOf<WeatherSnapshot<WeatherReport>>()
        val stale = repository.getReport(108.968, 34.073, onRefresh = { callbacks += it }).getOrThrow()
        // 旧缓存立即返回（后台请求还卡在 gate 上），带原始抓取时间戳
        assertTrue(stale.isStale)
        assertFalse(stale.isOffline)
        assertEquals(11.0, stale.value.weather.result.realtime.temperature)
        assertEquals(first.fetchedAtMillis, stale.fetchedAtMillis)
        assertTrue(callbacks.isEmpty(), "后台刷新尚未完成时不应提前回调")

        runCurrent()
        assertEquals(2, apiCalls, "命中旧缓存后应发起一次后台静默刷新")
        assertTrue(callbacks.isEmpty())

        gate.complete(Unit)
        advanceUntilIdle()
        val refreshedCallback = callbacks.single()
        assertFalse(refreshedCallback.isStale)
        assertFalse(refreshedCallback.isOffline)
        assertEquals(12.0, refreshedCallback.value.weather.result.realtime.temperature)

        // 后台刷新成功后新数据已替换内存缓存：后续读取新鲜且不再请求
        val refreshed = repository.getReport(108.968, 34.073).getOrThrow()
        assertEquals(2, apiCalls)
        assertEquals(12.0, refreshed.value.weather.result.realtime.temperature)
        assertFalse(refreshed.isStale)
        assertFalse(refreshed.isOffline)
        assertEquals(clock.wall, refreshed.fetchedAtMillis)
    }

    @Test
    fun offline_withStaleCacheWithin24Hours_returnsDataNormallyAndMarksOffline() = runTest {
        val clock = FakeClock()
        var shouldFail = false
        var apiCalls = 0
        val api = object : StubWeatherApi() {
            override suspend fun report(longitude: Double, latitude: Double): WeatherReport {
                apiCalls++
                if (shouldFail) throw WeatherException.Network(RuntimeException("offline"))
                return sampleReport(temperature = 20.0)
            }
        }
        val repository = repository(api, clock)
        val first = repository.getReport(108.968, 34.073).getOrThrow()
        assertEquals(20.0, first.value.weather.result.realtime.temperature)
        assertEquals(1, apiCalls)

        // 2 小时后断网：先立即返回旧缓存，后台刷新失败 → 回调离线快照
        clock.advanceBy(2.hours)
        shouldFail = true
        val callbacks = mutableListOf<WeatherSnapshot<WeatherReport>>()
        val stale = repository.getReport(108.968, 34.073, onRefresh = { callbacks += it }).getOrThrow()
        assertEquals(20.0, stale.value.weather.result.realtime.temperature)
        assertTrue(stale.isStale)
        assertEquals(first.fetchedAtMillis, stale.fetchedAtMillis)

        advanceUntilIdle()
        val offlineCallback = callbacks.single()
        assertTrue(offlineCallback.isOffline)
        assertTrue(offlineCallback.isStale)
        assertEquals(20.0, offlineCallback.value.weather.result.realtime.temperature)
        assertEquals(first.fetchedAtMillis, offlineCallback.fetchedAtMillis)

        // 离线再次读取：正常返回旧缓存并标记 isOffline = true（不抛错）
        val offline = repository.getReport(108.968, 34.073).getOrThrow()
        assertTrue(offline.isOffline)
        assertTrue(offline.isStale)
        assertEquals(20.0, offline.value.weather.result.realtime.temperature)
        assertEquals(first.fetchedAtMillis, offline.fetchedAtMillis)
        assertTrue(apiCalls >= 2)
        advanceUntilIdle()

        // 网络恢复：后台静默刷新成功后离线标记清除、时间戳更新
        shouldFail = false
        repository.getReport(108.968, 34.073).let { }
        advanceUntilIdle()
        val recovered = repository.getReport(108.968, 34.073).getOrThrow()
        assertFalse(recovered.isOffline)
        assertFalse(recovered.isStale)
        assertEquals(clock.wall, recovered.fetchedAtMillis)
    }

    @Test
    fun cacheOlderThan24Hours_isNotReturned_whenOffline() = runTest {
        val clock = FakeClock()
        var shouldFail = false
        val api = object : StubWeatherApi() {
            override suspend fun report(longitude: Double, latitude: Double): WeatherReport {
                if (shouldFail) throw WeatherException.Network(RuntimeException("offline"))
                return sampleReport(temperature = 6.0)
            }
        }
        val repository = repository(api, clock)
        repository.getReport(108.968, 34.073).let { }

        // 23 小时：仍在 24 小时窗口内，离线也能正常返回旧缓存
        clock.advanceBy(23.hours)
        shouldFail = true
        val stillUsable = repository.getReport(108.968, 34.073).getOrThrow()
        assertTrue(stillUsable.isStale)
        assertEquals(6.0, stillUsable.value.weather.result.realtime.temperature)
        advanceUntilIdle()

        // 超过 24 小时：旧值彻底过期，离线时同步请求失败 → Result.failure
        clock.advanceBy(2.hours)
        assertTrue(repository.getReport(108.968, 34.073).isFailure)
    }

    // ---------- 磁盘快照（离线兜底 / 冷启动回填） ----------

    @Test
    fun diskSnapshotWithinThirtyMinutes_isServedAsFreshAfterRestart_withoutNetwork() = runTest {
        val clock = FakeClock()
        val disk = FakeDiskCache()
        val onlineApi = object : StubWeatherApi() {
            override suspend fun report(longitude: Double, latitude: Double): WeatherReport =
                sampleReport(temperature = 9.0)
        }
        val repository = repository(onlineApi, clock, disk)
        val saved = repository.getReport(108.968, 34.073).getOrThrow()
        assertEquals(9.0, saved.value.weather.result.realtime.temperature)
        val lifeSaved = repository.getLifeIndices(108.968, 34.073).getOrThrow()
        assertEquals("ok", lifeSaved.value.status)

        // 主天气与生活指数各自独立落盘：分类桶正确
        val reportKey = CachedWeatherRepository.buildCoordKey(CachedWeatherRepository.PREFIX_REPORT, 108.968, 34.073)
        val lifeKey = CachedWeatherRepository.buildCoordKey(CachedWeatherRepository.PREFIX_LIFE, 108.968, 34.073)
        assertEquals(2, disk.records.size)
        assertEquals(WeatherCacheBucket.REPORT, disk.buckets[reportKey])
        assertEquals(WeatherCacheBucket.LIFE, disk.buckets[lifeKey])
        val reportRecord = disk.records.getValue(reportKey)
        val lifeRecord = disk.records.getValue(lifeKey)
        assertEquals(saved.fetchedAtMillis, reportRecord.fetchedAtMillis)
        assertEquals(lifeSaved.fetchedAtMillis, lifeRecord.fetchedAtMillis)
        assertTrue(reportRecord.payloadJson.contains("\"realtime\""))
        assertTrue(lifeRecord.payloadJson.contains("\"status\":\"ok\""))
        assertFalse(lifeRecord.payloadJson.contains("\"realtime\""))

        // 模拟进程重启（新仓库内存为空）：10 分钟后且无网络，仍按新鲜缓存直接返回，不调用 API
        clock.advanceBy(10.minutes)
        var apiCalls = 0
        val offlineApi = object : StubWeatherApi() {
            override suspend fun report(longitude: Double, latitude: Double): WeatherReport {
                apiCalls++
                throw WeatherException.Network(RuntimeException("offline"))
            }
        }
        val restarted = repository(offlineApi, clock, disk)
        val restored = restarted.getReport(108.968, 34.073).getOrThrow()
        assertEquals(0, apiCalls)
        assertEquals(9.0, restored.value.weather.result.realtime.temperature)
        assertFalse(restored.isStale)
        assertFalse(restored.isOffline)
        assertEquals(saved.fetchedAtMillis, restored.fetchedAtMillis)
        assertEquals("ok", restored.value.lifeIndices.status, "生活指数从独立磁盘快照回填")
    }

    @Test
    fun diskSnapshotBetweenThirtyMinutesAnd24Hours_isServedOfflineAfterRestart_andMarksOffline() = runTest {
        val clock = FakeClock()
        val disk = FakeDiskCache()
        val onlineApi = object : StubWeatherApi() {
            override suspend fun report(longitude: Double, latitude: Double): WeatherReport =
                sampleReport(temperature = 14.0)
        }
        val saved = repository(onlineApi, clock, disk).getReport(108.968, 34.073).getOrThrow()

        // 3 小时后重启且断网：磁盘快照仍是 24 小时内的旧缓存
        clock.advanceBy(3.hours)
        val offlineApi = object : StubWeatherApi() {
            override suspend fun report(longitude: Double, latitude: Double): WeatherReport =
                throw WeatherException.Network(RuntimeException("offline"))
        }
        val restarted = repository(offlineApi, clock, disk)
        val callbacks = mutableListOf<WeatherSnapshot<WeatherReport>>()
        val stale = restarted.getReport(108.968, 34.073, onRefresh = { callbacks += it }).getOrThrow()
        assertEquals(14.0, stale.value.weather.result.realtime.temperature)
        assertTrue(stale.isStale)
        assertFalse(stale.isOffline)
        assertEquals(saved.fetchedAtMillis, stale.fetchedAtMillis)

        // 后台刷新（断网）失败 → 离线快照回调 + 后续读取 isOffline = true
        advanceUntilIdle()
        val offlineCallback = callbacks.single()
        assertTrue(offlineCallback.isOffline)
        assertTrue(offlineCallback.isStale)
        assertEquals(14.0, offlineCallback.value.weather.result.realtime.temperature)
        assertEquals(saved.fetchedAtMillis, offlineCallback.fetchedAtMillis)

        val offline = restarted.getReport(108.968, 34.073).getOrThrow()
        assertTrue(offline.isOffline)
        assertEquals(14.0, offline.value.weather.result.realtime.temperature)
        assertEquals(saved.fetchedAtMillis, offline.fetchedAtMillis)
    }

    @Test
    fun diskSnapshotOlderThan24Hours_isIgnored_andRefetchedFromNetwork() = runTest {
        val clock = FakeClock()
        val disk = FakeDiskCache()
        val saved = repository(object : StubWeatherApi() {
            override suspend fun report(longitude: Double, latitude: Double): WeatherReport =
                sampleReport(temperature = 5.0)
        }, clock, disk).getReport(108.968, 34.073).getOrThrow()

        clock.advanceBy(25.hours)
        var apiCalls = 0
        val freshApi = object : StubWeatherApi() {
            override suspend fun report(longitude: Double, latitude: Double): WeatherReport {
                apiCalls++
                return sampleReport(temperature = 7.0)
            }
        }
        val restarted = repository(freshApi, clock, disk)
        val value = restarted.getReport(108.968, 34.073).getOrThrow()
        assertEquals(1, apiCalls, "超过 24 小时的磁盘快照必须忽略并重新请求")
        assertEquals(7.0, value.value.weather.result.realtime.temperature)
        assertFalse(value.isStale)
        assertTrue(value.fetchedAtMillis > saved.fetchedAtMillis)
    }

    @Test
    fun corruptedDiskSnapshot_isTreatedAsCacheMiss_andRecoversFromNetwork() = runTest {
        val clock = FakeClock()
        val disk = FakeDiskCache()
        val reportKey = CachedWeatherRepository.buildCoordKey(CachedWeatherRepository.PREFIX_REPORT, 108.968, 34.073)
        val lifeKey = CachedWeatherRepository.buildCoordKey(CachedWeatherRepository.PREFIX_LIFE, 108.968, 34.073)
        disk.records[reportKey] = WeatherDiskRecord("{not-json", clock.wall)
        disk.records[lifeKey] = WeatherDiskRecord("{not-json", clock.wall)

        val api = object : StubWeatherApi() {
            override suspend fun report(longitude: Double, latitude: Double): WeatherReport =
                sampleReport(temperature = 3.0)
        }
        val value = repository(api, clock, disk).getReport(108.968, 34.073).getOrThrow()
        assertEquals(3.0, value.value.weather.result.realtime.temperature)
        assertFalse(value.isStale)
        // 成功后磁盘被合法快照覆盖
        assertTrue(disk.records.getValue(reportKey).payloadJson.contains("\"realtime\""))
    }

    // ---------- forceRefresh / 失败与缓存 ----------

    @Test
    fun forceRefresh_bypassesValidCache_andRenewsTtl() = runTest {
        val clock = FakeClock()
        var apiCalls = 0
        val api = object : StubWeatherApi() {
            override suspend fun report(longitude: Double, latitude: Double): WeatherReport {
                apiCalls++
                return sampleReport(temperature = apiCalls.toDouble())
            }
        }
        val repository = repository(api, clock)

        repository.getReport(108.968, 34.073)
        assertEquals(1, apiCalls)
        clock.advanceBy(10.minutes)
        repository.getReport(108.968, 34.073)
        assertEquals(1, apiCalls, "10 分钟内命中缓存")

        val refreshed = repository.getReport(108.968, 34.073, forceRefresh = true).getOrThrow()
        assertEquals(2, apiCalls)
        assertEquals(2.0, refreshed.value.weather.result.realtime.temperature)
        assertFalse(refreshed.isStale)

        // 刷新后新鲜期重新计时：再过 20 分钟仍命中（累计 30 分钟但从刷新时刻算 20 分钟）
        clock.advanceBy(20.minutes)
        val stillFresh = repository.getReport(108.968, 34.073).getOrThrow()
        assertEquals(2, apiCalls)
        assertFalse(stillFresh.isStale)
        assertEquals(2.0, stillFresh.value.weather.result.realtime.temperature)
    }

    @Test
    fun forceRefreshFailure_returnsFailure_andKeepsOldCacheUsable() = runTest {
        val clock = FakeClock()
        var shouldFail = false
        val api = object : StubWeatherApi() {
            override suspend fun report(longitude: Double, latitude: Double): WeatherReport {
                if (shouldFail) throw WeatherException.Network(RuntimeException("offline"))
                return sampleReport(temperature = 18.0)
            }
        }
        val repository = repository(api, clock)
        repository.getReport(108.968, 34.073).let { }

        clock.advanceBy(5.minutes)
        shouldFail = true
        assertTrue(repository.getReport(108.968, 34.073, forceRefresh = true).isFailure)

        // 手动刷新失败不清除旧缓存；新鲜期内后续读取仍直接命中旧值
        shouldFail = false
        val kept = repository.getReport(108.968, 34.073).getOrThrow()
        assertEquals(18.0, kept.value.weather.result.realtime.temperature)
        assertFalse(kept.isStale)
    }

    @Test
    fun failuresAreNotCached_andNextCallRecovers() = runTest {
        var apiCalls = 0
        var shouldFail = true
        val api = object : StubWeatherApi() {
            override suspend fun report(longitude: Double, latitude: Double): WeatherReport {
                apiCalls++
                if (shouldFail) throw WeatherException.Http(503)
                return sampleReport(temperature = 8.0)
            }
        }
        val repository = repository(api)

        assertTrue(repository.getReport(108.94, 34.27).isFailure)
        shouldFail = false
        val recovered = repository.getReport(108.94, 34.27).getOrThrow()
        assertEquals(2, apiCalls)
        assertEquals(8.0, recovered.value.weather.result.realtime.temperature)
        assertFalse(recovered.isStale)
    }

    @Test
    fun concurrentRequestsForSameRoundedCoordinate_areMergedBySingleFlight() = runTest {
        var apiCalls = 0
        val gate = CompletableDeferred<Unit>()
        val api = object : StubWeatherApi() {
            override suspend fun report(longitude: Double, latitude: Double): WeatherReport {
                apiCalls++
                gate.await()
                return sampleReport(temperature = 5.0)
            }
        }
        val repository = repository(api)

        val deferreds = (1..5).map {
            async { repository.getReport(longitude = 108.96799, latitude = 34.073274) }
        }
        yield()
        gate.complete(Unit)
        val results = deferreds.awaitAll()

        assertEquals(1, apiCalls)
        assertEquals(5, results.size)
        assertTrue(results.all { it.isSuccess && it.getOrThrow().value.weather.result.realtime.temperature == 5.0 })
    }

    // ---------- 限行 SWR / 磁盘 ----------

    @Test
    fun vehicleLimitFailureDoesNotAffectWeatherReport_andIsNotCached() = runTest {
        var reportCalls = 0
        var limitCalls = 0
        var limitFails = true
        val api = object : StubWeatherApi() {
            override suspend fun report(longitude: Double, latitude: Double): WeatherReport {
                reportCalls++
                return sampleReport(temperature = 2.0)
            }

            override suspend fun vehicleLimit(longitude: Double, latitude: Double): CaiyunVehicleLimitResponse {
                limitCalls++
                if (limitFails) throw WeatherException.Network(RuntimeException("limit offline"))
                return CaiyunVehicleLimitResponse(status = "ok")
            }
        }
        val repository = repository(api)

        val report = repository.getReport(108.94, 34.27)
        assertTrue(report.isSuccess, "限行接口状态不影响天气报告")
        assertTrue(repository.getVehicleLimit(108.94, 34.27).isFailure)
        assertEquals(1, limitCalls)

        // 限行失败后再次调用会重试（失败不缓存）
        limitFails = false
        assertTrue(repository.getVehicleLimit(108.94, 34.27).isSuccess)
        assertEquals(2, limitCalls)

        // 天气报告仍命中缓存，不因限行请求被重复拉取
        assertTrue(repository.getReport(108.94, 34.27).isSuccess)
        assertEquals(1, reportCalls)
    }

    @Test
    fun vehicleLimit_isPersistedUnderVehicleLimitBucket_andServedOfflineWithin24Hours() = runTest {
        val clock = FakeClock()
        val disk = FakeDiskCache()
        val onlineApi = object : StubWeatherApi() {
            override suspend fun vehicleLimit(longitude: Double, latitude: Double): CaiyunVehicleLimitResponse =
                CaiyunVehicleLimitResponse(status = "ok")
        }
        val saved = repository(onlineApi, clock, disk).getVehicleLimit(108.968, 34.073).getOrThrow()
        assertEquals("ok", saved.value.status)
        val limitKey = CachedWeatherRepository.buildCoordKey(CachedWeatherRepository.PREFIX_VEHICLE_LIMIT, 108.968, 34.073)
        assertEquals(WeatherCacheBucket.VEHICLE_LIMIT, disk.buckets[limitKey])
        assertEquals(saved.fetchedAtMillis, disk.records.getValue(limitKey).fetchedAtMillis)

        // 2 小时后重启且断网：旧限行数据仍正常返回，刷新失败后标记离线
        clock.advanceBy(2.hours)
        val offlineApi = object : StubWeatherApi() {
            override suspend fun vehicleLimit(longitude: Double, latitude: Double): CaiyunVehicleLimitResponse =
                throw WeatherException.Network(RuntimeException("offline"))
        }
        val restarted = repository(offlineApi, clock, disk)
        val callbacks = mutableListOf<WeatherSnapshot<CaiyunVehicleLimitResponse>>()
        val stale = restarted.getVehicleLimit(108.968, 34.073, onRefresh = { callbacks += it }).getOrThrow()
        assertEquals("ok", stale.value.status)
        assertTrue(stale.isStale)
        assertEquals(saved.fetchedAtMillis, stale.fetchedAtMillis)

        advanceUntilIdle()
        assertTrue(callbacks.single().isOffline)
        val offline = restarted.getVehicleLimit(108.968, 34.073).getOrThrow()
        assertTrue(offline.isOffline)
        assertEquals("ok", offline.value.status)
    }

    // ---------- 生活指数独立 2 小时缓存 / 15 天磁盘快照 ----------

    @Test
    fun lifeIndices_haveTwoHourFreshTtlIndependentFromWeatherRefresh_andPersistInLifeBucket() = runTest {
        val clock = FakeClock()
        val disk = FakeDiskCache()
        var weatherCalls = 0
        var lifeCalls = 0
        val api = object : StubWeatherApi() {
            override suspend fun weather(longitude: Double, latitude: Double): CaiyunWeatherResponse {
                weatherCalls++
                return sampleReport(temperature = 10.0 + weatherCalls).weather
            }

            override suspend fun lifeIndices(longitude: Double, latitude: Double): CaiyunLifeIndexResponse {
                lifeCalls++
                return lifePayload(level = 3 + lifeCalls)
            }
        }
        val repository = repository(api, clock, disk)

        val firstWeather = repository.getReport(108.968, 34.073).getOrThrow()
        assertEquals(1, weatherCalls)
        val firstLife = repository.getLifeIndices(108.968, 34.073).getOrThrow()
        assertEquals(1, lifeCalls)
        assertEquals(4, firstLife.value.result.entriesOf("DressingIndex").single().level)
        val lifeKey = CachedWeatherRepository.buildCoordKey(CachedWeatherRepository.PREFIX_LIFE, 108.968, 34.073)
        assertEquals(WeatherCacheBucket.LIFE, disk.buckets[lifeKey])
        assertTrue(disk.records.getValue(lifeKey).payloadJson.contains("DressingIndex"))

        // 1 小时后：天气超过 30 分钟新鲜期走 stale 秒开 + 后台刷新；生活指数仍在 2 小时新鲜期内不重复请求
        clock.advanceBy(1.hours)
        val staleWeather = repository.getReport(108.968, 34.073).getOrThrow()
        assertTrue(staleWeather.isStale)
        advanceUntilIdle()
        assertEquals(2, weatherCalls, "天气 30 分钟新鲜期后后台刷新")
        val stillFreshLife = repository.getLifeIndices(108.968, 34.073).getOrThrow()
        assertFalse(stillFreshLife.isStale)
        assertEquals(1, lifeCalls, "生活指数 2 小时新鲜期内不随天气刷新重复拉取")
        assertEquals(4, stillFreshLife.value.result.entriesOf("DressingIndex").single().level)

        // 累计 2 小时 1 分钟：生活指数进入 stale 窗口，立即返回旧值并后台静默刷新
        clock.advanceBy(1.hours + 1.minutes)
        val callbacks = mutableListOf<WeatherSnapshot<CaiyunLifeIndexResponse>>()
        val staleLife = repository.getLifeIndices(108.968, 34.073, onRefresh = { callbacks += it }).getOrThrow()
        assertTrue(staleLife.isStale)
        assertFalse(staleLife.isOffline)
        assertEquals(4, staleLife.value.result.entriesOf("DressingIndex").single().level)
        assertEquals(firstLife.fetchedAtMillis, staleLife.fetchedAtMillis)

        advanceUntilIdle()
        assertEquals(2, lifeCalls)
        assertEquals(5, callbacks.single().value.result.entriesOf("DressingIndex").single().level)
    }

    @Test
    fun lifeIndicesDiskSnapshot_isServedFreshWithinTwoHoursAfterRestart() = runTest {
        val clock = FakeClock()
        val disk = FakeDiskCache()
        val onlineApi = object : StubWeatherApi() {
            override suspend fun lifeIndices(longitude: Double, latitude: Double): CaiyunLifeIndexResponse =
                lifePayload(level = 4)
        }
        val saved = repository(onlineApi, clock, disk).getLifeIndices(108.968, 34.073).getOrThrow()
        assertFalse(saved.isStale)

        // 1 小时后重启且断网：仍在 2 小时新鲜期内，直接从 LIFE 磁盘快照返回，不请求网络
        clock.advanceBy(1.hours)
        var lifeCalls = 0
        val offlineApi = object : StubWeatherApi() {
            override suspend fun lifeIndices(longitude: Double, latitude: Double): CaiyunLifeIndexResponse {
                lifeCalls++
                throw WeatherException.Network(RuntimeException("offline"))
            }
        }
        val restored = repository(offlineApi, clock, disk).getLifeIndices(108.968, 34.073).getOrThrow()
        assertEquals(0, lifeCalls)
        assertEquals(4, restored.value.result.entriesOf("DressingIndex").single().level)
        assertFalse(restored.isStale)
        assertFalse(restored.isOffline)
        assertEquals(saved.fetchedAtMillis, restored.fetchedAtMillis)
    }

    @Test
    fun lifeIndicesFailure_returnsFailureButKeepsWeatherAvailable() = runTest {
        val api = object : StubWeatherApi() {
            override suspend fun weather(longitude: Double, latitude: Double): CaiyunWeatherResponse =
                sampleReport(temperature = 8.0).weather

            override suspend fun lifeIndices(longitude: Double, latitude: Double): CaiyunLifeIndexResponse =
                throw WeatherException.Http(503)
        }
        val repository = repository(api)
        assertTrue(repository.getLifeIndices(108.968, 34.073).isFailure)
        val weather = repository.getReport(108.968, 34.073).getOrThrow()
        assertEquals(8.0, weather.value.weather.result.realtime.temperature)
        assertTrue(weather.value.lifeIndices.result.entriesOf("DressingIndex").isEmpty())
    }

    // ---------- 地理编码内存缓存 ----------

    @Test
    fun geoSearch_isCachedAndNormalized_andReversePlaceIsCached() = runTest {
        val clock = FakeClock()
        var searchCalls = 0
        var reverseCalls = 0
        val api = object : StubWeatherApi() {
            override suspend fun searchGeo(keyword: String, limit: Int): List<GeoPlace> {
                searchCalls++
                return listOf(GeoPlace("滴道区", "黑龙江省 鸡西市 滴道区", 45.349068, 130.844193))
            }

            override suspend fun reverseGeo(longitude: Double, latitude: Double): GeoPlace? {
                reverseCalls++
                return GeoPlace("滴道区", "黑龙江省 鸡西市 滴道区")
            }
        }
        val repository = repository(api, clock)

        assertEquals("滴道区", repository.searchPlaces("滴道").getOrThrow().single().name)
        assertEquals("滴道区", repository.searchPlaces("  滴道  ").getOrThrow().single().name)
        assertEquals(1, searchCalls, "同关键词去空白缓存命中")

        clock.advanceBy(31.minutes)
        repository.searchPlaces("滴道")
        assertEquals(2, searchCalls, "30 分钟内存缓存过期后重新请求")

        assertEquals("滴道区", repository.reversePlace(130.844193, 45.349068).getOrThrow()?.name)
        assertEquals("滴道区", repository.reversePlace(130.8441931, 45.3490681).getOrThrow()?.name)
        assertEquals(1, reverseCalls, "同坐标 3 位小数格网缓存命中")
    }

    @Test
    fun geoSearchFailure_isNotCached_andRecovers() = runTest {
        val clock = FakeClock()
        var shouldFail = true
        var calls = 0
        val api = object : StubWeatherApi() {
            override suspend fun searchGeo(keyword: String, limit: Int): List<GeoPlace> {
                calls++
                if (shouldFail) throw WeatherException.Network(RuntimeException("geo offline"))
                return listOf(GeoPlace("滴道区", "", 45.349068, 130.844193))
            }
        }
        val repository = repository(api, clock)
        assertTrue(repository.searchPlaces("滴道").isFailure)
        shouldFail = false
        assertEquals("滴道区", repository.searchPlaces("滴道").getOrThrow().single().name)
        assertEquals(2, calls)
    }

    // ---------- 逆地理名称 / 键格式 ----------

    @Test
    fun locationNameIsCachedAndClearAllDropsCaches() = runTest {
        val clock = FakeClock()
        var nameCalls = 0
        val api = object : StubWeatherApi() {
            override suspend fun locationName(longitude: Double, latitude: Double): ResolvedLocation {
                nameCalls++
                return ResolvedLocation(address = "长安区$nameCalls", source = "coord2text")
            }
        }
        val repository = repository(api, clock)

        assertEquals("长安区1", repository.getLocationName(108.94, 34.27).getOrThrow().address)
        assertEquals("长安区1", repository.getLocationName(108.9401, 34.2701).getOrThrow().address)
        assertEquals(1, nameCalls)

        repository.clearAll()
        assertEquals("长安区2", repository.getLocationName(108.94, 34.27).getOrThrow().address)
        assertEquals(2, nameCalls)
    }

    @Test
    fun buildCoordKey_roundsToThreeDecimals_latBeforeLongitude() {
        assertEquals(
            "weather:report:34.073:108.968",
            CachedWeatherRepository.buildCoordKey("report", longitude = 108.96799, latitude = 34.073274),
        )
        assertEquals(
            "weather:limit:40.748:-73.986",
            CachedWeatherRepository.buildCoordKey("limit", longitude = -73.9857, latitude = 40.7484),
        )
        assertEquals(
            "weather:report:0.000:0.000",
            CachedWeatherRepository.buildCoordKey("report", longitude = -0.0004, latitude = -0.0004),
        )
        assertEquals(
            "weather:life:31.230:121.474",
            CachedWeatherRepository.buildCoordKey("life", longitude = 121.4737, latitude = 31.2304),
        )
    }

    // ---------- 测试替身 ----------

    /** 同时驱动单调时钟（新鲜期判断）与墙钟（磁盘 fetchedAtMillis），保证两侧时间一致推进。 */
    private class FakeClock(
        startMonotonicMillis: Long = 0L,
        startWallMillis: Long = BASE_WALL_MILLIS,
    ) : MonotonicClock {
        private var elapsed = startMonotonicMillis
        var wall: Long = startWallMillis
        override fun elapsedMillis(): Long = elapsed

        fun advanceBy(duration: Duration) {
            val delta = duration.inWholeMilliseconds
            elapsed += delta
            wall += delta
        }

        companion object {
            const val BASE_WALL_MILLIS: Long = 1_760_000_000_000L
        }
    }

    private class FakeDiskCache : WeatherDiskCache {
        val records = LinkedHashMap<String, WeatherDiskRecord>()
        val buckets = LinkedHashMap<String, WeatherCacheBucket>()

        override suspend fun read(key: String): WeatherDiskRecord? = records[key]

        override suspend fun write(
            key: String,
            bucket: WeatherCacheBucket,
            payloadJson: String,
            fetchedAtMillis: Long,
        ) {
            records[key] = WeatherDiskRecord(payloadJson, fetchedAtMillis)
            buckets[key] = bucket
        }
    }

    private fun TestScope.repository(
        api: WeatherApi,
        clock: FakeClock = FakeClock(),
        disk: WeatherDiskCache = NoWeatherDiskCache,
    ): CachedWeatherRepository = CachedWeatherRepository(
        weatherApi = api,
        clock = clock,
        // 不用 backgroundScope：其 ReportingSupervisorJob 会把异步 loader 的预期失败上报为测试失败
        scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)),
        diskCache = disk,
        wallClock = { clock.wall },
    )

    private fun sampleReport(temperature: Double): WeatherReport = WeatherReport(
        weather = CaiyunWeatherResponse(
            status = "ok",
            tzshift = 28_800,
            timezone = "Asia/Shanghai",
            serverTime = 1_797_351_077L,
            result = WeatherResult(
                realtime = RealtimeWeather(temperature = temperature, skycon = "CLEAR_DAY"),
            ),
        ),
        lifeIndices = CaiyunLifeIndexResponse(status = "ok"),
    )

    private fun lifePayload(level: Int): CaiyunLifeIndexResponse = CaiyunLifeIndexResponse(
        status = "ok",
        result = LifeIndexResult(
            DressingIndex = listOf(
                LifeIndexEntry(
                    datetime = "2026-12-16T00:00:00+08:00",
                    level = level,
                    desc = "较冷",
                    detail = "建议穿外套",
                ),
            ),
        ),
    )
}

private open class StubWeatherApi : WeatherApi {
    override suspend fun report(longitude: Double, latitude: Double): WeatherReport = error("Not stubbed")

    override suspend fun weather(longitude: Double, latitude: Double): CaiyunWeatherResponse =
        report(longitude, latitude).weather

    override suspend fun lifeIndices(longitude: Double, latitude: Double): CaiyunLifeIndexResponse =
        report(longitude, latitude).lifeIndices

    override suspend fun searchGeo(keyword: String, limit: Int): List<GeoPlace> = emptyList()

    override suspend fun reverseGeo(longitude: Double, latitude: Double): GeoPlace? = null

    override suspend fun vehicleLimit(longitude: Double, latitude: Double): CaiyunVehicleLimitResponse =
        error("Not stubbed")

    override suspend fun locationName(longitude: Double, latitude: Double): ResolvedLocation =
        ResolvedLocation(address = "长安区", source = "caiyun")

    override suspend fun coord2text(longitude: Double, latitude: Double): String = "长安区"

    override suspend fun amapRegeo(
        longitude: Double,
        latitude: Double,
        extensions: String,
        radius: Int?,
    ): AmapRegeoResult = error("Not stubbed")

    override suspend fun amapConvert(
        longitude: Double,
        latitude: Double,
        coordsys: String,
    ): List<AmapCoordinate> = emptyList()

    override suspend fun cities(): List<WeatherCity> = emptyList()
}
