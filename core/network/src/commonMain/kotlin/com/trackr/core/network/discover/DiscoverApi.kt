package com.trackr.core.network.discover

import com.trackr.core.model.DiscoverFeed

/** 发现页接口失败；只影响发现页自己的状态，不抛到天气主流程。 */
sealed class DiscoverException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Http(val status: Int) : DiscoverException("发现服务请求失败（HTTP $status）")
    class Api(val status: String, message: String = "发现服务暂时不可用（$status）") : DiscoverException(message)
    class InvalidResponse(message: String = "发现页数据格式不正确") : DiscoverException(message)
    class Network(cause: Throwable) : DiscoverException("网络异常，请检查网络后重试", cause)
    class InvalidCity : DiscoverException("缺少有效的城市信息")
    class NotConfigured(message: String = "尚未配置支持发现页的本地规则，请前往「我的 → 数据来源」导入") :
        DiscoverException(message)
}

interface DiscoverApi {
    suspend fun getFeed(cityId: String, cityName: String): DiscoverFeed
}

/** 只接受目录里的真实数字/短字母数字 ID，严禁把 current/custom/占位符发给上游。 */
internal fun isValidDiscoverCityId(value: String): Boolean =
    value.matches(Regex("[0-9A-Za-z_-]{1,24}")) && value !in DISCOVER_CITY_PLACEHOLDERS

private val DISCOVER_CITY_PLACEHOLDERS =
    setOf("current", "custom", "fallback-xian", "unknown", "myLocation", "my_location")
