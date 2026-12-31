package com.trackr.core.navigation

import androidx.navigation3.runtime.NavKey
import com.trackr.core.model.DataSourceType
import kotlinx.serialization.Serializable

/**
 * 所有页面的 Navigation 3 Key。第 16 步只从 `:androidApp` 原样搬来（字段、类名不变，旧返回栈仍能恢复）；
 * 改名（Home→Bus、More→Me）、`LineRef` 与新增页面等第 17 步起按 §3.2 做。
 *
 * 新增子类时要同时登记到 [TrackrSavedStateConfiguration]，否则非 Android 平台恢复返回栈会失败
 * （`NavigationStateRestorationTest` 会挡住漏登记）。
 */
@Serializable
sealed interface ScreenKey : NavKey {
    @Serializable
    data object Home : ScreenKey

    @Serializable
    data object RoutePlan : ScreenKey

    @Serializable
    data object FavoritesGroup : ScreenKey

    @Serializable
    data object Search : ScreenKey

    @Serializable
    data class LineDetail(
        val cityId: String,
        val lineId: String,
        val targetOrder: Int = 0,
        val stopId: String = "",
        val source: DataSourceType = DataSourceType.CUSTOM,
        val lineName: String = "",
        /**
         * 上车站名（路线规划 / 路线详情点线路进来才有）。高德方案没对齐到实时源时 [lineId] / [targetOrder]
         * 都靠不住（站序是占位的 1），线路页按站名找候车站，这个方向没有就换反向找。
         */
        val boardStopName: String = "",
        /** 下车站名：和 [boardStopName] 一起判方向（上车站要在下车站前面） */
        val alightStopName: String = ""
    ) : ScreenKey

    /**
     * 地铁段专属详情页：数据全部来自算路明文 `buslines[]`（线路名、识别色、首末站、首末班、
     * 本次乘车区间逐站），不借用公交实时详情页面，也不向公交实时接口发请求。
     */
    @Serializable
    data class MetroSegment(
        val cityId: String,
        val lineName: String,
        val boardStopName: String = "",
        val alightStopName: String = "",
        val viaStopNames: List<String> = emptyList(),
        val lineColor: String = "",
        val startStation: String = "",
        val endStation: String = "",
        val firstTime: String = "",
        val lastTime: String = "",
        val rideDurationSeconds: Int = 0,
        val rideDistanceMeters: Int = 0
    ) : ScreenKey

    @Serializable
    data class StopDetail(
        val cityId: String,
        val stopId: String,
        val stopName: String = "",
        val physicalStId: String = "",
        val namesakeStId: String = "",
        val lat: Double = 0.0,
        val lng: Double = 0.0
    ) : ScreenKey

    @Serializable
    data object More : ScreenKey

    /**
     * 「发现」一级页签根：原生 Compose 信息流（天气卡片 + 本地热点 + 微博热搜）。
     * 与其它页签一样在 [TopLevel.tabs] 拥有自己的 NavBackStack；从天气卡进入的 [Weather] 推入本栈。
     */
    @Serializable
    data object Discover : ScreenKey

    @Serializable
    data object About : ScreenKey

    /** 「关于本机」（从「我的 → 关于」进入）：机型、厂商系统、硬件、屏幕与应用信息（Android 提供） */
    @Serializable
    data object AboutDevice : ScreenKey

    /** 返回手势动画预览（从「我的 → 交互体验优化」进入）：官方预测性返回手势示意图与说明 */
    @Serializable
    data object PredictiveBackPreview : ScreenKey

    @Serializable
    data object ThemeSettings : ScreenKey

    /** 导入的主题方案（从 [ThemeSettings] 进来）：导入、导出、切换、删除 */
    @Serializable
    data object ThemeSchemes : ScreenKey

    /** 编辑一个定时提醒（§3.1「我的」页签子页，第 25 步） */
    @Serializable
    data class ReminderEdit(val reminderId: String) : ScreenKey

    /** 高德 Key（§3.1「我的」页签子页，第 25 步；原「更多」页的对话框） */
    @Serializable
    data object AmapKey : ScreenKey

    /** 数据源（「我的」页签子页；原来是「我的」里的对话框）：当前在用的、已导入的规则、自建服务 */
    @Serializable
    data object DataSource : ScreenKey

    /** 导入一份本地规则（从 [DataSource] 进来）：选文件或粘贴、校验、确认域名 */
    @Serializable
    data object DataSourceImport : ScreenKey

    /** 路线详情（§3.1 公交页签子页，第 22 步做页面；第 17 步只占位） */
    @Serializable
    data class RouteDetail(val groupId: String) : ScreenKey

    /** 新建或编辑自定义多段路线（groupId = null 表示新建） */
    @Serializable
    data class RouteEdit(val groupId: String? = null) : ScreenKey

    /** 编辑收藏（§3.1 公交页签子页，第 22 步做页面；第 17 步只占位） */
    @Serializable
    data object FavoritesEdit : ScreenKey

    /**
     * 「上了哪辆？」弹层（§2.6 第 ④ 条、§3.7）：叠在当前栈顶，用 `BottomSheetSceneStrategy` 显示。
     * 通知点开（`trackr://tracking/board?session=`）或站点页遇到待选时打开；会话换了、待选没了就自己关掉。
     */
    @Serializable
    data class ChooseBoardedBus(val sessionId: String) : ScreenKey, OverlayKey

    /**
     * 公告列表（公交首页右上角的公告入口进来）。
     *
     * 数据直接复用首页已经拉好的那批公告（同一个 Activity 级 ViewModel），
     * 这里不带参数——换城市由首页负责，列表跟着首页的状态走。
     */
    @Serializable
    data object NoticeList : ScreenKey

    /**
     * 一篇公告。
     *
     * @param url 公告原文地址（只接受当前数据源已确认域名上的 HTTPS 页面，白名单在加载器里）
     * @param fallbackTitle 列表接口给的标题：正文页解析失败退 WebView 时，顶栏仍有东西可显示
     * @param fallbackTime 列表接口给的时间（可能是「今天」「昨天」这种相对说法）
     */
    @Serializable
    data class NoticeDetail(
        val url: String,
        val fallbackTitle: String = "",
        val fallbackTime: String = ""
    ) : ScreenKey

    /**
     * 天气与生活指数（从「我的」页进入，或 `trackr://weather?cityId=` / `?lng=&lat=&name=`）。
     * 参数为空时用本地城市表的默认城市；`lng`/`lat` 都给了才生效。
     */
    @Serializable
    data class Weather(
        val cityId: String = "",
        val lng: Double? = null,
        val lat: Double? = null,
        val name: String = ""
    ) : ScreenKey

    /** 城市数据自动更新中心（从「我的 → 出行」进入）：数据源、自动同步设置、拉取记录、快照与版本回滚 */
    @Serializable
    data object CityDataUpdate : ScreenKey

    /** 地铁线网（公交首页「地铁线网」入口进来）：城市、线路图、站点详情、站到站换乘 */
    @Serializable
    data object Metro : ScreenKey

    /** 地铁城市列表（「我的 → 地铁城市」进入）：高德地铁城市目录（adcode / spell / 城市名） */
    @Serializable
    data object MetroCities : ScreenKey

    /** 从地铁城市列表点选的指定城市线网；[cityCode] 即高德城市表的 adcode（如 3100、6101） */
    @Serializable
    data class MetroCity(val cityCode: String) : ScreenKey
}

/** 叠在页面上的弹层 Key：在栈里，但不算「离开了页签根页」（底栏照常显示）。 */
interface OverlayKey
