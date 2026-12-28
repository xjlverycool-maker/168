package com.trackr.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 城市数据自动更新中心的数据模型（纯 Kotlin，三端共用）。
 *
 * 数据分层：
 * - 随包基线：由 [CityBaseline] 从项目内置标准城市表生成，永远只读，不落盘、不修改；
 * - 远端快照：每次远端拉取成功且内容变化时写入 App 私有目录的独立版本文件，元数据记在 Room；
 * - 当前生效数据：[CityRepository] 按持久化的版本选择对外提供的城市列表。
 *
 * 安全：本文件的任何模型都不保存令牌、签名或 Cookie；远端数据源描述只保留模式与脱敏后的主机/规则名。
 */

/** 内置基线版本固定 id（不是快照，不存在文件） */
const val CITY_DATA_BASELINE_VERSION_ID = "baseline"

/** 城市数据自动更新的默认值与上限 */
object CityUpdateDefaults {
    /** 最小同步间隔（Android WorkManager 周期任务的下限，iOS 同样遵守） */
    const val MIN_INTERVAL_MINUTES = 15
    const val DEFAULT_INTERVAL_MINUTES = 60
    const val MAX_INTERVAL_MINUTES = 7 * 24 * 60

    /** 可选快捷间隔；除此之外允许自定义（>= [MIN_INTERVAL_MINUTES]） */
    val INTERVAL_PRESETS: List<Int> = listOf(30, 60, 180, 360)

    /** 只保留最近 N 份快照（当前生效版本与基线永不删除） */
    const val MAX_RETAINED_SNAPSHOTS = 5

    /** 拉取记录最多保留条数 */
    const val MAX_RETAINED_ATTEMPTS = 100

    /** 单次远端响应体上限 1 MiB（城市列表远小于这个数） */
    const val MAX_RESPONSE_BYTES = 1_048_576

    /** 单次远端请求超时（与共享 HttpClient 的读超时配合，外层再兜一层总超时） */
    const val REQUEST_TIMEOUT_MILLIS = 15_000L

    /** 一次快照最多收录的城市数 */
    const val MAX_CITIES = 5_000
}

/**
 * 一条城市目录记录：业务使用的 [TransitCity] + 可选的市中心坐标。
 *
 * 坐标在现有 Trackr 数据源协议 v1 的 `/v1/cities` 里是可选的；有就必须成对且落在合法范围。
 * 内置基线从 [ProvinceCityCatalog] 补市中心坐标（找不到则留空）。
 */
@Serializable
data class CityDataEntry(
    val cityId: String,
    val cityName: String,
    val pinyin: String = "",
    val supportSubway: Boolean = false,
    val isHot: Boolean = false,
    val cityCode: String? = null,
    val province: String = "",
    val parentCity: String? = null,
    val logoUrl: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null
) {
    fun toTransitCity(): TransitCity = TransitCity(
        cityId = cityId,
        cityName = cityName,
        pinyin = pinyin,
        supportSubway = supportSubway,
        isHot = isHot,
        cityCode = cityCode,
        province = province,
        parentCity = parentCity,
        logoUrl = logoUrl
    )

    companion object {
        fun from(
            city: TransitCity,
            latitude: Double? = null,
            longitude: Double? = null
        ): CityDataEntry = CityDataEntry(
            cityId = city.cityId,
            cityName = city.cityName,
            pinyin = city.pinyin,
            supportSubway = city.supportSubway,
            isHot = city.isHot,
            cityCode = city.cityCode,
            province = city.province,
            parentCity = city.parentCity,
            logoUrl = city.logoUrl,
            latitude = latitude,
            longitude = longitude
        )
    }
}

/** 快照文件内容（JSON 根对象，便于以后扩展格式） */
@Serializable
data class CityDataSnapshotFile(
    val formatVersion: Int = 1,
    val entries: List<CityDataEntry> = emptyList()
)

/** 快照文件编解码；字段顺序固定，同一份城市列表得到完全一致的 JSON 与校验和 */
object CityDataSnapshotCodec {
    const val FORMAT_VERSION = 1

    val json: Json = Json {
        encodeDefaults = true
        explicitNulls = false
        ignoreUnknownKeys = true
    }

    fun encode(entries: List<CityDataEntry>): String =
        json.encodeToString(CityDataSnapshotFile.serializer(), CityDataSnapshotFile(entries = entries))

    /** 解析失败抛 [IllegalArgumentException]（由调用方折叠成可读错误） */
    fun decode(text: String): List<CityDataEntry> {
        val file = try {
            json.decodeFromString(CityDataSnapshotFile.serializer(), normalizeLegacyCityCodeJson(text))
        } catch (e: Exception) {
            throw IllegalArgumentException("快照文件不是合法的城市数据 JSON：${e.message}")
        }
        require(file.formatVersion == FORMAT_VERSION) { "不支持的快照格式版本：${file.formatVersion}" }
        return file.entries
    }
}

/** 已拉取快照的元数据（存在 Room `city_snapshot` 表；文件本体在 App 私有目录） */
@Serializable
data class CityDataSnapshotMeta(
    val versionId: String,
    val fileName: String,
    val createdAtMillis: Long,
    val cityCount: Int,
    val sizeBytes: Long,
    val sha256: String,
    val sourceLabel: String = ""
) {
    /** 校验和短码（界面展示用，完整值仍保留） */
    val shortChecksum: String get() = sha256.take(8)
}

/** 当前生效版本描述 */
data class CityDataVersionInfo(
    val id: String = CITY_DATA_BASELINE_VERSION_ID,
    val isBaseline: Boolean = true,
    val label: String = "内置基线",
    val snapshot: CityDataSnapshotMeta? = null
)

/** 远端城市数据源描述（界面展示；绝不包含令牌 / 签名 / Cookie / 完整敏感 URL） */
@Serializable
data class CityDataSourceInfo(
    val configured: Boolean = false,
    val title: String = "未配置",
    val detail: String = "",
    val baselineLabel: String = "内置基线（随包）"
)

/** 触发同步的方式 */
@Serializable
enum class CitySyncTrigger(val displayName: String) {
    MANUAL("手动同步"),
    SCHEDULED("定时同步"),
    FOREGROUND_CATCHUP("前台补齐")
}

/** 一次同步尝试的结果 */
@Serializable
enum class CitySyncResult(val displayName: String) {
    SUCCESS("成功"),
    FAILED("失败"),
    UNCHANGED("未变化")
}

/** 一次同步尝试的持久化记录（Room `city_sync_attempt` 表） */
@Serializable
data class CitySyncAttempt(
    val id: Long = 0,
    val startedAtMillis: Long,
    val finishedAtMillis: Long = startedAtMillis,
    val trigger: CitySyncTrigger = CitySyncTrigger.MANUAL,
    val result: CitySyncResult = CitySyncResult.FAILED,
    val cityCount: Int = 0,
    val createdSnapshot: Boolean = false,
    val elapsedMillis: Long = 0L,
    val errorMessage: String? = null,
    val versionId: String? = null,
    val fileName: String? = null
)

/** 城市数据自动更新设置（DataStore Preferences 持久化） */
data class CityUpdateSettings(
    val autoSyncEnabled: Boolean = false,
    val intervalMinutes: Int = CityUpdateDefaults.DEFAULT_INTERVAL_MINUTES,
    val activeVersionId: String = CITY_DATA_BASELINE_VERSION_ID,
    val manualSelection: Boolean = false,
    val lastAttemptAtMillis: Long = 0L,
    val lastSuccessAtMillis: Long = 0L,
    val nextScheduledAtMillis: Long = 0L,
    val pendingVersionId: String? = null
) {
    /** 有比当前生效版本更新的快照（手动选择后不被静默覆盖，只提示） */
    val hasNewerSnapshot: Boolean get() = !pendingVersionId.isNullOrBlank()
}

/**
 * 远端城市列表校验：非空、`cityId` 唯一、名称 / 拼音 / 省份合法、坐标（若有）成对且在范围内。
 * 不通过时整个版本被拒绝，调用方保留当前生效数据与旧快照。
 */
object CityCatalogValidator {
    private val PINYIN_REGEX = Regex("^[A-Za-zÜü' ]+$")
    private val ADCODE_REGEX = Regex("^\\d{6}$")

    /** 校验并返回去除首尾空白后的新列表；失败时 [Result.exceptionOrNull] 是带具体位置的中文原因 */
    fun validate(entries: List<CityDataEntry>): Result<List<CityDataEntry>> {
        if (entries.isEmpty()) return Result.failure(IllegalArgumentException("城市列表为空"))
        if (entries.size > CityUpdateDefaults.MAX_CITIES) {
            return Result.failure(IllegalArgumentException("城市数量 ${entries.size} 超过上限 ${CityUpdateDefaults.MAX_CITIES}"))
        }
        val seenIds = HashSet<String>(entries.size * 2)
        val normalized = ArrayList<CityDataEntry>(entries.size)
        entries.forEachIndexed { index, raw ->
            val position = "第 ${index + 1} 条"
            val cityId = raw.cityId.trim()
            if (cityId.isEmpty()) return Result.failure(IllegalArgumentException("$position：cityId 为空"))
            if (cityId.length > 80 || cityId.any { it.isISOControl() || it.isWhitespace() }) {
                return Result.failure(IllegalArgumentException("$position：cityId 含非法字符或过长"))
            }
            if (!seenIds.add(cityId)) return Result.failure(IllegalArgumentException("$position：cityId 重复（$cityId）"))

            val cityName = raw.cityName.trim()
            if (cityName.isEmpty()) return Result.failure(IllegalArgumentException("$position：城市名称为空"))
            if (cityName.length > 40 || cityName.any { it.isISOControl() }) {
                return Result.failure(IllegalArgumentException("$position：城市名称不合法"))
            }

            // 现有 Trackr 协议 v1 的 pinyin 可省略（如只回 6 位 adcode 的简写）；
            // 给了就必须是合法拼音串，避免把任意文本写进搜索索引。
            val pinyin = raw.pinyin.trim()
            if (pinyin.isNotEmpty() && (pinyin.length > 80 || !PINYIN_REGEX.matches(pinyin))) {
                return Result.failure(IllegalArgumentException("$position：拼音不合法（$pinyin）"))
            }

            val province = raw.province.trim()
            if (province.isEmpty()) return Result.failure(IllegalArgumentException("$position：省份为空（$cityName）"))
            if (province.length > 30 || province.any { it.isISOControl() }) {
                return Result.failure(IllegalArgumentException("$position：省份不合法（$province）"))
            }

            val adcode = raw.cityCode?.trim()?.takeIf { it.isNotEmpty() }
            if (adcode != null && !ADCODE_REGEX.matches(adcode)) {
                return Result.failure(IllegalArgumentException("$position：行政区划码不是 6 位数字（$adcode）"))
            }

            val parentCity = raw.parentCity?.trim()?.takeIf { it.isNotEmpty() }
            if (parentCity != null && (parentCity.length > 40 || parentCity.any { it.isISOControl() })) {
                return Result.failure(IllegalArgumentException("$position：上级城市不合法"))
            }

            val logoUrl = raw.logoUrl?.trim()?.takeIf { it.isNotEmpty() }
            if (logoUrl != null && (logoUrl.length > 500 || !logoUrl.startsWith("https://", ignoreCase = true) ||
                    logoUrl.any { it.isISOControl() || it.isWhitespace() })
            ) {
                return Result.failure(IllegalArgumentException("$position：城市图标地址必须是 HTTPS 地址"))
            }

            val latitude = raw.latitude
            val longitude = raw.longitude
            if (latitude != null || longitude != null) {
                if (latitude == null || longitude == null) {
                    return Result.failure(IllegalArgumentException("$position：经纬度必须同时提供"))
                }
                if (latitude.isNaN() || longitude.isNaN() || latitude.isInfinite() || longitude.isInfinite()) {
                    return Result.failure(IllegalArgumentException("$position：经纬度不是有效数字"))
                }
                if (latitude < -90.0 || latitude > 90.0) {
                    return Result.failure(IllegalArgumentException("$position：纬度超出范围（$latitude）"))
                }
                if (longitude < -180.0 || longitude > 180.0) {
                    return Result.failure(IllegalArgumentException("$position：经度超出范围（$longitude）"))
                }
                if (latitude == 0.0 && longitude == 0.0) {
                    return Result.failure(IllegalArgumentException("$position：经纬度不能同时为 0"))
                }
            }

            normalized += CityDataEntry(
                cityId = cityId,
                cityName = cityName,
                pinyin = pinyin,
                supportSubway = raw.supportSubway,
                isHot = raw.isHot,
                cityCode = adcode,
                province = province,
                parentCity = parentCity,
                logoUrl = logoUrl,
                latitude = latitude,
                longitude = longitude
            )
        }
        return Result.success(normalized)
    }
}

/**
 * 随包内置基线：永远只读，直接取自项目现有的 GB/T 2260 标准城市表（[StandardCityCatalog.fallbackCities]），
 * 市中心坐标从 [ProvinceCityCatalog] 补全（找不到则留空）。
 *
 * 它不写入快照目录、不写入 Room、不会因远端同步被修改，用来兜底以及作为「使用内置基线」的目标。
 */
object CityBaseline {
    val entries: List<CityDataEntry> by lazy {
        StandardCityCatalog.fallbackCities().map { city ->
            val center = ProvinceCityCatalog.findCityCenterCoordinates(city.cityName)
            val entry = CityDataEntry.from(city, center?.first, center?.second)
            // 兜底列表的 cityId 原为空，协议 v1 约定以 6 位国标 adcode 作为 cityId（与语议解析一致）
            if (entry.cityId.isBlank()) entry.copy(cityId = city.cityCode.orEmpty()) else entry
        }
    }

    val cities: List<TransitCity> by lazy { entries.map { it.toTransitCity() } }
}
