package com.trackr.core.datastore

import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.CoroutineScope
import okio.FileSystem
import okio.Path.Companion.toPath

/**
 * 三个 DataStore 文件（重构计划 §2.4）。Android 上都在 `files/datastore/` 下，备份规则按这里的文件名写：
 *
 * | 文件 | 内容 | 备份 |
 * | --- | --- | --- |
 * | `trackr_settings.preferences_pb` | 城市、数据源、乘车码、开关、迁移标记 | 参与 |
 * | `trackr_amap_keys.preferences_pb` | 高德 Key（Android 槽、Web 槽） | 排除 |
 * | `tracking_session.json` | 追踪会话（`TrackingRepository`） | 排除 |
 */
object TrackrDataStoreFiles {
    const val DIRECTORY = "datastore"
    const val SETTINGS = "trackr_settings.preferences_pb"
    const val AMAP_KEYS = "trackr_amap_keys.preferences_pb"
    const val TRACKING_SESSION = "tracking_session.json"

    /** 城市数据自动更新设置（自动开关、间隔、生效版本、最近同步时间等）；不含任何密钥，随备份走 */
    const val CITY_UPDATE = "trackr_city_update.preferences_pb"

    /** 位置隐私状态（首次第三方定位同意、定位模式、坐标精度档位）；不含坐标本身，随备份走 */
    const val LOCATION_PRIVACY = "trackr_location_privacy.preferences_pb"
}

/**
 * `trackr_location_privacy` 的键：位置隐私与出网坐标精度状态。
 * 不存任何经纬度、不存定位历史；撤回同意时只改这里的状态并清内存里的最近定位。
 */
object LocationPrivacyKeys {
    /** 第三方定位同意：`"granted"` / `"denied"`；没有 = 从未告知 */
    val CONSENT = stringPreferencesKey("third_party_location_consent")

    /** 用户同意时的告知版本 */
    val CONSENT_VERSION = intPreferencesKey("consent_version")

    /** 附近站点定位模式：`NearbyLocateMode` 的名字 */
    val MODE = stringPreferencesKey("nearby_locate_mode")

    /** 出网坐标精度档位：`NearbyLocationPolicy` 的名字 */
    val POLICY = stringPreferencesKey("nearby_location_policy")

    /** 行程追踪的独立明示告知（与附近站点定位模式无关）：`"granted"` / `"denied"` */
    val TRACKING_CONSENT = stringPreferencesKey("tracking_location_consent")
}

/** `trackr_city_update` 的键：城市数据自动更新中心的设置与状态（不含 Token / 签名 / Cookie） */
object CityUpdateKeys {
    val AUTO_SYNC_ENABLED = booleanPreferencesKey("auto_sync_enabled")
    val SYNC_INTERVAL_MINUTES = intPreferencesKey("sync_interval_minutes")

    /** 当前生效版本：`baseline` 或某个快照的 versionId */
    val ACTIVE_VERSION_ID = stringPreferencesKey("active_version_id")

    /** 用户是否手动选过版本（是则后续新快照不静默覆盖，只提示） */
    val MANUAL_SELECTION = booleanPreferencesKey("manual_selection")
    val LAST_ATTEMPT_AT_MILLIS = longPreferencesKey("last_attempt_at_millis")
    val LAST_SUCCESS_AT_MILLIS = longPreferencesKey("last_success_at_millis")
    val NEXT_SCHEDULED_AT_MILLIS = longPreferencesKey("next_scheduled_at_millis")

    /** 比当前生效版本更新、但尚未被采用的快照 id；null / 空 = 没有新版本提示 */
    val PENDING_VERSION_ID = stringPreferencesKey("pending_version_id")
}

/**
 * `trackr_settings` 的键。名字沿用旧 `trackr_prefs` 里的键名，排查时好对照。
 */
object SettingsKeys {
    val SELECTED_CITY_JSON = stringPreferencesKey("selected_city_json")
    val ENGINE_MODE = stringPreferencesKey("engine_mode")

    /** 用户自行接入的数据源配置（`CustomSourceConfig` 的 JSON）；没有 = 未接入 */
    val CUSTOM_SOURCE_JSON = stringPreferencesKey("custom_source_json")
    val PREFERRED_TRANSIT_CODE_PROVIDER = stringPreferencesKey("preferred_transit_code_provider")

    /** 首页右下角的「乘车码」悬浮按钮（用 NFC 刷卡的关掉，免得挡住列表）；没有 = 显示 */
    val SHOW_TRANSIT_CODE_BUTTON = booleanPreferencesKey("show_transit_code_button")
    val NEARBY_STOPS_COUNT = intPreferencesKey("nearby_stops_count")
    val LIVE_NOTIFICATION_ENABLED = booleanPreferencesKey("is_live_notification_enabled")

    /** 追踪通知锁屏显示全部内容（D3，第 13 步新加，旧存储没有这个键）；没有 = 开 */
    val SHOW_ON_LOCK_SCREEN = booleanPreferencesKey("show_on_lock_screen")

    /** 到站前提醒：车离上车站还有几站时提醒（第 25 步「我的」全局设置，1–3，旧存储没有这个键）；没有 = 2 */
    val ALERT_THRESHOLD_STOPS = intPreferencesKey("alert_threshold_stops")

    /**
     * 上车后自动结束追踪（issue #32）：定位判断用户已经坐上这班车，就直接结束本次追踪。
     * 只对「没有下车站」的追踪生效（单线路、站点页一起等）；没有 = 开。
     */
    val AUTO_STOP_AFTER_BOARDING = booleanPreferencesKey("auto_stop_after_boarding")

    /** 语音播报提醒（issue #52）：追踪提醒同时朗读出来；没有 = 关 */
    val VOICE_ALERTS = booleanPreferencesKey("voice_alerts")
    val SORT_LINES_BY_ARRIVAL = booleanPreferencesKey("sort_lines_by_arrival")

    /** 首页收藏栏仅显示当前城市的收藏（issue #61）；没有 = 关（显示全部城市） */
    val FAVORITES_CURRENT_CITY_ONLY = booleanPreferencesKey("favorites_current_city_only")

    /** 检查更新也收测试版（beta 通道）；没有 = 关 */
    val BETA_UPDATES = booleanPreferencesKey("beta_updates")

    /** 启动时 / 后台自动检查版本更新并提示；没有 = 开（手动「检查更新 / 发行说明」始终可用，不受此开关影响） */
    val AUTO_CHECK_UPDATE_ENABLED = booleanPreferencesKey("auto_check_update_enabled")

    /** 预测性返回手势（Android 14+ 侧滑实时预览上一级）；没有 = 开 */
    val PREDICTIVE_BACK_GESTURE = booleanPreferencesKey("predictive_back_gesture")

    /** 界面模式（`UiMode` 的名字，第 30 步新加，旧存储没有这个键）；没有或认不出 = 标准版 */
    val UI_MODE = stringPreferencesKey("ui_mode")

    /** 线路详情走向条样式（`RailMode` 的名字）；没有或认不出 = 横排 */
    val RAIL_MODE = stringPreferencesKey("rail_mode")

    /** 深浅色偏好（`ThemeMode` 的名字）；没有或认不出 = 跟随系统 */
    val THEME_MODE = stringPreferencesKey("theme_mode")
    val THEME_COLORS = stringPreferencesKey("theme_colors")

    /** 系统字体放大时的「试试长辈版」提示点过了（第 30 步新加）；没有 = 还没点过 */
    val FONT_SCALE_PROMPT_DISMISSED = booleanPreferencesKey("font_scale_prompt_dismissed")
    val FAVORITES_GROUP_MIGRATION_VERSION = intPreferencesKey("favorites_group_migration_version")

    /** 旧 SharedPreferences 的设置导入到第几代（见 LegacySettingsMigration）；没有 = 还没导入 */
    val LEGACY_IMPORT_GEN = intPreferencesKey("legacy_import_gen")

    /** 旧数据全部导入完成后记 1（计划 §2.4 的 legacyMigrated） */
    val LEGACY_MIGRATED = intPreferencesKey("legacy_migrated")

    /** 导入时解析失败的旧 key，格式 `<文件>/<key>`，原文在 `files/legacy_backup/` */
    val LEGACY_CORRUPT_KEYS = stringSetPreferencesKey("legacy_corrupt_keys")
}

/** `trackr_amap_keys` 的键，和旧 SharedPreferences `trackr_amap_keys` 同名 */
object AmapKeyKeys {
    val IOS = stringPreferencesKey("custom_amap_ios_key")
    val ANDROID = stringPreferencesKey("custom_amap_android_key")
    val WEB = stringPreferencesKey("custom_amap_web_key")
    val PRIVACY_CONSENT = booleanPreferencesKey("privacy_consent")

    /** 旧 Key 导入到第几代；没有 = 还没导入 */
    val LEGACY_IMPORT_GEN = intPreferencesKey("legacy_import_gen")
}

/** 各平台的系统文件系统（Android / iOS 都是 FileSystem.SYSTEM） */
expect fun systemFileSystem(): FileSystem

/**
 * 建一个 Preferences DataStore。
 *
 * 文件损坏时换成空内容继续（不崩）：迁移标记也在同一个文件里，跟着没了，下次读会重新从旧 SharedPreferences 导入。
 * 同一进程里同一个文件只能有一个实例（DataStore 自己会检查）；[scope] 取消后才能再建。
 */
fun createPreferencesDataStore(
    path: String,
    scope: CoroutineScope,
    migrations: List<DataMigration<Preferences>> = emptyList()
): DataStore<Preferences> = PreferenceDataStoreFactory.createWithPath(
    corruptionHandler = ReplaceFileCorruptionHandler {
        // 先删掉损坏文件再返回空内容：DataStore 会重读一次拿到默认值，后续写入直接新建文件。
        // Windows 主机上的 JVM 单测里 Build.VERSION.SDK_INT = 0，DataStore 退回 File.renameTo 覆盖已存在文件会失败。
        try {
            systemFileSystem().delete(path.toPath())
        } catch (_: Exception) {
            // 文件本来就不存在等：不影响返回默认值
        }
        emptyPreferences()
    },
    migrations = migrations,
    scope = scope,
    produceFile = { path.toPath() }
)

/** 建追踪会话的 DataStore（JSON 数组，没有会话时是空列表） */
fun createTrackingSessionDataStore(
    path: String,
    scope: CoroutineScope
): DataStore<List<com.trackr.core.model.TrackingSession>> = DataStoreFactory.create(
    storage = OkioStorage(
        fileSystem = systemFileSystem(),
        serializer = TrackingSessionSerializer,
        producePath = { path.toPath() }
    ),
    corruptionHandler = ReplaceFileCorruptionHandler { emptyList() },
    scope = scope
)
