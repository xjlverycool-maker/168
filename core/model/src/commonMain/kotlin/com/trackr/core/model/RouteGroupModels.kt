package com.trackr.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 路线所属分类
 */
@Serializable
enum class GroupCategory(val displayName: String) {
    COMMUTE("上班通勤"),
    LEISURE("休闲出行"),
    CUSTOM("自定义"),
    TEMPORARY("地图临时方案")
}

/**
 * 收藏分组的颜色（issue #38）：首页「全部」里按颜色分辨收藏属于哪个分组。
 *
 * 两种：色板里的一个（[Preset]，具体色值由设计系统按深浅色给），或用户在选色面板里自己调的（[Custom]，0xRRGGBB，深浅色都用这一个）。
 * 存储里只存一个字符串 [key]：色板的名字（`BLUE`）或 `#RRGGBB`；读到不认识的按没设颜色处理，见 [fromKey]。
 */
sealed interface GroupColor {
    /** 存储用的字符串 */
    val key: String

    enum class Preset : GroupColor {
        RED, ORANGE, YELLOW, GREEN, TEAL, BLUE, PURPLE, PINK;

        override val key: String get() = name
    }

    /** 自定义颜色，[rgb] = 0xRRGGBB（不带透明度） */
    data class Custom(val rgb: Int) : GroupColor {
        init {
            require(rgb in 0..0xFFFFFF) { "rgb 必须是 0xRRGGBB：$rgb" }
        }

        override val key: String get() = "#" + rgb.toString(16).padStart(6, '0').uppercase()
    }

    companion object {
        /** 色板名字或 `#RRGGBB` -> 颜色；null、空、认不出的都给 null */
        fun fromKey(key: String?): GroupColor? {
            if (key.isNullOrBlank()) return null
            Preset.entries.firstOrNull { it.name == key }?.let { return it }
            val hex = key.removePrefix("#")
            if (!key.startsWith("#") || hex.length != 6 || !hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
            return Custom(hex.toInt(16))
        }
    }
}

/**
 * 收藏中心自定义分组实体
 *
 * @param colorKey 分组颜色存的字符串（[GroupColor.key]），null = 不设颜色（老分组、新建的分组默认都是 null）。
 *   JSON 里叫 `color`；存字符串而不是对象，认不出的值（以后加的颜色）读进来也不会让整份分组解析失败。用 [color] 读。
 */
@Serializable
data class FavoriteGroup(
    val id: String,
    val name: String,
    val sortOrder: Int = 0,
    val isDefault: Boolean = false,
    @SerialName("color") val colorKey: String? = null
) {
    constructor(
        id: String,
        name: String,
        sortOrder: Int = 0,
        isDefault: Boolean = false,
        color: GroupColor?
    ) : this(id, name, sortOrder, isDefault, color?.key)

    /** 分组颜色；没设或存的值认不出时为 null */
    val color: GroupColor? get() = GroupColor.fromKey(colorKey)

    fun withColor(color: GroupColor?): FavoriteGroup = copy(colorKey = color?.key)
}

/**
 * 算路结果中的地铁线路判定。
 *
 * 高德公交算路把地铁段也放在 `bus.buslines[]` 里，`id` 是纯数字合成 ID（如 `610100020622`），
 * 规则数据源的 H5 公交详情接口不接受这类 ID（返回 `status=0002`）；
 * 地铁线路由独立地铁线网承载，不能送进公交实时详情链路。
 *
 * 判定以线路名为准：含「地铁」或为纯数字 + 「号线」（如「6号线」「15号线」）。
 */
fun isMetroLineName(lineName: String): Boolean {
    val core = lineName.trim()
    return core.contains("地铁") || METRO_LINE_NAME_REGEX.matches(core)
}

private val METRO_LINE_NAME_REGEX = Regex("""^\d+号(线)?$""")

/**
 * 单段行程中可乘坐的候选公交/地铁线路
 */
@Serializable
data class CandidateLine(
    val cityId: String,
    val cityName: String = "",
    val lineId: String,
    val lineName: String,
    val source: DataSourceType = DataSourceType.CUSTOM,
    val direction: Int = 0,
    val fromStopOrder: Int = 1,
    val toStopOrder: Int = 1,
    val startStopName: String = "",
    val endStopName: String = "",
    val cityCode: String? = null,
    /** 地铁段（由算路 `lineType`/`type` 或线路名识别）；不参与 H5 公交实时详情对齐 */
    val isMetro: Boolean = false,
    /** 算路明文给的真实公交线路标识（地铁段为空） */
    val realLineId: String = "",
    /** 算路明文给的线路识别色（"R,G,B"） */
    val lineColor: String = "",
    /** 线路全程首站 / 末站（与本次乘车的上/下车站不同） */
    val startStation: String = "",
    val endStation: String = "",
    /** 线路首班 / 末班（"HHmm"） */
    val firstTime: String = "",
    val lastTime: String = "",
    /** 本段乘车时长（秒）与里程（米） */
    val rideDurationSeconds: Int = 0,
    val rideDistanceMeters: Int = 0,
    /** 本段经过站点（含上/下车站），直接来自算路明文 `via_stops` */
    val viaStops: List<TransitViaStop> = emptyList()
)

/**
 * 候选线路实时状态信息（一程里勾上的几条线一起等时的卡片胶囊与详情）
 */
@Serializable
data class CandidateLineRealtimeInfo(
    val lineId: String,
    val lineName: String,
    val etaText: String = "",          // e.g. "1 站 · 约 2 分钟"
    val shortChipEta: String = "",     // e.g. "1站" or "等待发车"
    val stopsAway: Int = Int.MAX_VALUE,
    val estimatedMinutes: Int = Int.MAX_VALUE,
    val directionText: String = "",    // e.g. "恒丰工业城方向"
    val vehiclePlate: String = "",     // e.g. "粤B·58921"
    val rideStopsCount: Int = 0,
    val isFastest: Boolean = false
)

/**
 * 地理坐标点（GCJ-02 火星坐标系，与高德地图渲染一致）
 */
@Serializable
data class GeoPoint(
    val lat: Double,
    val lng: Double
)

/** 算路结果中某一段的途经站点（GCJ-02 坐标，高德 `via_stops`）。 */
@Serializable
data class TransitViaStop(
    val name: String,
    val lng: Double = 0.0,
    val lat: Double = 0.0
)

/**
 * 串联行程中的单程段（例如：第一程、换乘第二程）
 *
 * @param ridePath 主线路（第一条候选线路）的实际乘车行驶轨迹点序列（GCJ-02）
 * @param walkPathBefore 上车前（上一段下车点/起点 POI -> 本段上车站）的步行轨迹点序列（GCJ-02）
 * @param viaStops 本段经过的全部站点（含上车与下车），算路未返回途经站时至少保留起终点
 */
@Serializable
data class TransitLeg(
    val legIndex: Int,
    val fromStopName: String,
    val fromStopId: String = "",
    val toStopName: String,
    val toStopId: String = "",
    val fromStopLat: Double = 0.0,
    val fromStopLng: Double = 0.0,
    val toStopLat: Double = 0.0,
    val toStopLng: Double = 0.0,
    val candidateLines: List<CandidateLine> = emptyList(),
    val walkingDistanceMeters: Int = 0,
    val ridePath: List<GeoPoint> = emptyList(),
    val walkPathBefore: List<GeoPoint> = emptyList(),
    val viaStops: List<TransitViaStop> = emptyList()
) {
    val primaryLine: CandidateLine?
        get() = candidateLines.firstOrNull()
}

/**
 * 路线（包含多段换乘行程）
 */
@Serializable
data class TransitGroup(
    val id: String,
    val name: String,
    val category: GroupCategory = GroupCategory.CUSTOM,
    val legs: List<TransitLeg> = emptyList(),
    val isTemporary: Boolean = false,
    val sortOrder: Int = 0,
    val customGroupId: String? = null,
    val createdAt: Long = defaultNowMillis(),
    val updatedAt: Long = defaultNowMillis()
) {
    val totalLegs: Int
        get() = legs.size

    val originStopName: String
        get() = legs.firstOrNull()?.fromStopName.orEmpty()

    val destinationStopName: String
        get() = legs.lastOrNull()?.toStopName.orEmpty()
}

/**
 * 整条路线跨站换乘的追踪会话状态
 */
@Serializable
data class GroupTrackingSessionState(
    val groupId: String = "",
    val groupName: String = "",
    val activeLegIndex: Int = 0,
    val totalLegs: Int = 0,
    val currentLeg: TransitLeg? = null,
    val trackingSessionState: TrackingSessionState? = null,
    val isCompleted: Boolean = false,
    val transferPromptMessage: String? = null
)
