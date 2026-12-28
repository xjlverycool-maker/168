package com.trackr.core.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.trackr.core.datastore.LocationPrivacyKeys
import com.trackr.core.domain.math.NearbyLocationPolicy
import com.trackr.core.domain.privacy.LocationPrivacyDefaults
import com.trackr.core.domain.privacy.LocationPrivacyState
import com.trackr.core.domain.privacy.NearbyLocateMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * 位置隐私状态仓库（权限与状态层）：
 * 首次第三方定位同意、附近站点定位模式（AUTO / MANUAL / OFF）、出网坐标精度档位。
 *
 * 持久化于独立 DataStore `trackr_location_privacy.preferences_pb`，不动 `trackr_settings` 与其双存储迁移。
 */
interface LocationPrivacyRepository {
    val state: StateFlow<LocationPrivacyState>

    /**
     * 记录用户对「第三方定位告知」的决定。
     *
     * - `granted = true`：写同意与当前 [LocationPrivacyDefaults.CONSENT_VERSION]；
     *   若当前模式是 [NearbyLocateMode.OFF]（首次同意或从关闭切回），默认激活 [NearbyLocateMode.AUTO]。
     * - `granted = false`：写拒绝并把模式固定为 [NearbyLocateMode.OFF]。
     */
    suspend fun setConsent(granted: Boolean)

    /** 只允许在已同意时切到 [NearbyLocateMode.AUTO]；未同意时保持 OFF（调用方应先弹告知） */
    suspend fun setMode(mode: NearbyLocateMode)

    /** 切换出网坐标精度档位（精准 / 街区模糊 / 仅城市中心） */
    suspend fun setPolicy(policy: NearbyLocationPolicy)

    /** 撤回同意：清掉同意标记并关闭定位；后续所有出网请求只发城市中心 */
    suspend fun revokeConsent()

    /**
     * 记录用户对「行程追踪定位」独立告知的决定（与附近站点定位模式互不影响）。
     * 追踪结束平台应立即停止坐标上传。
     */
    suspend fun setTrackingConsent(granted: Boolean)
}

/**
 * 内存实现：测试与不落盘的宿主使用。
 * 同步构造即视为「已加载完成」（[LocationPrivacyState.isLoaded] = true），否则界面门控会一直等状态加载。
 */
class InMemoryLocationPrivacyRepository(
    initial: LocationPrivacyState = LocationPrivacyDefaults.INITIAL.copy(isLoaded = true),
) : LocationPrivacyRepository {
    private val _state = MutableStateFlow(initial)
    override val state: StateFlow<LocationPrivacyState> = _state.asStateFlow()

    override suspend fun setConsent(granted: Boolean) {
        _state.value = if (granted) {
            val current = _state.value
            current.copy(
                consent = true,
                consentVersion = LocationPrivacyDefaults.CONSENT_VERSION,
                mode = if (current.mode == NearbyLocateMode.OFF) NearbyLocateMode.AUTO else current.mode,
            )
        } else {
            _state.value.copy(
                consent = false,
                consentVersion = LocationPrivacyDefaults.CONSENT_VERSION,
                mode = NearbyLocateMode.OFF,
            )
        }
    }

    override suspend fun setMode(mode: NearbyLocateMode) {
        val current = _state.value
        if (mode != NearbyLocateMode.OFF && current.consent != true) return
        _state.value = current.copy(mode = mode)
    }

    override suspend fun setPolicy(policy: NearbyLocationPolicy) {
        _state.value = _state.value.copy(policy = policy)
    }

    override suspend fun revokeConsent() {
        _state.value = _state.value.copy(consent = false, mode = NearbyLocateMode.OFF)
    }

    override suspend fun setTrackingConsent(granted: Boolean) {
        _state.value = _state.value.copy(trackingConsent = granted)
    }
}

/**
 * DataStore 实现。读走 [stateIn]（Eagerly，进程内一份热流），写用 `edit` 原子更新。
 * 同一进程只应创建一个实例（与 DataStore 文件一一对应）。
 */
class DataStoreLocationPrivacyRepository(
    private val dataStore: DataStore<Preferences>,
    scope: CoroutineScope,
) : LocationPrivacyRepository {

    override val state: StateFlow<LocationPrivacyState> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map(::toState)
        .stateIn(scope, SharingStarted.Eagerly, LocationPrivacyDefaults.INITIAL)

    override suspend fun setConsent(granted: Boolean) {
        dataStore.edit { prefs ->
            if (granted) {
                val currentMode = NearbyLocateMode.fromName(prefs[LocationPrivacyKeys.MODE])
                prefs[LocationPrivacyKeys.CONSENT] = CONSENT_GRANTED
                prefs[LocationPrivacyKeys.CONSENT_VERSION] = LocationPrivacyDefaults.CONSENT_VERSION
                // 首次同意 / 从关闭切回：默认激活 AUTO；用户之前选了 MANUAL 就保留
                prefs[LocationPrivacyKeys.MODE] = if (currentMode == NearbyLocateMode.OFF) {
                    NearbyLocateMode.AUTO.name
                } else {
                    currentMode.name
                }
            } else {
                prefs[LocationPrivacyKeys.CONSENT] = CONSENT_DENIED
                prefs[LocationPrivacyKeys.CONSENT_VERSION] = LocationPrivacyDefaults.CONSENT_VERSION
                prefs[LocationPrivacyKeys.MODE] = NearbyLocateMode.OFF.name
            }
        }
    }

    override suspend fun setMode(mode: NearbyLocateMode) {
        dataStore.edit { prefs ->
            val consent = prefs[LocationPrivacyKeys.CONSENT] == CONSENT_GRANTED
            if (mode != NearbyLocateMode.OFF && !consent) return@edit
            prefs[LocationPrivacyKeys.MODE] = mode.name
        }
    }

    override suspend fun setPolicy(policy: NearbyLocationPolicy) {
        dataStore.edit { prefs ->
            prefs[LocationPrivacyKeys.POLICY] = policy.name
        }
    }

    override suspend fun revokeConsent() {
        dataStore.edit { prefs ->
            prefs[LocationPrivacyKeys.CONSENT] = CONSENT_DENIED
            prefs[LocationPrivacyKeys.MODE] = NearbyLocateMode.OFF.name
        }
    }

    override suspend fun setTrackingConsent(granted: Boolean) {
        dataStore.edit { prefs ->
            prefs[LocationPrivacyKeys.TRACKING_CONSENT] = if (granted) CONSENT_GRANTED else CONSENT_DENIED
        }
    }

    private fun toState(prefs: Preferences): LocationPrivacyState {
        val consent = when (prefs[LocationPrivacyKeys.CONSENT]) {
            CONSENT_GRANTED -> true
            CONSENT_DENIED -> false
            else -> null
        }
        val storedMode = NearbyLocateMode.fromName(prefs[LocationPrivacyKeys.MODE])
        val mode = if (consent == true) storedMode else NearbyLocateMode.OFF
        return LocationPrivacyState(
            consent = consent,
            consentVersion = prefs[LocationPrivacyKeys.CONSENT_VERSION] ?: 0,
            mode = mode,
            policy = NearbyLocationPolicy.fromName(prefs[LocationPrivacyKeys.POLICY]),
            trackingConsent = when (prefs[LocationPrivacyKeys.TRACKING_CONSENT]) {
                CONSENT_GRANTED -> true
                CONSENT_DENIED -> false
                else -> null
            },
            isLoaded = true,
        )
    }

    private companion object {
        const val CONSENT_GRANTED = "granted"
        const val CONSENT_DENIED = "denied"
    }
}

/** 便捷：测试 / 预览里给一个已同意的状态仓库 */
fun grantedLocationPrivacyRepository(
    mode: NearbyLocateMode = NearbyLocateMode.AUTO,
    policy: NearbyLocationPolicy = NearbyLocationPolicy.DEFAULT,
): InMemoryLocationPrivacyRepository = InMemoryLocationPrivacyRepository(
    LocationPrivacyState(
        consent = true,
        consentVersion = LocationPrivacyDefaults.CONSENT_VERSION,
        mode = mode,
        policy = policy,
    )
)
