package com.trackr.core.data.repository

import com.trackr.core.model.AppUpdateInfo
import com.trackr.core.model.UpdateCheckResult
import com.trackr.core.testing.FakeSettingsRepository
import com.trackr.core.testing.FakeUpdateChecker
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

class AutoUpdateCheckCoordinatorTest {

    private class MutableClock(private var millis: Long = 1_000_000L) : Clock {
        override fun now(): Instant = Instant.fromEpochMilliseconds(millis)
        fun advance(deltaMillis: Long) {
            millis += deltaMillis
        }
    }

    private fun updateInfo(
        versionCode: Int = 102,
        versionName: String = "1.0.2",
        publishTime: String = "2026-12-30"
    ) = AppUpdateInfo(
        versionCode = versionCode,
        versionName = versionName,
        changelog = "修复位置明示告知死锁",
        downloadUrl = "https://github.com/xjlverycool-maker/168/releases/tag/v1.0.2",
        publishTime = publishTime
    )

    private fun create(
        settings: FakeSettingsRepository = FakeSettingsRepository().apply { setAutoCheckUpdateEnabled(true) },
        checker: FakeUpdateChecker = FakeUpdateChecker(UpdateCheckResult.HasUpdate(updateInfo(), isForceUpdate = true)),
        clock: MutableClock = MutableClock()
    ) = AutoUpdateCheckCoordinator(
        settings = settings,
        updateChecker = checker,
        versionProvider = { 101 to "1.0.1" },
        clock = clock,
        minIntervalMillis = 6L * 60L * 60L * 1_000L
    )

    @Test
    fun disabledByDefault_neverCallsChecker_andNeverShowsBadge() = runTest {
        val settings = FakeSettingsRepository()
        val checker = FakeUpdateChecker(UpdateCheckResult.HasUpdate(updateInfo(), isForceUpdate = false))
        val coordinator = create(settings = settings, checker = checker)

        assertEquals(AutoUpdateCheckOutcome.DISABLED, coordinator.checkOnLaunchIfEnabled())
        assertEquals(0, checker.checkCount)
        assertNull(coordinator.autoUpdateAvailable.value)
    }

    @Test
    fun enabled_checksOnce_andPublishesAutoUpdateNoticeOnly() = runTest {
        val checker = FakeUpdateChecker(UpdateCheckResult.HasUpdate(updateInfo(), isForceUpdate = true))
        val coordinator = create(checker = checker)

        assertEquals(AutoUpdateCheckOutcome.HAS_UPDATE, coordinator.checkOnLaunchIfEnabled())
        assertEquals(1, checker.checkCount)
        assertEquals(false, checker.lastIncludeBeta)
        assertEquals("1.0.2", coordinator.autoUpdateAvailable.value?.versionName)
        assertEquals("2026-12-30", coordinator.autoUpdateAvailable.value?.publishTime)
    }

    @Test
    fun enabled_withinThrottleWindow_doesNotCallCheckerAgain() = runTest {
        val clock = MutableClock()
        val checker = FakeUpdateChecker(UpdateCheckResult.HasUpdate(updateInfo(), isForceUpdate = false))
        val coordinator = create(checker = checker, clock = clock)

        assertEquals(AutoUpdateCheckOutcome.HAS_UPDATE, coordinator.checkOnLaunchIfEnabled())
        clock.advance(60L * 60L * 1_000L)
        assertEquals(AutoUpdateCheckOutcome.THROTTLED, coordinator.checkOnLaunchIfEnabled())
        assertEquals(1, checker.checkCount)
        assertEquals("1.0.2", coordinator.autoUpdateAvailable.value?.versionName)

        clock.advance(6L * 60L * 60L * 1_000L)
        assertEquals(AutoUpdateCheckOutcome.HAS_UPDATE, coordinator.checkOnLaunchIfEnabled())
        assertEquals(2, checker.checkCount)
    }

    @Test
    fun concurrentCalls_areDeduplicated() = runTest {
        val checker = FakeUpdateChecker(UpdateCheckResult.HasUpdate(updateInfo(), isForceUpdate = false))
        val coordinator = create(checker = checker)

        val first = async { coordinator.checkOnLaunchIfEnabled() }
        val second = async { coordinator.checkOnLaunchIfEnabled() }
        val outcomes = listOf(first.await(), second.await())

        assertEquals(1, checker.checkCount)
        assertTrue(outcomes.contains(AutoUpdateCheckOutcome.HAS_UPDATE))
        assertTrue(outcomes.contains(AutoUpdateCheckOutcome.THROTTLED))
    }

    @Test
    fun disablingAfterCheck_clearsBadgeImmediately_andStopsFutureRequests() = runTest {
        val clock = MutableClock()
        val settings = FakeSettingsRepository().apply { setAutoCheckUpdateEnabled(true) }
        val checker = FakeUpdateChecker(UpdateCheckResult.HasUpdate(updateInfo(), isForceUpdate = false))
        val coordinator = create(settings = settings, checker = checker, clock = clock)

        assertEquals(AutoUpdateCheckOutcome.HAS_UPDATE, coordinator.checkOnLaunchIfEnabled())
        assertEquals("1.0.2", coordinator.autoUpdateAvailable.value?.versionName)

        settings.setAutoCheckUpdateEnabled(false)
        coordinator.onAutoCheckDisabled()
        assertNull(coordinator.autoUpdateAvailable.value)

        clock.advance(24L * 60L * 60L * 1_000L)
        assertEquals(AutoUpdateCheckOutcome.DISABLED, coordinator.checkOnLaunchIfEnabled())
        assertEquals(1, checker.checkCount)
        assertNull(coordinator.autoUpdateAvailable.value)
    }

    @Test
    fun upToDateAndError_clearBadge_withoutBlockingManualChecker() = runTest {
        val clock = MutableClock()
        val checker = FakeUpdateChecker(UpdateCheckResult.HasUpdate(updateInfo(), isForceUpdate = false))
        val coordinator = create(checker = checker, clock = clock)

        assertEquals(AutoUpdateCheckOutcome.HAS_UPDATE, coordinator.checkOnLaunchIfEnabled())
        clock.advance(6L * 60L * 60L * 1_000L)

        checker.result = UpdateCheckResult.UpToDate("1.0.1")
        assertEquals(AutoUpdateCheckOutcome.UP_TO_DATE, coordinator.checkOnLaunchIfEnabled())
        assertNull(coordinator.autoUpdateAvailable.value)

        clock.advance(6L * 60L * 60L * 1_000L)
        checker.result = UpdateCheckResult.Error("网络不可用")
        assertEquals(AutoUpdateCheckOutcome.ERROR, coordinator.checkOnLaunchIfEnabled())
        assertNull(coordinator.autoUpdateAvailable.value)

        // 手动入口直接走 UpdateChecker，不受自动检查的错误与节流影响
        assertEquals(
            UpdateCheckResult.Error("网络不可用"),
            checker.checkForUpdates(101, "1.0.1", includeBeta = false)
        )
        assertEquals(4, checker.checkCount)
    }
}
