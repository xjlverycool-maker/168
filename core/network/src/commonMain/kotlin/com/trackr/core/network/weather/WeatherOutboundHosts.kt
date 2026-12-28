package com.trackr.core.network.weather

import com.trackr.core.network.remote.common.CleartextHttpPolicy
import io.ktor.http.Url

/**
 * 天气模块允许访问的域名白名单（本地强制拦截，不依赖抓包比对）。
 *
 * 官方彩云 H5 页面会加载广告 / 埋点（`ctrace.yg84.com`、`gather.colorfulclouds.net`、
 * `api-access.pangolin-sdk-toutiao*.com`、百度联盟 `pos/eclick/wn.baidu.com` 等）——
 * Trackr 原生页面不内嵌 WebView，白名单从代码层面保证这些域名永远不会被请求。
 */
object WeatherOutboundHosts {
    /** 彩云 H5 代理、彩云 API、彩云 Web（coord2text）、高德 Web 服务（逆地理 / 坐标转换） */
    val ALLOWED: Set<String> = setOf(
        "h5.caiyunapp.com",
        "api.caiyunapp.com",
        "caiyunapp.com",
        "restapi.amap.com",
    )

    /** 明确拉黑的广告 / 埋点 / 统计域名（用于测试与审计） */
    val BLOCKED_AD_OR_TRACKING: Set<String> = setOf(
        "ctrace.yg84.com",
        "gather.colorfulclouds.net",
        "api-access.pangolin-sdk-toutiao.com",
        "api-access.pangolin-sdk-toutiao-b.com",
        "pos.baidu.com",
        "eclick.baidu.com",
        "wn.pos.baidu.com",
        "ssp.yg84.com",
        "lupic.cdn.bcebos.com",
    )

    fun isAllowed(url: String): Boolean {
        val parsed = runCatching { Url(url) }.getOrNull() ?: return false
        if (CleartextHttpPolicy.isForbidden(url)) return false
        val host = parsed.host.lowercase()
        return host in ALLOWED
    }

    fun requireAllowed(url: String) {
        if (!isAllowed(url)) {
            val host = runCatching { Url(url).host }.getOrDefault("unknown")
            throw WeatherException.Api(
                "host_not_allowed",
                "天气请求域名不在白名单内：$host",
            )
        }
    }
}
