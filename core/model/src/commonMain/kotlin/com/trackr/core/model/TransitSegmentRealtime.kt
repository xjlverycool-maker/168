package com.trackr.core.model

/** 线路 × 上车站的批量实时查询键：`lineId|stationId` */
fun lineStationKey(lineId: String, stationId: String): String = "$lineId|$stationId"

/**
 * 方案详情页批量实时到站查询的入参（一个线路 + 一个上车站，对应官方 `lineStn` 的一对）。
 *
 * 仅携带城市 / 线路 / 站点标识，**不含设备 GPS 坐标**。
 */
data class LineStationPair(
    val cityId: String,
    val cityName: String = "",
    val cityCode: String? = null,
    val lineId: String,
    val stationId: String = "",
    val lineName: String = "",
    val stationName: String = "",
    val source: DataSourceType = DataSourceType.CUSTOM,
    val direction: Int = 0,
    val targetOrder: Int? = null
) {
    /** 去重与结果映射键（对应 `lineStn` 的 `线路ID,站点ID`） */
    val key: String get() = lineStationKey(lineId, stationId)
}

/** 一段公交/地铁乘车段的实时到站状态类型 */
enum class TransitArrivalState {
    /** 即将到站（已到站 / ≤1 站 / ≤3 分钟） */
    Approaching,

    /** 在途：还有若干站 / 分钟 */
    OnTheWay,

    /** 在线但暂无车辆（含末班已过 / 等待发车 / 暂停运营 / 未开通实时） */
    NoVehicle,

    /** 单路查询失败或离线未知 */
    Offline
}

/**
 * 换乘方案中一个公交乘车段（线路 × 上车站）的实时到站状态，供方案详情页徽章展示。
 */
data class TransitSegmentRealtime(
    val lineId: String,
    val lineName: String = "",
    val stationId: String = "",
    val stationName: String = "",
    val state: TransitArrivalState,
    /** 用于 UI 展示的完整文案：即将到站 / X 站 · 约 Y 分钟 / 暂无车辆 / 离线未知 */
    val text: String = "",
    /** 紧凑徽章文案：即将到站 / X站 / 等待发车 / 离线 */
    val shortText: String = "",
    val stopsAway: Int = Int.MAX_VALUE,
    val etaMinutes: Int = Int.MAX_VALUE,
    val directionText: String = "",
    val vehiclePlate: String = "",
    val rideStopsCount: Int = 0
) {
    val hasVehicle: Boolean
        get() = state == TransitArrivalState.Approaching || state == TransitArrivalState.OnTheWay

    val isOffline: Boolean
        get() = state == TransitArrivalState.Offline

    companion object {
        /** 单路失败 / 离线未知 */
        fun offline(
            lineId: String,
            lineName: String = "",
            stationId: String = "",
            stationName: String = ""
        ): TransitSegmentRealtime = TransitSegmentRealtime(
            lineId = lineId,
            lineName = lineName,
            stationId = stationId,
            stationName = stationName,
            state = TransitArrivalState.Offline,
            text = "离线未知",
            shortText = "离线"
        )
    }
}
