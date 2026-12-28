package com.trackr.core.network.remote.common

import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.http.Url
import kotlinx.io.IOException

/**
 * 全库出网兜底策略：
 *
 * 1. **禁止明文 HTTP**：任何 `http://` 出网请求（除本机回环 / 模拟器宿主机调试地址）直接拒绝，
 *    防止定位坐标或业务参数以明文发送，也防止上游接口被降级为 HTTP。
 * 2. **天气 / 位置相关域名白名单**（[WeatherOutboundHosts]）：彩云官方 H5 里夹带的广告、埋点域名
 *    （`ctrace.yg84.com`、`gather.colorfulclouds.net`、穿山甲、百度联盟等）永远不在白名单里，
 *    任何新增天气请求都必须经过白名单校验。
 */
object CleartextHttpPolicy {
    /** 仅允许本机 / 安卓模拟器调试地址使用 http，其余一律必须 https */
    val LOOPBACK_HOSTS: Set<String> = setOf("localhost", "127.0.0.1", "::1", "10.0.2.2", "10.0.3.2")

    fun isForbidden(url: String): Boolean {
        val parsed = runCatching { Url(url) }.getOrNull() ?: return url.startsWith("http://", ignoreCase = true)
        if (parsed.protocol.name != "http") return false
        return parsed.host.lowercase() !in LOOPBACK_HOSTS
    }

    fun requireAllowed(url: String) {
        if (isForbidden(url)) {
            throw IOException("明文 HTTP 出网已禁用：${runCatching { Url(url).host }.getOrDefault("unknown")}")
        }
    }
}

/** Ktor 插件：在请求发出前拦截明文 HTTP（对所有经 `createTrackrHttpClient` / `createRuleHttpClient` 的请求生效） */
val NoCleartextHttpPlugin = createClientPlugin("NoCleartextHttp") {
    onRequest { request, _ ->
        val url = request.url
        if (url.protocol.name == "http" && url.host.lowercase() !in CleartextHttpPolicy.LOOPBACK_HOSTS) {
            throw IOException("明文 HTTP 出网已禁用：${url.host}")
        }
    }
}
