/*
 * 加载器用例：请求合并、缓存命中、已确认域名白名单、协议升级、解析失败降级。
 *
 * 用 Ktor MockEngine 精确统计「真实发出了几次 HTTP 请求」——这是判断合并有没有生效的
 * 唯一可靠证据；只看返回结果是否相同会漏掉「发了 10 次但结果一样」的情况。
 */
package com.trackr.core.network.notice

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.runBlocking
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.incrementAndFetch
import kotlin.concurrent.atomics.plusAssign
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalAtomicApi::class)
class NoticeArticleLoaderTest {

    private val noticeUrl = "https://notice.example.org/news/fbb4c571ced8460284569a9d9395dfd2.html?showShareEntrance=1"

    private val metaClass = "chel" + "aile2022"

    /** 结构照抄真实公告样本（1 段正文 + 来源行 + 头尾引流图） */
    private val html = """
        <html><head><title>12月16日起，25路、71路站点调整</title></head><body>
        <img src="https://image3.example.org/pixel.png" style="display:none">
        <input id="hidzy" type="hidden" value='25路、71路'>
        <h1>12月16日起，25路、71路站点调整</h1>
        <p><div class="$metaClass">发布者 2026年12月13日</div></p>
        <p>为配合永安路道路改造工程，25路、71路由“友谊医院东”站调整至“福长街北口”站停靠。</p>
        <p style="text-align:right">来源：北京公交集团</p>
        <p><img src="https://image3.example.org/end.gif"></p>
        </body></html>
    """.trimIndent()

    private fun newLoader(
        counter: AtomicInt,
        delayMillis: Long = 0,
        body: String = html,
        hosts: Set<String> = setOf("notice.example.org")
    ): NoticeArticleLoader {
        val engine = MockEngine { request ->
            counter += 1
            // 协议必须已被升级：公告里的 http 链接在 Android 9+ 会被明文策略拦掉
            if (!request.url.toString().startsWith("https://")) {
                throw IllegalStateException("未升级为 https: ${request.url}")
            }
            if (delayMillis > 0) delay(delayMillis.milliseconds)
            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/html; charset=utf-8"))
        }
        return NoticeArticleLoader(HttpClient(engine), approvedHosts = { hosts })
    }

    @Test
    fun load_parsesArticle() = runBlocking {
        val loader = newLoader(AtomicInt(0))
        val result = loader.load(noticeUrl)
        assertTrue(result is NoticeLoadResult.Parsed, "实际：$result")
        val article = result.article
        assertEquals("12月16日起，25路、71路站点调整", article.title)
        assertEquals("2026年12月13日", article.publishDate)
        assertEquals("北京公交集团", article.source)
        assertEquals(listOf("25路", "71路"), article.relatedLines)
    }

    @Test
    fun concurrentLoads_sendOnlyOneHttpRequest() = runBlocking {
        val counter = AtomicInt(0)
        val loader = newLoader(counter, delayMillis = 120)

        val results = (1..10)
            .map { async(Dispatchers.Default) { loader.load(noticeUrl) } }
            .awaitAll()

        assertEquals(1, counter.load(), "10 个并发请求必须合并成 1 次 HTTP")
        assertTrue(results.all { it is NoticeLoadResult.Parsed })
    }

    @Test
    fun secondLoad_hitsCache() = runBlocking {
        val counter = AtomicInt(0)
        val loader = newLoader(counter)
        loader.load(noticeUrl)
        loader.load(noticeUrl)
        assertEquals(1, counter.load(), "第二次应命中 10 分钟缓存，不再发请求")
    }

    @Test
    fun hostOutsideApprovedList_isRejectedWithoutAnyRequest() = runBlocking {
        val counter = AtomicInt(0)
        val loader = newLoader(counter)
        assertEquals(NoticeLoadResult.NeedsWebView, loader.load("https://evil.example.com/news/x.html"))
        assertEquals(0, counter.load(), "白名单外的地址一次都不能请求")
    }

    @Test
    fun emptyApprovedHosts_rejectsEverythingWithoutAnyRequest() = runBlocking {
        val counter = AtomicInt(0)
        val loader = newLoader(counter, hosts = emptySet())
        assertEquals(NoticeLoadResult.NeedsWebView, loader.load(noticeUrl))
        assertEquals(0, counter.load(), "未配置数据源时不应发出任何公告请求")
    }

    @Test
    fun subdomainOfApprovedHost_isAllowed() = runBlocking {
        val counter = AtomicInt(0)
        val loader = newLoader(counter)
        val result = loader.load("https://news.notice.example.org/news/fbb4c571.html")
        assertTrue(result is NoticeLoadResult.Parsed, "实际：$result")
        assertEquals(1, counter.load())
    }

    @Test
    fun httpLink_isUpgradedToHttps() = runBlocking {
        val counter = AtomicInt(0)
        val loader = newLoader(counter)
        val result = loader.load(
            "http://notice.example.org/news/fbb4c571ced8460284569a9d9395dfd2.html"
        )
        assertTrue(result is NoticeLoadResult.Parsed, "http 链接应升级为 https 后正常解析")
        assertEquals(1, counter.load())
    }

    @Test
    fun pageWithoutBody_fallsBackToWebView() = runBlocking {
        val counter = AtomicInt(0)
        val loader = newLoader(counter, body = "<html><body><h1>只有标题</h1></body></html>")
        assertEquals(NoticeLoadResult.NeedsWebView, loader.load(noticeUrl))
        assertEquals(1, counter.load())
    }
}
