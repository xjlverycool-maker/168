package com.trackr.core.network.provider.rule

import kotlin.test.Test
import kotlin.test.assertEquals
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
}
