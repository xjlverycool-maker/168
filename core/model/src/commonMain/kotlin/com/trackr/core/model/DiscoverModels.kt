package com.trackr.core.model

import kotlinx.serialization.Serializable

/**
 * 本地规则驱动的「发现页」信息流应用模型（规则白名单字段）。
 *
 * 官方发现页（公交漫步 H5）在不同城市返回的模块并不一致，模型按「有数据才有值」处理：
 * - 本地热点型：`cityName` + `weather` + `hots` + `wbs` + `contents` + `recruits` + `airs`；
 * - 段子型（如部分城市）：`cityName` 为空、没有 `weather`/`wbs`，只有 `memes`；
 * 广告、招募等未声明区块在解析时丢弃；链接仍视为不可信数据，展示前再校验协议。
 */
@Serializable
data class DiscoverFeed(
    val title: String = "",
    val cityName: String = "",
    val dt: String = "",
    val weather: DiscoverWeather = DiscoverWeather(),
    val hots: List<DiscoverHotItem> = emptyList(),
    val wbs: List<DiscoverWeiboItem> = emptyList(),
    /** 「发现身边好玩」：展览 / 话剧 / 脱口秀 / 演唱会 / 其他（按 tag 归类后展示） */
    val contents: List<DiscoverContentItem> = emptyList(),
    /** 「本地招聘」 */
    val recruits: List<DiscoverRecruitItem> = emptyList(),
    /** 「特价机票」 */
    val airs: List<DiscoverAirItem> = emptyList(),
    /** 段子（快乐速递）：部分城市不发本地热点，只发段子 */
    val memes: List<DiscoverMemeItem> = emptyList(),
) {
    val isEmpty: Boolean
        get() = hots.isEmpty() && wbs.isEmpty() && weather.hourlyList.isEmpty() &&
            contents.isEmpty() && recruits.isEmpty() && airs.isEmpty() && memes.isEmpty() &&
            weather.tempHigh.isBlank() && weather.tempLow.isBlank() && title.isBlank()

    /** 是否带有可展示的天气（段子型城市的响应里没有 weather 字段） */
    val hasWeather: Boolean
        get() = weather.hourlyList.isNotEmpty() || weather.tempHigh.isNotBlank() ||
            weather.tempLow.isNotBlank() || weather.sunRise.isNotBlank() || weather.sunSet.isNotBlank()

    /**
     * 是否应显示顶部「Hotspot 今日XX」卡片：官方 H5 的卡片只拼城市名，
     * 段子型城市 `cityName` 为空（标题是「快乐速递」），不显示该卡片。
     */
    val showsHotspotCard: Boolean
        get() = cityName.isNotBlank()
}

@Serializable
data class DiscoverWeather(
    val hourlyList: List<DiscoverWeatherHour> = emptyList(),
    val sunRise: String = "",
    val sunSet: String = "",
    val tempHigh: String = "",
    val tempLow: String = "",
)

@Serializable
data class DiscoverWeatherHour(
    val condition: String = "",
    val conditionIcon: String = "",
    val predictDate: String = "",
    val predictHour: String = "",
    val temp: String = "",
)

@Serializable
data class DiscoverHotItem(
    val title: String = "",
    val desc: String = "",
    val img: String = "",
    val link: String = "",
    val publishDate: String = "",
)

@Serializable
data class DiscoverWeiboItem(
    val title: String = "",
    val link: String = "",
    /** 微博 App 内跳转链接（http/https/自定义协议均不直接打开，仅保留原始值） */
    val dpLink: String = "",
    val tag: String = "",
    val order: Int = 0,
    val updateTime: String = "",
)

/** 「发现身边好玩」条目：展览 / 话剧 / 脱口秀 / 演唱会等 */
@Serializable
data class DiscoverContentItem(
    val title: String = "",
    /** 原始分类标签（各城市取值不同，如「沉浸剧场」「戏曲艺术」「相声」，展示时按官方规则归类） */
    val tag: String = "",
    val showDesc: String = "",
    val showDate: String = "",
    val address: String = "",
    val price: String = "",
    val img: String = "",
    val link: String = "",
    val poiName: String = "",
    /** 官方格式为 "lng,lat"（经度在前）；不合法时为空串 */
    val coordinate: String = "",
    /** 公交可达提示，如「乘坐190、194路，到达海珠广场下车」 */
    val routeDesc: String = "",
)

/** 「本地招聘」条目 */
@Serializable
data class DiscoverRecruitItem(
    val unitName: String = "",
    val job: String = "",
    val num: String = "",
    val address: String = "",
    val dealLine: String = "",
    val link: String = "",
)

/** 「特价机票」条目 */
@Serializable
data class DiscoverAirItem(
    val departure: String = "",
    val destination: String = "",
    /** 纯数字文本（如 "219"），解析时去掉无意义的小数尾巴 */
    val price: String = "",
    val departureDate: String = "",
    val img: String = "",
    val link: String = "",
)

/** 段子条目（「快乐速递」） */
@Serializable
data class DiscoverMemeItem(
    val title: String = "",
    val memeContent: String = "",
    val img: String = "",
    val link: String = "",
)
