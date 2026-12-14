package com.trackr.feature.bus.notice

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.trackr.core.data.repository.NoticeArticleRepository
import com.trackr.core.model.NoticeArticle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 公告详情页状态。
 *
 * 刻意把「解析不了」和「请求失败」分成两个分支：前者退 WebView 仍能看，
 * 后者必须给重试——否则没网时用户看到的是一个永远白屏的 WebView。
 *
 * 图片不在这里管：正文图由 Coil 的 ImageLoader 直接加载（内存 LRU、请求合并、GIF 动图），
 * 走仓库层取字节再解码只会在主线程上多压一次 CPU，且拿不到动图帧。
 */
sealed interface NoticeDetailUiState {
    data object Loading : NoticeDetailUiState

    data class Ready(val article: NoticeArticle) : NoticeDetailUiState

    /** 页面结构解析不出正文：降级到 WebView 显示原文 */
    data class NeedsWebView(val url: String) : NoticeDetailUiState

    data object Failed : NoticeDetailUiState
}

class NoticeDetailViewModel(
    private val url: String,
    private val repository: NoticeArticleRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow<NoticeDetailUiState>(NoticeDetailUiState.Loading)
    val uiState: StateFlow<NoticeDetailUiState> = _uiState.asStateFlow()

    init {
        load()
    }

    fun retry() = load()

    private fun load() {
        _uiState.value = NoticeDetailUiState.Loading
        viewModelScope.launch {
            _uiState.value = repository.getArticle(url).fold(
                onSuccess = { article ->
                    if (article == null) {
                        NoticeDetailUiState.NeedsWebView(url)
                    } else {
                        NoticeDetailUiState.Ready(article)
                    }
                },
                onFailure = { NoticeDetailUiState.Failed }
            )
        }
    }
}
