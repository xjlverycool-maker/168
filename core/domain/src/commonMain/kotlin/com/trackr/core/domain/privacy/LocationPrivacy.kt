package com.trackr.core.domain.privacy

import com.trackr.core.domain.math.NearbyLocationPolicy
import kotlinx.coroutines.flow.StateFlow

/**
 * 「附近站点」的定位模式（三态互斥）：
 *
 * - [AUTO]：用户同意第三方定位告知后自动定位，按 [NEARBY_AUTO_REFRESH_INTERVAL_MS] 低频刷新，
 *   并叠加位移阈值 [NEARBY_MOVE_THRESHOLD_METERS]；
 * - [MANUAL]：仅用户手动下拉刷新 / 点刷新按钮时才定位一次；
 * - [OFF]：不采集设备定位，附近站与天气一律使用当前城市中心点。
 *
 * 未同意（[LocationPrivacyState.consent] 为 null 或 false）时等价于 [OFF]。
 */
enum class NearbyLocateMode {
    AUTO,
    MANUAL,
    OFF;

    companion object {
        /** 认不出的值按最保守的 [OFF] 处理 */
        fun fromName(raw: String?): NearbyLocateMode = entries.firstOrNull { it.name == raw } ?: OFF
    }
}

/**
 * 位置隐私状态（持久化于 `trackr_location_privacy.preferences_pb`）。
 *
 * @param consent 用户对「向第三方发送（模糊化后的）定位」的明示同意：null = 从未告知；true = 已同意；false = 拒绝
 * @param consentVersion 用户同意时的告知文案版本；低于 [LocationPrivacyDefaults.CONSENT_VERSION] 需要重新告知
 * @param mode 附近站点定位模式；同意后默认 [NearbyLocateMode.AUTO]，拒绝后固定 [NearbyLocateMode.OFF]
 * @param policy 出网坐标精度档位（`精准定位` / `街区模糊(推荐)` / `仅城市中心`）
 */
data class LocationPrivacyState(
    val consent: Boolean? = null,
    val consentVersion: Int = 0,
    val mode: NearbyLocateMode = NearbyLocateMode.OFF,
    val policy: NearbyLocationPolicy = NearbyLocationPolicy.DEFAULT,
    /**
     * 行程追踪的独立明示告知（与附近站点定位模式 [mode] 完全独立）：null = 从未告知；true = 已同意；false = 本次拒绝。
     * 追踪结束即停止坐标上传；拒绝不影响附近站点定位，反之亦然。
     */
    val trackingConsent: Boolean? = null,
    /**
     * 持久化状态是否已从 DataStore 真正读出。
     * 初始占位值（[LocationPrivacyDefaults.INITIAL]）为 false：界面必须等它变 true 再决定要不要弹首次告知，
     * 否则冷启动时会先闪一下告知弹窗；坐标拦截层不受影响（未加载时按未同意处理，只会更保守）。
     */
    val isLoaded: Boolean = true,
) {
    /** 是否已经做过首次告知决策 */
    val isConsentDecided: Boolean get() = consent != null

    /** 同意书是否已过期（文案 / 接收方清单升级后要重新征求；拒绝过的用户不重复打扰） */
    val needsConsentRenewal: Boolean
        get() = consent == true && consentVersion < LocationPrivacyDefaults.CONSENT_VERSION

    /**
     * 当前是否允许采集设备定位并出网（经 [LocationSanitizer] 脱敏后）。
     * 关闭 / 拒绝后为 false：任何出网坐标都会退化为城市中心，绝不携带真实 GPS。
     */
    val isLocationEnabled: Boolean
        get() = consent == true && mode != NearbyLocateMode.OFF

    /** 是否已同意「行程追踪」独立告知 */
    val isTrackingConsentGranted: Boolean get() = trackingConsent == true

    /** 是否为允许自动刷新附近站点的状态（[NearbyLocateMode.AUTO] 且已同意） */
    val isAutoLocateEnabled: Boolean
        get() = consent == true && mode == NearbyLocateMode.AUTO
}

object LocationPrivacyDefaults {
    /** 当前告知文案版本：变更接收方或用途时 +1，已同意用户会重新看到告知弹窗 */
    const val CONSENT_VERSION: Int = 1

    /**
     * 自动刷新附近站点的最小间隔。与首页 3 秒实时到站轮询彻底解耦：
     * 实时到站轮询只刷新收藏线路，不携带任何定位坐标。
     */
    const val NEARBY_AUTO_REFRESH_INTERVAL_MS: Long = 90_000L

    /** 自动刷新附近站点时的位移阈值（米）：未移动超过该距离不重新请求附近站 */
    const val NEARBY_MOVE_THRESHOLD_METERS: Double = 100.0

    /** 未初始化时的默认状态：未告知、不定位、默认街区模糊 */
    val INITIAL: LocationPrivacyState = LocationPrivacyState(
        consent = null,
        consentVersion = 0,
        mode = NearbyLocateMode.OFF,
        policy = NearbyLocationPolicy.DEFAULT,
        isLoaded = false,
    )
}

/** 球面距离工具（附近站 100 米位移阈值用） */
object LocationDistance {
    private const val EARTH_RADIUS_METERS: Double = 6_371_000.0

    /** 两点（WGS-84）之间的 Haversine 距离，单位米 */
    fun meters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = (lat2 - lat1).toRadians()
        val dLng = (lng2 - lng1).toRadians()
        val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
            kotlin.math.cos(lat1.toRadians()) * kotlin.math.cos(lat2.toRadians()) *
            kotlin.math.sin(dLng / 2) * kotlin.math.sin(dLng / 2)
        return 2 * EARTH_RADIUS_METERS * kotlin.math.asin(kotlin.math.sqrt(a.coerceIn(0.0, 1.0)))
    }

    private fun Double.toRadians(): Double = this * kotlin.math.PI / 180.0
}

/** 出网坐标被允许的精确度级别 */
enum class LocationPrecision {
    /** 原样发送精确坐标：仅用户显式选择「精准定位」档位时，用于附近站 / 反向地理编码类请求 */
    EXACT,

    /** 收敛到约 110 米网格（3 位小数）：默认档位，单次请求无法定位到具体楼栋 */
    FUZZED,

    /** 只发送当前城市中心点：城市/区县级数据（天气、搜索、站点详情、尾号限行等）一律使用 */
    CITY_CENTER,
}

/**
 * 出网定位的用途。决定该请求最多能拿到哪一级精度：
 * 与用户位置无关或城市级即可的用途固定 [LocationPrecision.CITY_CENTER]，不看用户设置的档位。
 */
enum class LocationPurpose {
    /** 附近站点查询 */
    NEARBY_QUERY,

    /** 反向地理编码（定位名称 / 区县） */
    LOCATION_LABEL,

    /** 坐标解析城市 / 区县 */
    CITY_RESOLVE,

    /** 天气、生活指数、尾号限行（城市级） */
    WEATHER,

    /** 线路 / 站点关键字搜索 */
    TRANSIT_SEARCH,

    /** 站点详情、线路详情、站台方向判定 */
    STOP_DETAIL,
}

/** 脱敏后的出网坐标及其实施的精度级别 */
data class SanitizedLocation(
    val lat: Double,
    val lng: Double,
    val precision: LocationPrecision,
)

/**
 * 坐标精度拦截层（三层位置隐私防护的第二层）。
 *
 * 规则：
 * 1. **未同意 / 关闭定位**（`consent != true` 或 `mode == OFF`）：所有用途一律返回城市中心；
 *    城市中心由调用方或 [cityCenterProvider] 提供，仍取不到时使用 [DEFAULT_CITY_CENTER]。
 *    任何情况下都不会返回由真实 GPS 派生的坐标。
 * 2. **城市级用途**（[LocationPurpose.WEATHER]、[LocationPurpose.TRANSIT_SEARCH]、[LocationPurpose.STOP_DETAIL]）：
 *    即使用户同意并选择了精准定位，也只发城市中心（数据最小化）。
 * 3. **位置类用途**（[LocationPurpose.NEARBY_QUERY]、[LocationPurpose.LOCATION_LABEL]、[LocationPurpose.CITY_RESOLVE]）：
 *    按用户档位 [LocationPrivacyState.policy] 走 `EXACT` / `FUZZED`(3 位小数格网) / `CITY_CENTER`。
 *
 * 只影响出网参数；本地的距离计算、排序仍用调用方传入的精确坐标（见 `BaseTransitApiClient`）。
 */
class LocationSanitizer(
    private val stateFlow: StateFlow<LocationPrivacyState>,
    private val cityCenterProvider: () -> Pair<Double, Double>? = { null },
) {
    val state: LocationPrivacyState get() = stateFlow.value

    /** 当前是否允许采集设备定位（AUTO/MANUAL 且已同意） */
    fun canLocate(): Boolean = stateFlow.value.isLocationEnabled

    /** 当前是否处于「自动刷新附近站」状态 */
    fun isAutoLocateEnabled(): Boolean = stateFlow.value.isAutoLocateEnabled

    fun sanitize(
        wgsLat: Double,
        wgsLng: Double,
        purpose: LocationPurpose,
        cityCenter: Pair<Double, Double>? = null,
    ): SanitizedLocation {
        // 调用方没有有效定位（≤0 / 非法）：原样返回，不做任何捏造，也不会泄露真实坐标
        if (!wgsLat.isFinite() || !wgsLng.isFinite() || wgsLat <= 0.0 || wgsLng <= 0.0) {
            return SanitizedLocation(wgsLat, wgsLng, LocationPrecision.EXACT)
        }
        val center = (cityCenter ?: cityCenterProvider())
            ?.takeIf { it.first.isFinite() && it.second.isFinite() && it.first > 0.0 && it.second > 0.0 }
            ?: DEFAULT_CITY_CENTER
        val state = stateFlow.value

        // 第一层：未同意 / 关闭定位 —— 绝不外发真实 GPS，也不发由它派生的模糊坐标
        if (state.consent != true || state.mode == NearbyLocateMode.OFF) {
            return SanitizedLocation(center.first, center.second, LocationPrecision.CITY_CENTER)
        }

        // 第二层：城市级用途一律城市中心
        when (purpose) {
            LocationPurpose.WEATHER,
            LocationPurpose.TRANSIT_SEARCH,
            LocationPurpose.STOP_DETAIL -> return SanitizedLocation(center.first, center.second, LocationPrecision.CITY_CENTER)
            LocationPurpose.NEARBY_QUERY,
            LocationPurpose.LOCATION_LABEL,
            LocationPurpose.CITY_RESOLVE -> Unit
        }

        // 第三层：位置类用途按用户档位收敛
        return when (state.policy) {
            NearbyLocationPolicy.PRECISE -> SanitizedLocation(wgsLat, wgsLng, LocationPrecision.EXACT)
            NearbyLocationPolicy.NEIGHBORHOOD -> {
                val (lat, lng) = NearbyLocationPolicy.snapToGrid(wgsLat, wgsLng)
                SanitizedLocation(lat, lng, LocationPrecision.FUZZED)
            }
            NearbyLocationPolicy.CITY_CENTER -> SanitizedLocation(center.first, center.second, LocationPrecision.CITY_CENTER)
        }
    }

    companion object {
        /** 兜底城市中心（上海市中心人民广场），只在调用方与 provider 都给不出中心点时使用 */
        val DEFAULT_CITY_CENTER: Pair<Double, Double> = 31.2304 to 121.4737
    }
}
