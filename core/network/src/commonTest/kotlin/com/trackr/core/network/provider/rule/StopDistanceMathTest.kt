package com.trackr.core.network.provider.rule

import com.trackr.core.model.BusStop
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** 真实站距口径与车辆段内进度推算回归（13 份 HAR 解包样本口径） */
class StopDistanceMathTest {

    private val sd = listOf(0.0, 447.08, 402.42, 385.15, 419.43)

    @Test
    fun `normalize 接受首项 0 且长度等于站点数的数组`() {
        assertEquals(sd, StopDistanceMath.normalize(sd, 5))
    }

    @Test
    fun `normalize 给长度少一段的纯站间数组前置 0`() {
        assertEquals(
            listOf(0.0, 447.08, 402.42),
            StopDistanceMath.normalize(listOf(447.08, 402.42), 3)
        )
    }

    @Test
    fun `normalize 长度不对齐或含非法值时返回空`() {
        assertEquals(emptyList(), StopDistanceMath.normalize(sd, 4))
        assertEquals(emptyList(), StopDistanceMath.normalize(listOf(1.0, -2.0, 3.0), 3))
        assertEquals(emptyList(), StopDistanceMath.normalize(listOf(0.0, 1.0, Double.NaN), 3))
        assertEquals(emptyList(), StopDistanceMath.normalize(listOf(1.0, 2.0, 3.0), 3))
    }

    @Test
    fun `order 等于 targetOrder 时 distanceToTgt 是到下一站的剩余距离`() {
        // 车在 1->2 段，距第 2 站 315.6m，段长 447.08m
        val progress = StopDistanceMath.progress(
            stopDistances = sd,
            order = 2,
            targetOrder = 2,
            distanceToTargetMeters = 316
        )
        assertEquals(0.293f, progress ?: -1f, 0.002f)
    }

    @Test
    fun `order 小于 targetOrder 时先扣除静态站间和`() {
        // 车在 1->2 段，距第 4 站 = 402.42 + 385.15 + 316 = 1103.57m
        val distance = (402.42 + 385.15 + 316).toInt()
        val progress = StopDistanceMath.progress(
            stopDistances = sd,
            order = 2,
            targetOrder = 4,
            distanceToTargetMeters = distance
        )
        assertEquals(0.293f, progress ?: -1f, 0.002f)
    }

    @Test
    fun `缺段距或越界时回退 null`() {
        assertNull(StopDistanceMath.progress(sd, 2, 2, null))
        assertNull(StopDistanceMath.progress(sd, 0, 2, 100))
        assertNull(StopDistanceMath.progress(sd, 2, 9, 100))
        assertNull(StopDistanceMath.progress(sd, 2, 2, -10))
        assertNull(StopDistanceMath.progress(sd, 2, 2, 900))
        assertNull(StopDistanceMath.progress(listOf(0.0, 0.0, 100.0), 2, 2, 50))
    }

    @Test
    fun `已停靠在接近站时剩余距离为负按进度 1 处理`() {
        // order=2, targetOrder=4 的静态和 = 402.42 + 385.15 = 787.57m；
        // distanceToTgt 整米取整为 787m 时剩余 -0.57m，车辆实际已停靠在第 2 站
        assertEquals(1.0f, StopDistanceMath.progress(sd, 2, 4, 787) ?: -1f, 0.0001f)
    }

    @Test
    fun `fromCoordinates 按站序计算相邻站地理距离`() {
        // 赤道经度 0.01° ≈ 1113.19m；故意打乱列表顺序，应按 order 排序
        val stops = listOf(
            BusStop(stopId = "s2", name = "乙", order = 2, wgsLat = 0.0, wgsLng = 0.01001),
            BusStop(stopId = "s1", name = "甲", order = 1, wgsLat = 0.0, wgsLng = 0.00001),
            BusStop(stopId = "s3", name = "丙", order = 3, wgsLat = 0.0, wgsLng = 0.01002)
        )
        val result = StopDistanceMath.fromCoordinates(stops)
        assertEquals(3, result.size)
        assertEquals(0.0, result[0])
        assertEquals(1113.19, result[1], 2.0)
        assertEquals(1.11, result[2], 0.5)
    }

    @Test
    fun `fromCoordinates 缺坐标或少于两站时返回空`() {
        assertEquals(emptyList(), StopDistanceMath.fromCoordinates(emptyList()))
        assertEquals(
            emptyList(),
            StopDistanceMath.fromCoordinates(listOf(BusStop(stopId = "s1", name = "甲", order = 1)))
        )
        assertEquals(
            emptyList(),
            StopDistanceMath.fromCoordinates(
                listOf(
                    BusStop(stopId = "s1", name = "甲", order = 1, wgsLat = 34.2, wgsLng = 108.9),
                    BusStop(stopId = "s2", name = "乙", order = 2)
                )
            )
        )
    }

    @Test
    fun `方向隔离 站距档案只采信同方向调用`() {
        val stops = (1..5).map { BusStop(stopId = "s$it", name = "站$it", order = it) }
        val profile = DirectionDistanceProfile.resolveReal("DIR-A", stops, sd)!!
        assertEquals("DIR-A", profile.directionId)
        assertEquals(sd, profile.stopDistances)
        assertEquals(0.293f, profile.progressFor("DIR-A", 2, 2, 316) ?: -1f, 0.002f)
        assertEquals(0.293f, profile.progressFor(" DIR-A ", 2, 2, 316) ?: -1f, 0.002f)
        assertNull(profile.progressFor("DIR-B", 2, 2, 316))
        assertNull(profile.progressFor(null, 2, 2, 316))
    }

    @Test
    fun `数组对齐 站表 order 连续且数组长度匹配才构建档案`() {
        // 输入乱序但 order 连续 1..5，按 order 排序后与站距下标对齐
        val stops = listOf(
            BusStop(stopId = "s3", name = "丙", order = 3),
            BusStop(stopId = "s1", name = "甲", order = 1),
            BusStop(stopId = "s2", name = "乙", order = 2),
            BusStop(stopId = "s4", name = "丁", order = 4),
            BusStop(stopId = "s5", name = "戊", order = 5)
        )
        assertEquals(sd, DirectionDistanceProfile.resolveReal("DIR-A", stops, sd)?.stopDistances)
        // 长度 N-1 的纯站间数组前置 0.0
        assertEquals(sd, DirectionDistanceProfile.resolveReal("DIR-A", stops, sd.drop(1))?.stopDistances)
        // 长度不对齐、首项非 0、含非法值一律拒绝，不补 0 凑数
        assertNull(DirectionDistanceProfile.resolveReal("DIR-A", stops, sd.drop(2)))
        assertNull(DirectionDistanceProfile.resolveReal("DIR-A", stops, sd.drop(1) + 100.0))
        assertNull(
            DirectionDistanceProfile.resolveReal(
                "DIR-A", stops, listOf(1.0, 447.08, 402.42, 385.15, 419.43)
            )
        )
        assertNull(
            DirectionDistanceProfile.resolveReal(
                "DIR-A", stops, listOf(0.0, 447.08, -1.0, 385.15, 419.43)
            )
        )
        // 站表 order 跳号 / 重复 / 少于两站 / 空方向 ID / 空数组都拒绝
        assertNull(DirectionDistanceProfile.resolveReal("DIR-A", stops.drop(1), sd.drop(1)))
        assertNull(
            DirectionDistanceProfile.resolveReal(
                "DIR-A", stops.mapIndexed { i, s -> if (i == 2) s.copy(order = 1) else s }, sd
            )
        )
        assertNull(DirectionDistanceProfile.resolveReal("DIR-A", stops.take(1), listOf(0.0)))
        assertNull(DirectionDistanceProfile.resolveReal(" ", stops, sd))
        assertNull(DirectionDistanceProfile.resolveReal("DIR-A", stops, null))
    }

    @Test
    fun `坐标兜底档案只用于列宽不参与车辆进度`() {
        val stops = listOf(
            BusStop(stopId = "s1", name = "甲", order = 1, wgsLat = 0.0, wgsLng = 0.00001),
            BusStop(stopId = "s2", name = "乙", order = 2, wgsLat = 0.0, wgsLng = 0.01001),
            BusStop(stopId = "s3", name = "丙", order = 3, wgsLat = 0.0, wgsLng = 0.01002)
        )
        val profile = DirectionDistanceProfile.fromCoordinates("DIR-A", stops)!!
        assertFalse(profile.isReal)
        assertEquals(3, profile.stopDistances.size)
        assertNull(profile.progressFor("DIR-A", 2, 2, 500))
        assertNull(DirectionDistanceProfile.fromCoordinates(" ", stops))
    }
}
