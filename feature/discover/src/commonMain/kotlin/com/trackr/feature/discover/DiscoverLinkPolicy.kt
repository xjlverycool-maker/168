package com.trackr.feature.discover

/**
 * 发现信息流中的链接是第三方数据，只在展示层放行绝对 http/https URL。
 * 禁止 javascript:、data:、file:、trackr:// 等自定义 scheme、协议相对地址与带空白的地址。
 */
object DiscoverLinkPolicy {
    private const val MAX_URL_LENGTH = 2048

    fun safeHttpUrl(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text.length > MAX_URL_LENGTH) return null
        if (text.any { it.isWhitespace() || it.isISOControl() }) return null
        val lower = text.lowercase()
        val prefix = when {
            lower.startsWith("https://") -> "https://"
            lower.startsWith("http://") -> "http://"
            else -> return null
        }
        val rest = text.substring(prefix.length)
        if (rest.isEmpty() || rest.startsWith("/") || rest.startsWith("\\")) return null
        val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
        if (authority.isEmpty() || authority == "." || authority == ".." || authority.contains('\\')) return null
        if (!authority.contains('.') && authority.lowercase() != "localhost") return null
        return text
    }
}
