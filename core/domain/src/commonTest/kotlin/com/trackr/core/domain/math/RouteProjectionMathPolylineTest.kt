package com.trackr.core.domain.math

import com.trackr.core.model.GeoPoint
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 折线逆向投影、前进子路径切片与协程插值帧流（commonTest，无平台依赖） */
class RouteProjectionMathPolylineTest {

    // U 形发卡弯：南臂（0→1）与北臂（2→3）平行且仅相距约 111m
    private val uTurn = listOf(
        GeoPoint(lat = 26.0800, lng = 119.3000),
        GeoPoint(lat = 26.0800, lng = 119.3050),
        GeoPoint(lat = 26.0810, lng = 119.3050),
        GeoPoint(lat = 26.0810, lng = 119.3000)
    )

    @Test
    fun projectPointToPolyline_uTurnHairpinPicksNearestArm() {
        // 点 A 贴近南臂（北偏约 20m）：应吸附到南臂而非相距约 91m 的北臂
        val south = RouteProjectionMath.projectPointToPolyline(
            GeoPoint(lat = 26.08018, lng = 119.3020),
            uTurn
        )
        assertTrue(south.nearestIndex in 0..1)
        assertEquals(26.0800, south.projectedPoint.lat, 1e-6)
        assertTrue(south.distanceMeters in 15.0..25.0)

        // 点 B 贴近北臂（南偏约 20m）：应吸附到北臂而非南臂
        val north = RouteProjectionMath.projectPointToPolyline(
            GeoPoint(lat = 26.08082, lng = 119.3020),
            uTurn
        )
        assertTrue(north.nearestIndex in 2..3)
        assertEquals(26.0810, north.projectedPoint.lat, 1e-6)
        assertTrue(north.distanceMeters in 15.0..25.0)
    }

    @Test
    fun projectPointToPolyline_clampsOutsideStartAndEnd() {
        val beforeStart = RouteProjectionMath.projectPointToPolyline(
            GeoPoint(lat = 26.0800, lng = 119.2980),
            uTurn
        )
        assertEquals(0, beforeStart.nearestIndex)
        assertEquals(GeoPoint(lat = 26.0800, lng = 119.3000), beforeStart.projectedPoint)
        assertTrue(beforeStart.distanceMeters in 190.0..210.0)

        val afterEnd = RouteProjectionMath.projectPointToPolyline(
            GeoPoint(lat = 26.0810, lng = 119.2980),
            uTurn
        )
        assertEquals(3, afterEnd.nearestIndex)
        assertEquals(GeoPoint(lat = 26.0810, lng = 119.3000), afterEnd.projectedPoint)
        assertTrue(afterEnd.distanceMeters in 190.0..210.0)
    }

    @Test
    fun projectPointToPolyline_snapsNodeAtMidpointThreshold() {
        val left = RouteProjectionMath.projectPointToPolyline(
            GeoPoint(lat = 26.0800, lng = 119.3024),
            uTurn
        )
        assertEquals(0, left.nearestIndex)

        val right = RouteProjectionMath.projectPointToPolyline(
            GeoPoint(lat = 26.0800, lng = 119.3026),
            uTurn
        )
        assertEquals(1, right.nearestIndex)
    }

    @Test
    fun projectPointToPolyline_handlesEmptySingleAndDegeneratePolyline() {
        val raw = GeoPoint(lat = 26.0800, lng = 119.3020)
        val empty = RouteProjectionMath.projectPointToPolyline(raw, emptyList())
        assertEquals(-1, empty.nearestIndex)
        assertEquals(raw, empty.projectedPoint)
        assertEquals(0.0, empty.distanceMeters, 0.0)

        val singlePoint = GeoPoint(lat = 26.0800, lng = 119.3000)
        val single = RouteProjectionMath.projectPointToPolyline(raw, listOf(singlePoint))
        assertEquals(0, single.nearestIndex)
        assertEquals(singlePoint, single.projectedPoint)
        assertEquals(0.0, single.distanceMeters, 0.0)

        val repeated = RouteProjectionMath.projectPointToPolyline(raw, listOf(singlePoint, singlePoint))
        assertEquals(0, repeated.nearestIndex)
        assertEquals(singlePoint, repeated.projectedPoint)
        assertTrue(repeated.distanceMeters > 0.0)
    }

    @Test
    fun extractMoveSubPath_returnsForwardSliceAndRejectsInvalidBounds() {
        assertEquals(
            uTurn.subList(1, 4),
            RouteProjectionMath.extractMoveSubPath(uTurn, fromIndex = 1, toIndex = 3)
        )
        // 单步前进也返回包含首尾两点的切片
        assertEquals(
            uTurn.subList(2, 4),
            RouteProjectionMath.extractMoveSubPath(uTurn, fromIndex = 2, toIndex = 3)
        )
        // 首次出现（无旧下标）、原地不动、反向移动、越界与空折线均不产生前进切片
        assertTrue(RouteProjectionMath.extractMoveSubPath(uTurn, fromIndex = null, toIndex = 2).isEmpty())
        assertTrue(RouteProjectionMath.extractMoveSubPath(uTurn, fromIndex = 2, toIndex = 2).isEmpty())
        assertTrue(RouteProjectionMath.extractMoveSubPath(uTurn, fromIndex = 3, toIndex = 1).isEmpty())
        assertTrue(RouteProjectionMath.extractMoveSubPath(uTurn, fromIndex = -1, toIndex = 2).isEmpty())
        assertTrue(RouteProjectionMath.extractMoveSubPath(uTurn, fromIndex = 1, toIndex = 9).isEmpty())
        assertTrue(RouteProjectionMath.extractMoveSubPath(emptyList(), fromIndex = 0, toIndex = 1).isEmpty())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun interpolateAlongPathFlow_emitsFramesOnVirtualClock() = runTest {
        val path = listOf(
            GeoPoint(lat = 26.0800, lng = 119.3000),
            GeoPoint(lat = 26.0800, lng = 119.3050),
            GeoPoint(lat = 26.0810, lng = 119.3050)
        )
        val frames = RouteProjectionMath.interpolateAlongPathFlow(
            path = path,
            durationMillis = 1000L,
            fps = 10
        ).toList()

        assertEquals(11, frames.size)
        assertEquals(path.first(), frames.first())
        assertEquals(path.last(), frames.last())
        // 半程帧（第 5 帧）恰好落在中间节点上
        assertEquals(path[1], frames[5])
        // 10 帧间隔 × 100ms，虚拟时间推进到 1000ms
        assertEquals(1000L, testScheduler.currentTime)
    }

    @Test
    fun interpolateAlongPathFlow_handlesEmptySinglePointAndNonPositiveFps() = runTest {
        assertTrue(
            RouteProjectionMath.interpolateAlongPathFlow(emptyList(), durationMillis = 500L, fps = 30).toList().isEmpty()
        )

        val point = GeoPoint(lat = 26.0800, lng = 119.3000)
        assertEquals(
            listOf(point),
            RouteProjectionMath.interpolateAlongPathFlow(listOf(point), durationMillis = 500L, fps = 30).toList()
        )

        // fps <= 0 按 1fps 兜底，首尾仍完整发射
        val twoPoints = listOf(point, GeoPoint(lat = 26.0800, lng = 119.3050))
        val frames = RouteProjectionMath.interpolateAlongPathFlow(twoPoints, durationMillis = 200L, fps = 0).toList()
        assertEquals(2, frames.size)
        assertEquals(twoPoints.first(), frames.first())
        assertEquals(twoPoints.last(), frames.last())
    }
}
