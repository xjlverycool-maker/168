package com.trackr.feature.bus.notice

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient

@Composable
actual fun PlatformWebView(url: String, modifier: Modifier) {
    if (!isTrustedNoticeUrl(url)) {
        Text(
            text = "不支持的公告地址",
            style = MaterialTheme.typography.bodyMedium,
            modifier = modifier
        )
        return
    }
    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                // 公告页本身是 https，但运营正文里的图床地址可能写成 http://（原网页不会自动升级）。
                // WebView 默认 MIXED_CONTENT_NEVER_ALLOW 会把它们当混合内容拦掉：页面里图片空白，
                // 点开原网页自带的大图查看会加载失败。页面入口已经过 isTrustedNoticeUrl 校验，
                // 这里只对可信公告页放开混合内容，不放宽全局网络安全配置。
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                webViewClient = WebViewClient()
                loadUrl(url)
            }
        },
        update = { webView ->
            if (webView.url != url) webView.loadUrl(url)
        }
    )
}
