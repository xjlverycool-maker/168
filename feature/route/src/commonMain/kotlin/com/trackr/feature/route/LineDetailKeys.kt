package com.trackr.feature.route

import com.trackr.core.model.CandidateLine
import com.trackr.core.navigation.ScreenKey
import com.trackr.ui.screens.favoritesgroup.boardStopOrderForDetail

/**
 * 从路线规划 / 路线详情的一条候选线路跳线路详情：
 * - 地铁段 → [ScreenKey.MetroSegment] 专属页面，直接展示算路明文给出的线路色、首末站、首末班与逐站；
 * - 公交段 → [ScreenKey.LineDetail] 实时公交页面，按上/下车站名判方向。
 *
 * 高德方案没对齐到实时源时站序是占位的（上车站 = 1），只带站序会落到首站、方向也可能反；
 * 线路页按站名找候车站并判方向。
 */
fun CandidateLine.toRouteLineKey(): ScreenKey {
    if (isMetro) {
        return ScreenKey.MetroSegment(
            cityId = cityId,
            lineName = lineName,
            boardStopName = startStopName,
            alightStopName = endStopName,
            viaStopNames = viaStops.map { it.name },
            lineColor = lineColor,
            startStation = startStation,
            endStation = endStation,
            firstTime = firstTime,
            lastTime = lastTime,
            rideDurationSeconds = rideDurationSeconds,
            rideDistanceMeters = rideDistanceMeters
        )
    }
    return ScreenKey.LineDetail(
        cityId = cityId,
        lineId = lineId,
        targetOrder = boardStopOrderForDetail(),
        stopId = "",
        source = source,
        lineName = lineName,
        boardStopName = startStopName,
        alightStopName = endStopName
    )
}
