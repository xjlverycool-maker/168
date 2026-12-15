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
                // 车来了公告页本身是 https，但运营正文里的线路图/合作方图床写死成
                // http://image.chelaile.net.cn/...（原网页不会自动升级）。WebView 默认
                // MIXED_CONTENT_NEVER_ALLOW 会把它们当混合内容拦掉：页面里图片空白，
                // 点开原网页自带的 PhotoSwipe 大图查看会显示 "The image could not be loaded."。
                // 页面入口已经过 isTrustedNoticeUrl 白名单校验，这里只对可信公告页放开；
                // 同时在 network_security_config 里对 chelaile.net.cn 子域放开明文（Android 9+）。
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
