package com.trackr.core.data.repository

import com.trackr.core.domain.platform.UpdateChecker
import com.trackr.core.model.AppUpdateInfo
import com.trackr.core.model.UpdateCheckResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock

/**
 * 启动 / 前台自动检查更新的门控与去重协调器（commonMain）。
 *
 * 与「关于」页的手动「检查更新 / 发行说明」严格解耦：
 * - 自动检查只由宿主在启动 / 回到前台时调用 [checkOnLaunchIfEnabled]，且只在
 *   [SettingsRepository.autoCheckUpdateEnabled] 为 true 时发起网络请求；
 * - 开关关闭时直接返回 [AutoUpdateCheckOutcome.DISABLED]，零请求、零弹窗、零角标；
 * - 自动检查发现新版本时只更新 [autoUpdateAvailable]（供角标 / 提示使用），不自动弹发行说明弹窗；
 * - 手动检查不经过本协调器，始终可用，不受开关与节流影响。
 *
 * 并发与节流：用 [Mutex] 串行化，同一时刻只会有一个检查请求在飞；两次成功/尝试之间至少间隔
 * [minIntervalMillis]，避免每次 onStart 都打更新源。
 */
class AutoUpdateCheckCoordinator(
    private val settings: SettingsRepository,
    private val updateChecker: UpdateChecker,
    private val versionProvider: () -> Pair<Int, String>,
    private val clock: Clock = Clock.System,
    private val minIntervalMillis: Long = DEFAULT_MIN_INTERVAL_MILLIS
) {
    private val _autoUpdateAvailable = MutableStateFlow<AppUpdateInfo?>(null)

    /** 自动检查发现的待提示版本；开关关闭或检查无更新时为 null */
    val autoUpdateAvailable: StateFlow<AppUpdateInfo?> = _autoUpdateAvailable.asStateFlow()

    private val mutex = Mutex()
    private var lastAttemptAtMillis = 0L

    suspend fun checkOnLaunchIfEnabled(): AutoUpdateCheckOutcome {
        if (!settings.autoCheckUpdateEnabled.value) {
            onAutoCheckDisabled()
            return AutoUpdateCheckOutcome.DISABLED
        }
        return mutex.withLock {
            // 等锁期间用户可能刚关掉开关，进锁后再复核一次
            if (!settings.autoCheckUpdateEnabled.value) {
                onAutoCheckDisabled()
                return@withLock AutoUpdateCheckOutcome.DISABLED
            }
            val now = clock.now().toEpochMilliseconds()
            if (lastAttemptAtMillis != 0L && now - lastAttemptAtMillis < minIntervalMillis) {
                return@withLock AutoUpdateCheckOutcome.THROTTLED
            }
            lastAttemptAtMillis = now
            val (currentVersionCode, currentVersionName) = versionProvider()
            val outcome = runCatching {
                updateChecker.checkForUpdates(
                    currentVersionCode = currentVersionCode,
                    currentVersionName = currentVersionName,
                    includeBeta = settings.betaUpdates.value
                )
            }
            // 检查过程中用户关掉开关：丢弃这次结果，不留角标
            if (!settings.autoCheckUpdateEnabled.value) {
                onAutoCheckDisabled()
                return@withLock AutoUpdateCheckOutcome.DISABLED
            }
            when (val result = outcome.getOrNull()) {
                is UpdateCheckResult.HasUpdate -> {
                    _autoUpdateAvailable.value = result.updateInfo
                    AutoUpdateCheckOutcome.HAS_UPDATE
                }
                is UpdateCheckResult.UpToDate -> {
                    _autoUpdateAvailable.value = null
                    AutoUpdateCheckOutcome.UP_TO_DATE
                }
                is UpdateCheckResult.Error, null -> {
                    _autoUpdateAvailable.value = null
                    AutoUpdateCheckOutcome.ERROR
                }
            }
        }
    }

    /** 用户关闭「自动检查更新」时立即清掉角标与待提示版本 */
    fun onAutoCheckDisabled() {
        _autoUpdateAvailable.value = null
    }

    /** 用户忽略自动提示或完成升级后清掉角标，不影响下次节流窗口 */
    fun clearAutoUpdateNotice() {
        _autoUpdateAvailable.value = null
    }

    companion object {
        /** 自动检查的最小间隔：6 小时，避免每次回到前台都请求更新源 */
        const val DEFAULT_MIN_INTERVAL_MILLIS: Long = 6L * 60L * 60L * 1_000L
    }
}

enum class AutoUpdateCheckOutcome {
    /** 开关关闭：未发起任何请求 */
    DISABLED,
    /** 处于节流窗口内：未发起任何请求 */
    THROTTLED,
    /** 自动检查发现新版本，已写入角标状态 */
    HAS_UPDATE,
    /** 自动检查确认已是最新 */
    UP_TO_DATE,
    /** 自动检查失败，静默忽略，不影响手动入口 */
    ERROR
}
