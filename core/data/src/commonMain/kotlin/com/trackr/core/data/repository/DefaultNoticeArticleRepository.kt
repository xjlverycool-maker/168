package com.trackr.core.data.repository

import com.trackr.core.model.NoticeArticle
import com.trackr.core.network.chelaile.NoticeArticleLoader
import com.trackr.core.network.chelaile.NoticeLoadResult

/**
 * [NoticeArticleRepository] 的默认实现：把网络层的 [NoticeArticleLoader] 结果翻成仓库语义。
 *
 * 只做一层翻译，不加自己的缓存——加载器内部已有 10 分钟 TTL + 同 URL 请求合并，
 * 这里再套一层只会让「运营改稿后失效」变成要清两处。
 */
class DefaultNoticeArticleRepository(
    private val loader: NoticeArticleLoader
) : NoticeArticleRepository {

    override suspend fun getArticle(url: String): Result<NoticeArticle?> = runCatching {
        when (val result = loader.load(url)) {
            is NoticeLoadResult.Parsed -> result.article
            NoticeLoadResult.NeedsWebView -> null
        }
    }

    override fun invalidate(url: String) {
        loader.invalidate(url)
    }
}
