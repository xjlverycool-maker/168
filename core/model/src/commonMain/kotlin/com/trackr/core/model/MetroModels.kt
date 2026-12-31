package com.trackr.core.model

/**
 * 地铁线网数据（高德地铁静态线网数据，按原字段精简）。
 * 坐标 [MetroPoint] 是线网图上的示意坐标，仅用于绘制/点击；真实经纬度见站点上的 lat/lng。
 */
data class MetroCity(
    val cityCode: String,
    val cityName: String,
    val adcode: String,
    val spell: String = "",
    val iconUrl: String = "",
    /** 地铁页数据源 `MetroCitys.json` 的 citycode（如 010、029）：用于兼容旧城市码入口与站点提示请求，不作为展示字段 */
    val legacyCityCode: String = ""
)

/** 地铁页数据源 `MetroCitys.json` 的一条城市记录：`citycode` 是电话区号式城市码，`adcode` 对齐高德城市表。 */
data class MetroLegacyCity(
    val cityCode: String,
    val cityName: String,
    val adcode: String,
    val iconUrl: String = ""
)

/** 地铁页数据源 `GetStationServlet?citycode=` 的单站提示：站名全称与 GCJ-02 真实坐标。 */
data class MetroStationHint(
    val fullName: String,
    val lng: Double,
    val lat: Double
)

data class MetroPoint(val x: Float, val y: Float)

data class MetroBounds(
    val minX: Float,
    val maxX: Float,
    val minY: Float,
    val maxY: Float
) {
    val width: Float get() = maxX - minX
    val height: Float get() = maxY - minY
    val isEmpty: Boolean get() = width <= 0f || height <= 0f
}

/** 某条线路上的一个站（同站换乘时多条线路各有一条，地图展示时会按站名合并）。 */
data class MetroStop(
    val name: String,
    val point: MetroPoint,
    val lng: Double,
    val lat: Double,
    val isTransfer: Boolean = false,
    /** 高德 `lg` 站名方位：0 上、1 右上、2 右、3 右下、4 下、5 左下、6 左、7 左上 */
    val labelDirection: Int = 4,
    /** 高德 `t != "2"`；`t=2` 的站不显示站名 */
    val showLabel: Boolean = true
)

data class MetroLine(
    val name: String,
    val fullName: String,
    val colorHex: String,
    val order: Int,
    val loop: Boolean = false,
    val stops: List<MetroStop>,
    /** 主走线（高德 `c`）的示意坐标；`f` 是分方向折线，不重复绘制 */
    val tracks: List<List<MetroPoint>> = emptyList(),
    /** 高德 `lp`：线路名色块在示意图上的锚点（可多个，空 = 不画线路名） */
    val labelPositions: List<MetroPoint> = emptyList()
) {
    /** 当前线路覆盖的范围（支线也算进去），选中线路时地图按它居中。 */
    val bounds: MetroBounds?
        get() {
            val points = tracks.flatten().ifEmpty { stops.map { it.point } }
            if (points.isEmpty()) return null
            return MetroBounds(
                minX = points.minOf { it.x },
                maxX = points.maxOf { it.x },
                minY = points.minOf { it.y },
                maxY = points.maxOf { it.y }
            )
        }
}

/** 按站名聚合后的换乘站：同站多线只显示一个点。 */
data class MetroStation(
    val name: String,
    val point: MetroPoint,
    val lng: Double,
    val lat: Double,
    val lines: List<String>,
    val colors: List<String>,
    val isTransfer: Boolean,
    /** 站名标注方位（该站高德 `lg`） */
    val labelDirection: Int = 4,
    val showLabel: Boolean = true,
    /** 地铁页数据源站点提示的站名全称（如「四惠东（地铁站）」）；无提示数据时为空 */
    val fullName: String = ""
)

data class MetroNetwork(
    val cityCode: String,
    val cityName: String,
    val lines: List<MetroLine>,
    val stations: List<MetroStation>,
    val bounds: MetroBounds
) {
    fun line(name: String?): MetroLine? = name?.let { n -> lines.firstOrNull { it.name == n } }
}

data class MetroRouteLeg(
    val lineName: String,
    val colorHex: String,
    val fromStation: String,
    val toStation: String,
    /** 乘坐的区间数（相邻两站算 1） */
    val stopCount: Int
)

data class MetroRoutePlan(
    val origin: String,
    val destination: String,
    val legs: List<MetroRouteLeg>,
    val transferCount: Int,
    val stopCount: Int
)

/**
 * 把当前公交城市对到地铁城市：先按城市名精确匹配（去掉「市」等后缀），
 * 再按城市码（高德 adcode 或地铁页数据源 citycode）匹配；对不上返回 null，由页面让用户手选。
 */
fun List<MetroCity>.findMetroCity(city: TransitCity?): MetroCity? {
    if (city == null || isEmpty()) return null
    val name = ProvinceCityCatalog.cleanCityName(city.cityName)
    firstOrNull { ProvinceCityCatalog.cleanCityName(it.cityName) == name }?.let { return it }
    val code = city.cityCode?.trim().orEmpty()
    if (code.isNotEmpty()) {
        findByCityCode(code)?.let { return it }
    }
    val adcode = code.takeIf { it.length >= 4 }?.take(4)
    if (adcode != null) firstOrNull { it.adcode == adcode }?.let { return it }
    return null
}

/** 地铁页缺省城市码（默认北京 010）。 */
const val METRO_DEFAULT_LEGACY_CITY_CODE = "010"

/** 地铁页缺省高德城市码（北京 1100）。 */
const val METRO_DEFAULT_ADCODE = "1100"

/**
 * 地铁页脚本的城市码清洗：空值回落 010、去掉 `_`、长度大于 4 且以 `00` 结尾时去掉末两位。
 */
fun normalizeMetroCityCode(raw: String?): String {
    var code = raw?.trim().orEmpty().replace("_", "")
    if (code.isEmpty()) code = METRO_DEFAULT_LEGACY_CITY_CODE
    if (code.length > 4 && code.endsWith("00")) code = code.dropLast(2)
    return code
}

/** 地铁页脚本的 `getadcode` 特例：02901 归到 029、057703 归到 0577。 */
fun aliasMetroCityCode(code: String): String = when (code) {
    "02901" -> "029"
    "057703" -> "0577"
    else -> code
}

/** 按高德 adcode / 地铁页数据源 citycode（含清洗与特例）查找地铁城市，城市列表或外部入口统一走这里。 */
fun List<MetroCity>.findByCityCode(raw: String?): MetroCity? {
    val code = raw?.trim().orEmpty()
    if (code.isEmpty()) return null
    firstOrNull { it.cityCode == code || it.adcode == code }?.let { return it }
    val normalized = normalizeMetroCityCode(code)
    val aliased = aliasMetroCityCode(normalized)
    return firstOrNull { city ->
        city.cityCode == normalized || city.adcode == normalized ||
            city.cityCode == aliased || city.adcode == aliased ||
            (city.legacyCityCode.isNotEmpty() &&
                (city.legacyCityCode == code || city.legacyCityCode == normalized || city.legacyCityCode == aliased))
    }
}

/**
 * 合并地铁页数据源 `MetroCitys.json`：按 adcode 把 `citycode` 挂到高德城市上（同 adcode 的区级条目取与城市名一致或第一条）。
 */
fun List<MetroCity>.attachLegacyCityCodes(legacy: List<MetroLegacyCity>): List<MetroCity> {
    if (legacy.isEmpty()) return this
    val byAdcode = legacy.groupBy { it.adcode.trim() }
    return map { city ->
        val candidates = byAdcode[city.adcode.trim()].orEmpty()
        val matched = candidates.firstOrNull {
            ProvinceCityCatalog.cleanCityName(it.cityName) == ProvinceCityCatalog.cleanCityName(city.cityName)
        } ?: candidates.firstOrNull()
        if (matched == null || matched.cityCode.isBlank()) city
        else city.copy(legacyCityCode = matched.cityCode.trim())
    }
}

/**
 * 合并 `GetStationServlet` 站点提示：以真实坐标覆盖高德 `sl` 坐标（两个经纬度都有效时），并补全站名 `fullName`。
 */
fun MetroNetwork.withStationHints(hints: Map<String, MetroStationHint>): MetroNetwork {
    if (hints.isEmpty()) return this
    fun resolved(lng: Double, lat: Double, name: String): Pair<Double, Double> {
        val hint = hints[name] ?: return lng to lat
        val valid = hint.lng.isFinite() && hint.lat.isFinite() && (hint.lng != 0.0 || hint.lat != 0.0)
        return if (valid) hint.lng to hint.lat else lng to lat
    }
    return copy(
        lines = lines.map { line ->
            line.copy(
                stops = line.stops.map { stop ->
                    val (lng, lat) = resolved(stop.lng, stop.lat, stop.name)
                    if (lng != stop.lng || lat != stop.lat) stop.copy(lng = lng, lat = lat) else stop
                }
            )
        },
        stations = stations.map { station ->
            val (lng, lat) = resolved(station.lng, station.lat, station.name)
            val fullName = hints[station.name]?.fullName?.takeIf { it.isNotBlank() } ?: station.fullName
            station.copy(lng = lng, lat = lat, fullName = fullName)
        }
    )
}

/** 算路线路名可能是「地铁2号线」「2号线」「8号线」，对齐到线网数据的线路名。 */
fun normalizeMetroLineName(raw: String): String {
    val name = raw.trim().removePrefix("地铁").replace("（", "(").replace("）", ")")
    return when (name) {
        "8号线", "8号环线" -> "8号(环)线"
        else -> name
    }
}

/** `"R,G,B"` 格式合法性校验（三项均为 0..255）；不含任何色值常量。 */
fun isValidMetroRgb(raw: String): Boolean {
    val parts = raw.trim().split(",")
    if (parts.size != 3) return false
    return parts.all { part -> part.trim().toIntOrNull()?.let { it in 0..255 } == true }
}
