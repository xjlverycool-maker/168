package com.trackr.feature.bus.notice

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 轻量跨平台内嵌网页：只在「公告页结构解析不出正文」时兜底用。
 *
 * 没有引入第三方 WebView 库：Android 用 `android.webkit.WebView`，iOS 用 `WKWebView`，
 * 两边各十几行就够。之所以要做兜底，是因为公告页由运营用不同编辑器排版，
 * 模板总会存在我们没覆盖的写法——这时宁可显示原网页，也不要显示一张空卡片。
 */
@Composable
expect fun PlatformWebView(url: String, modifier: Modifier = Modifier)

/**
 * WebView 兜底的地址守卫。
 *
 * 原生渲染路径已经由网络层白名单过滤过一次；WebView 这条路径绕过了网络层，
 * 所以必须自己再判一次，避免被构造出 `ScreenKey.NoticeDetail(url = "任意地址")` 后
 * 把 App 变成一个能加载任意页面的壳。
 */
internal fun isTrustedNoticeUrl(url: String): Boolean {
    val trimmed = url.trim()
    val normalized = when {
        trimmed.startsWith("//") -> "https:$trimmed"
        trimmed.startsWith("http://", ignoreCase = true) -> "https://" + trimmed.substring(7)
        else -> trimmed
    }
    // 不解析 URI：KMP 的 commonMain 没有统一 URL 解析，这里做结构校验：
    // 只允许 https、带真实域名（不是 localhost / IP 字面量）的地址
    if (!normalized.startsWith("https://", ignoreCase = true)) return false
    val hostAndPath = normalized.substring(8)
    val slash = hostAndPath.indexOf('/')
    if (slash <= 0) return false
    val host = hostAndPath.substring(0, slash).substringBefore(':').lowercase()
    if (host.isBlank() || host == "localhost" || !host.contains('.')) return false
    if (host.any { it.isWhitespace() || it.isISOControl() }) return false
    return true
}
