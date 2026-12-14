/*
 * 公告正文加载器：URL 白名单 → 同 URL 请求合并 → HTML 抓取 → 结构化解析 → 短 TTL 缓存。
 *
 * 为什么需要合并：公告列表里同一篇会被点进点出，用户也可能连点卡片。
 * 一篇公告的 HTML 约 3–12 KB，重复拉取既浪费流量也把请求频率推高（项目铁律 4：
 * 请求频率与官方 H5 相当）。这里直接复用 :core:network 已有的 SingleFlightCache，
 * 同 URL 并发只会真正发出一次请求，成功结果缓存 10 分钟，失败不缓存（下次点击可重试）。
 *
 * 为什么解析失败不抛异常：返回 [NoticeLoadResult.NeedsWebView] 让 UI 降级到 WebView，
 * 这是「结构化为主、WebView 兜底」的落点。网络错误仍然抛出，否则会把「没网」误判成
 * 「这页解析不了」，用户看到 WebView 白屏而不是重试提示。
 */
package com.trackr.core.network.chelaile

import com.trackr.core.model.NoticeArticle
import com.trackr.core.network.remote.common.SingleFlightCache
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.Url

sealed interface NoticeLoadResult {
    /** 解析成功，用原生卡片渲染 */
    data class Parsed(val article: NoticeArticle) : NoticeLoadResult

    /** 地址不受支持，或页面结构解析不出正文：交给 WebView */
    data object NeedsWebView : NoticeLoadResult
}

class NoticeArticleLoader(
    private val httpClient: HttpClient,
    private val cache: SingleFlightCache<String, NoticeLoadResult> = defaultCache()
) {

    /**
     * 读取一篇公告。
     *
     * @throws kotlinx.io.IOException 网络/HTTP 错误（调用方显示重试，不要当成解析失败）
     */
    suspend fun load(url: String): NoticeLoadResult {
        val target = normalizedNoticeUrl(url) ?: return NoticeLoadResult.NeedsWebView
        return cache.get(target) {
            val html = httpClient.get(target) {
                header(HttpHeaders.Accept, "text/html,application/xhtml+xml")
            }.bodyAsText()
            NoticeArticleParser.parse(target, html)
                ?.let(NoticeLoadResult::Parsed)
                ?: NoticeLoadResult.NeedsWebView
        }
    }

    /** 公告正文有更新时（例如运营改稿）主动失效，避免看到 10 分钟前的旧内容 */
    fun invalidate(url: String) {
        normalizedNoticeUrl(url)?.let(cache::invalidate)
    }

    /**
     * 公告链接白名单：只允许车来了自己的 `nt4web` 文章页。
     *
     * 链接来自公告列表接口，理论上可信；但一旦接口被投毒或未来接入别的数据源，
     * 直接 GET 任意 URL 就成了 SSRF 的入口。这里按 host 后缀 + 路径前缀双重限制，
     * 顺便把 `http://` 升到 `https://`（公告里的链接实测都是 https，但老文章可能是 http）。
     */
    private fun normalizedNoticeUrl(url: String): String? {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return null
        val upgraded = when {
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("http://", ignoreCase = true) -> "https://" + trimmed.substring(7)
            else -> trimmed
        }
        val parsed = runCatching { Url(upgraded) }.getOrNull() ?: return null
        if (parsed.protocol.name != "https") return null
        if (!parsed.host.endsWith("chelaile.net.cn")) return null
        if (!parsed.encodedPath.startsWith("/nt4web/")) return null
        return upgraded
    }

    companion object {
        /**
         * 10 分钟：公告是低频内容，10 分钟足够覆盖「列表→详情→返回→再进」的来回点击，
         * 又能在运营改稿后较快看到新版本。容量 24 条，覆盖一屏列表。
         */
        fun defaultCache(): SingleFlightCache<String, NoticeLoadResult> =
            SingleFlightCache(ttlMillis = 10 * 60_000L, maxEntries = 24)
    }
}
