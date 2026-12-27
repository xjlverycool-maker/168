package com.trackr.ui.screens.linedetail.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import com.trackr.core.domain.math.RouteProjectionMath
import com.trackr.core.model.GeoPoint
import com.trackr.core.model.LiveBus
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 轨迹画布几何与配色纯函数：投影居中、拥堵语义色、车头朝向 */
class LineTrackGeometryTest {

    private val polyline = listOf(
        GeoPoint(lat = 22.60, lng = 108.30),
        GeoPoint(lat = 22.60, lng = 108.31),
        GeoPoint(lat = 22.61, lng = 108.31)
    )

    @Test
    fun projection_centersPolylineAtCanvasOrigin() {
        val projection = TrackProjection.of(polyline, IntSize(400, 600))
        assertEquals(3, projection.points.size)
        val xs = projection.points.map { it.x }
        val ys = projection.points.map { it.y }
        assertEquals(0f, (xs.min() + xs.max()) / 2f, 1e-3f)
        assertEquals(0f, (ys.min() + ys.max()) / 2f, 1e-3f)
        // 长边（经度方向水平延伸）没有被拉出画布
        assertTrue(xs.max() - xs.min() <= 400f && ys.max() - ys.min() <= 600f)

        // 画布外坐标按同一变换投影；无效坐标返回 null
        assertNotNull(projection.project(22.605, 108.305))
        assertNull(projection.project(0.0, 0.0))
    }

    @Test
    fun projection_emptyOnInvalidInputs() {
        assertEquals(0, TrackProjection.of(emptyList(), IntSize(100, 100)).points.size)
        assertEquals(0, TrackProjection.of(polyline, IntSize(0, 0)).points.size)
    }

    @Test
    fun congestionColor_mapsSemanticLevelsAndFallsBackToThemePrimary() {
        val fallback = Color(0xFF123456)
        assertEquals(Color(0xFF2E9D5B), trackCongestionColor("green", fallback))
        assertEquals(Color(0xFFF59E0B), trackCongestionColor("orange", fallback))
        assertEquals(Color(0xFFE53935), trackCongestionColor("red", fallback))
        assertEquals(fallback, trackCongestionColor("", fallback))
        assertEquals(fallback, trackCongestionColor("unknown", fallback))
    }

    @Test
    fun bearingDegrees_northAndEastAndWest() {
        val from = GeoPoint(lat = 22.6, lng = 108.3)
        assertEquals(0f, trackBearingDegrees(from, GeoPoint(22.61, 108.3)), 1e-2f)
        assertEquals(90f, trackBearingDegrees(from, GeoPoint(22.6, 108.31)), 1e-1f)
        assertEquals(270f, trackBearingDegrees(from, GeoPoint(22.6, 108.29)), 1e-1f)
    }

    @Test
    fun segmentIndex_mapsStationGapsOntoPolylinePoints() {
        // 33 站 / 443 个轨迹点 / 32 段路况：站序锚点 0..442，每段覆盖相邻两站之间
        val anchors = listOf<Int?>(0, 7, 24, 30, 442)
        val segments = trackSegmentIndexForPoints(pointCount = 443, stopAnchors = anchors, segmentCount = 4)
        assertEquals(443, segments.size)
        assertEquals(0, segments[0])
        assertEquals(0, segments[7])   // 站 1 的落点仍是第 1 段
        assertEquals(1, segments[8])   // 进入站 1 → 站 2 之间
        assertEquals(1, segments[24])
        assertEquals(2, segments[25])
        assertEquals(3, segments[31])
        assertEquals(3, segments[442])

        // 站序锚点递减（轨迹方向与站序相反）时同样按站间区间映射
        val reversed = trackSegmentIndexForPoints(pointCount = 10, stopAnchors = listOf<Int?>(9, 5, 1), segmentCount = 2)
        assertEquals(0, reversed[8])
        assertEquals(0, reversed[9])
        assertEquals(1, reversed[4])
        assertEquals(1, reversed[1])
        assertEquals(1, reversed[0])

        // 没有站序索引或没有路况时退回默认段
        assertEquals(listOf(0, 0, 0), trackSegmentIndexForPoints(3, listOf(null, null), 2).toList())
        assertEquals(listOf(0, 0), trackSegmentIndexForPoints(2, listOf(0, 1), 0).toList())
    }

    @Test
    fun resolveBusTrackAnchor_snapsMissingOrOutOfRangeIndexToPolyline() {
        // U 形回折折线：南臂 0→1，北臂 2→3
        val uTurn = listOf(
            GeoPoint(lat = 26.0800, lng = 119.3000),
            GeoPoint(lat = 26.0800, lng = 119.3050),
            GeoPoint(lat = 26.0810, lng = 119.3050),
            GeoPoint(lat = 26.0810, lng = 119.3000)
        )

        // 有效索引：直接命中折线节点，不做投影
        val indexed = resolveBusTrackAnchor(
            LiveBus(busId = "b0", plateOrFleetNo = "测A00001", order = 1, polylineIndex = 1),
            uTurn
        )
        assertNotNull(indexed)
        assertFalse(indexed.snapped)
        assertEquals(1, indexed.polylineIndex)
        assertEquals(uTurn[1], indexed.point)

        // 缺失索引 + 有效经纬度：吸附到更近的北侧回折臂垂足
        val snappedMissing = resolveBusTrackAnchor(
            LiveBus(busId = "b1", plateOrFleetNo = "测A00002", order = 2, wgsLat = 26.08082, wgsLng = 119.3020),
            uTurn
        )
        assertNotNull(snappedMissing)
        assertTrue(snappedMissing.snapped)
        assertTrue(snappedMissing.polylineIndex in 2..3)
        assertEquals(26.0810, snappedMissing.point.lat, 1e-6)
        assertEquals(119.3020, snappedMissing.point.lng, 1e-6)

        // 越界索引 + 有效经纬度：同样走逆向投影吸附到南侧臂
        val snappedOutOfRange = resolveBusTrackAnchor(
            LiveBus(
                busId = "b2",
                plateOrFleetNo = "测A00003",
                order = 3,
                wgsLat = 26.08018,
                wgsLng = 119.3020,
                polylineIndex = 999
            ),
            uTurn
        )
        assertNotNull(snappedOutOfRange)
        assertTrue(snappedOutOfRange.snapped)
        assertTrue(snappedOutOfRange.polylineIndex in 0..1)
        assertEquals(26.0800, snappedOutOfRange.point.lat, 1e-6)

        // 索引缺失且无有效坐标：不绘制
        assertNull(
            resolveBusTrackAnchor(
                LiveBus(busId = "b3", plateOrFleetNo = "测A00004", order = 4),
                uTurn
            )
        )
    }

    @Test
    fun smoothAnimation_extractsForwardPathAndEmitsInterpolatedFrames() = runTest {
        val path = RouteProjectionMath.extractMoveSubPath(polyline, fromIndex = 0, toIndex = 2)
        assertEquals(polyline, path)

        val frames = RouteProjectionMath.interpolateAlongPathFlow(
            path = path,
            durationMillis = 1000L,
            fps = 10
        ).toList()
        assertEquals(11, frames.size)
        assertEquals(polyline.first(), frames.first())
        assertEquals(polyline.last(), frames.last())
        // 半程帧落在第二个节点上，首尾之间逐帧推进而非跳变
        assertEquals(polyline[1], frames[5])
        assertTrue(frames[3].lat in polyline[0].lat..polyline[1].lat)
        assertTrue(frames[8].lng in polyline[1].lng..polyline[2].lng)
    }

    @Test
    fun hitTestBusMarker_returnsNearestWithinRadiusAndNullOutside() {
        val markers = mapOf(
            "b1" to Offset(100f, 100f),
            "b2" to Offset(112f, 100f),
            "b3" to Offset(300f, 300f)
        )

        // 命中唯一车辆
        assertEquals("b1", hitTestBusMarker(Offset(100f, 100f), markers, 30f))
        // 两辆车热区重叠时取距离更近的一辆
        assertEquals("b2", hitTestBusMarker(Offset(110f, 100f), markers, 30f))
        // 点击超出 24dp 等效热区返回 null
        assertNull(hitTestBusMarker(Offset(100f, 150f), markers, 30f))
        // 空映射 / 非正半径直接返回 null
        assertNull(hitTestBusMarker(Offset(0f, 0f), emptyMap(), 30f))
        assertNull(hitTestBusMarker(Offset(100f, 100f), markers, 0f))
    }

    @Test
    fun busMarkerScreenPositions_appliesZoomAndPanTransform() {
        val projection = TrackProjection.of(polyline, IntSize(400, 600))
        val buses = listOf(
            LiveBus(busId = "onPolyline", plateOrFleetNo = "测A00001", order = 2, polylineIndex = 0),
            LiveBus(busId = "noLocation", plateOrFleetNo = "测A00002", order = 3)
        )
        val anchors = buses.associate { bus -> bus.busId to resolveBusTrackAnchor(bus, polyline) }
        val centers = busMarkerScreenPositions(
            buses = buses,
            anchors = anchors,
            smoothCoordinates = emptyMap(),
            projection = projection,
            canvasSize = IntSize(400, 600),
            zoom = 2f,
            pan = Offset(10f, -20f)
        )

        assertEquals(setOf("onPolyline"), centers.keys)
        val base = projection.points[0]
        assertEquals(
            Offset(200f + 10f + base.x * 2f, 300f - 20f + base.y * 2f),
            centers.getValue("onPolyline")
        )
    }

    @Test
    fun formatBusCalloutEta_coversHeadingApproachingArrivedAndPassed() {
        // 开往候车站：站数 + 分钟 + 距离
        val heading = formatBusCalloutEta(
            bus = LiveBus(
                busId = "b1",
                plateOrFleetNo = "测A00001",
                order = 1,
                etaSeconds = 300,
                distanceToTargetMeters = 2056
            ),
            targetStopName = "火车站",
            targetOrder = 4,
            isHeadingToTarget = true
        )
        assertEquals("距候车站 3 站 · 约 5 分钟 · 2.1公里", heading)

        // 即将到站 + 不足 1 分钟 + 米制距离
        val approaching = formatBusCalloutEta(
            bus = LiveBus(
                busId = "b2",
                plateOrFleetNo = "测A00002",
                order = 3,
                etaSeconds = 20,
                distanceToTargetMeters = 180
            ),
            targetStopName = "火车站",
            targetOrder = 4,
            isHeadingToTarget = true
        )
        assertEquals("即将到站 · 小于1分钟 · 180米", approaching)

        // 已到候车站：无预测且距离为 0 时不追加分钟 / 距离
        val arrived = formatBusCalloutEta(
            bus = LiveBus(
                busId = "b3",
                plateOrFleetNo = "测A00003",
                order = 4,
                isArrived = true,
                etaSeconds = 0,
                distanceToTargetMeters = 0
            ),
            targetStopName = "火车站",
            targetOrder = 4,
            isHeadingToTarget = true
        )
        assertEquals("已到候车站", arrived)

        // 在中途站停靠（还没到候车站）时只报剩余站数
        val stoppedAway = formatBusCalloutEta(
            bus = LiveBus(busId = "b4", plateOrFleetNo = "测A00004", order = 3, isArrived = true),
            targetStopName = "火车站",
            targetOrder = 5,
            isHeadingToTarget = true
        )
        assertEquals("距候车站 2 站", stoppedAway)

        // 已过候车站：带站名与兜底文案
        val passed = formatBusCalloutEta(
            bus = LiveBus(busId = "b5", plateOrFleetNo = "测A00005", order = 5),
            targetStopName = "人民广场",
            targetOrder = 2,
            isHeadingToTarget = false
        )
        assertEquals("已过候车站（人民广场）", passed)
        val passedBlankName = formatBusCalloutEta(
            bus = LiveBus(busId = "b6", plateOrFleetNo = "测A00006", order = 5),
            targetStopName = "",
            targetOrder = 2,
            isHeadingToTarget = false
        )
        assertEquals("已过当前候车站", passedBlankName)

        // 站序未知：仍展示分钟与距离；全部缺失时给出兜底文案
        val noTargetOrder = formatBusCalloutEta(
            bus = LiveBus(busId = "b7", plateOrFleetNo = "测A00007", order = 2, etaSeconds = 120, distanceToTargetMeters = 320),
            targetStopName = "火车站",
            targetOrder = null,
            isHeadingToTarget = true
        )
        assertEquals("约 2 分钟 · 320米", noTargetOrder)
        val empty = formatBusCalloutEta(
            bus = LiveBus(busId = "b8", plateOrFleetNo = "测A00008", order = 2),
            targetStopName = "火车站",
            targetOrder = null,
            isHeadingToTarget = true
        )
        assertEquals("正在开往候车站", empty)
    }

    @Test
    fun calloutBubbleOffset_clampsHorizontallyAndFlipsBelowNearTop() {
        // 空间充足：水平居中于车辆，垂直位于车辆上方
        val normal = computeBusCalloutOffset(
            anchor = Offset(200f, 400f),
            bubbleWidthPx = 200,
            bubbleHeightPx = 100,
            canvasWidthPx = 360,
            canvasHeightPx = 800,
            marginPx = 12,
            markerGapPx = 18
        )
        assertEquals(100, normal.x)
        assertEquals(282, normal.y)

        // 靠近顶部：上方空间不足，翻转到车辆下方；左侧钳制在边距内
        val flipped = computeBusCalloutOffset(
            anchor = Offset(40f, 60f),
            bubbleWidthPx = 200,
            bubbleHeightPx = 100,
            canvasWidthPx = 360,
            canvasHeightPx = 800,
            marginPx = 12,
            markerGapPx = 18
        )
        assertEquals(12, flipped.x)
        assertEquals(78, flipped.y)

        // 靠近右下角：右侧与底部均不溢出画布
        val clamped = computeBusCalloutOffset(
            anchor = Offset(350f, 780f),
            bubbleWidthPx = 200,
            bubbleHeightPx = 100,
            canvasWidthPx = 360,
            canvasHeightPx = 800,
            marginPx = 12,
            markerGapPx = 18
        )
        assertEquals(148, clamped.x)
        assertEquals(662, clamped.y)
    }

    @Test
    fun computeCenterPanOffset_mapsNormalizedTargetToViewportCenter() {
        val canvas = Size(400f, 600f)
        // 目标已在视口中心：无需平移
        val centered = computeCenterPanOffset(Offset(0.5f, 0.5f), canvas, 1.8f)
        assertEquals(0f, centered.x, 1e-3f)
        assertEquals(0f, centered.y, 1e-3f)

        // 归一化点 (0.75, 0.25) → 像素 (300, 150)，以 1.8x 居中
        val pan = computeCenterPanOffset(Offset(0.75f, 0.25f), canvas, 1.8f)
        assertEquals(-180f, pan.x, 1e-3f)
        assertEquals(270f, pan.y, 1e-3f)

        // 回代画布变换公式：center + pan + (raw - center) * scale == center
        val center = Offset(200f, 300f)
        val raw = Offset(300f, 150f)
        val screen = center + pan + (raw - center) * 1.8f
        assertEquals(200f, screen.x, 1e-3f)
        assertEquals(300f, screen.y, 1e-3f)

        // 非法画布尺寸返回零偏移
        assertEquals(Offset.Zero, computeCenterPanOffset(Offset(0.2f, 0.8f), Size.Zero, 2f))
    }

    @Test
    fun busCalloutActionLabel_switchesTrackingHeadingAndAlightStates() {
        assertEquals("正在追踪此车", busCalloutActionLabel(isTrackingThisBus = true, isHeadingToTarget = true))
        assertEquals("正在追踪此车", busCalloutActionLabel(isTrackingThisBus = true, isHeadingToTarget = false))
        assertEquals("追踪此车 · 到站提醒", busCalloutActionLabel(isTrackingThisBus = false, isHeadingToTarget = true))
        assertEquals("下车提醒", busCalloutActionLabel(isTrackingThisBus = false, isHeadingToTarget = false))
    }
}
