package com.trackr.feature.bus.notice

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.WebKit.WKWebView

@OptIn(ExperimentalForeignApi::class)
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
    UIKitView(
        modifier = modifier.fillMaxSize(),
        factory = {
            WKWebView().apply {
                NSURL.URLWithString(url)?.let { nsUrl ->
                    loadRequest(NSURLRequest.requestWithURL(nsUrl))
                }
            }
        }
    )
}
