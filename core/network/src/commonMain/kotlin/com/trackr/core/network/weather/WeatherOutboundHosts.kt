package com.trackr.core.network.weather

import com.trackr.core.network.remote.common.CleartextHttpPolicy
import io.ktor.http.Url

/**
 * 天气模块允许访问的域名白名单（本地强制拦截，不依赖抓包比对）。
 *
 * 官方彩云 H5 页面会加载广告 / 埋点（`ctrace.yg84.com`、`gather.colorfulclouds.net`、
 * `api-access.pangolin-sdk-toutiao*.com`、百度联盟 `pos/eclick/wn.baidu.com` 等）——
 * Trackr 原生页面不内嵌 WebView，白名单从代码层面保证这些域名永远不会被请求。
 *
 * 只读路径白名单（[PATH_RESTRICTED_HOSTS]）：
 * - `starplucker.cyapi.cn` 仅放行 HTTPS 的 `/v3/geo/geocode` 与 `/v3/geo/reverse` 两个只读地理编码路径，
 *   不带鉴权、不写数据，其他路径（含根路径与未列出的 `/v3/...`）一律拒绝；
 * - `caiyunapp.com` 仅放行 `/fcgi-bin/v1/coord2text.py`（彩云坐标转区县名），
 *   根域名及站内其他 H5 / 埋点路径不再放行，避免被误用到 `https://caiyunapp.com` 下的广告页。
 */
object WeatherOutboundHosts {
    /** 彩云 H5 代理、彩云 API、彩云 Web（coord2text）、高德 Web 服务（逆地理 / 坐标转换）、Starplucker 只读地理编码 */
    val ALLOWED: Set<String> = setOf(
        "h5.caiyunapp.com",
        "api.caiyunapp.com",
        "caiyunapp.com",
        "restapi.amap.com",
        "starplucker.cyapi.cn",
    )

    /** 仅允许指定只读路径的域名（host → 精确的 encodedPath 集合） */
    val ALLOWED_READONLY_PATHS: Map<String, Set<String>> = mapOf(
        "starplucker.cyapi.cn" to setOf(
            "/v3/geo/geocode",
            "/v3/geo/reverse",
        ),
        "caiyunapp.com" to setOf(
            "/fcgi-bin/v1/coord2text.py",
        ),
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
        "ccops.net",
    )

    /** 只读裸域（如 `cyapi.cn`）不在白名单内：只认带子域的 `starplucker.cyapi.cn` 精确路径 */
    fun isAllowed(url: String): Boolean {
        val parsed = runCatching { Url(url) }.getOrNull() ?: return false
        if (CleartextHttpPolicy.isForbidden(url)) return false
        val host = parsed.host.lowercase()
        if (host !in ALLOWED) return false
        val restrictedPaths = ALLOWED_READONLY_PATHS[host] ?: return true
        return parsed.encodedPath in restrictedPaths
    }

    fun requireAllowed(url: String) {
        if (!isAllowed(url)) {
            val host = runCatching { Url(url).host }.getOrDefault("unknown")
            throw WeatherException.Api(
                "host_not_allowed",
                "天气请求域名或路径不在白名单内：$host",
            )
        }
    }
}
