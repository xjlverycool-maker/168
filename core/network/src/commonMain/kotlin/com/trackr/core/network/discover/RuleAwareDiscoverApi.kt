package com.trackr.core.network.discover

import com.trackr.core.model.CustomSourceConfig
import com.trackr.core.model.CustomSourceMode
import com.trackr.core.model.DiscoverFeed
import com.trackr.core.network.provider.rule.DiscoveryEndpoint
import com.trackr.core.network.provider.rule.RuleCodec
import com.trackr.core.network.provider.rule.RuleDocument
import com.trackr.core.network.provider.rule.RuleInspection
import com.trackr.core.network.provider.rule.RuleJsonPath
import com.trackr.core.network.provider.rule.RuleRequest
import com.trackr.core.network.provider.rule.RuleTemplate
import com.trackr.core.network.provider.rule.RuleValidationResult
import com.trackr.core.network.provider.rule.RuleValidator
import com.trackr.core.network.provider.rule.SuccessCheck
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.Url
import io.ktor.http.content.TextContent
import io.ktor.http.contentLength
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.io.IOException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 发现页数据源：只在当前启用本地规则（[CustomSourceMode.LOCAL_RULE]）且规则声明了
 * `endpoints.discovery` 时工作，按规则里的 URL / 查询参数 / 请求头 / JSONPath 映射走；
 * 未配置本地规则或规则没有发现页端点时抛出 [DiscoverException.NotConfigured]，由页面展示引导空态。
 *
 * 规则通道复用了与公交规则相同的安全边界：
 * - 运行时再次校验 HTTPS + 域名白名单（[RuleValidator.assertRuntimeUrlAllowed]）；
 * - 禁止重定向、响应体大小上限（[RuleValidator.MAX_RESPONSE_BYTES]）；
 * - 只执行规则声明的 extract / decode 固定运算，不执行脚本、不硬编码任何签名密钥。
 */
class RuleAwareDiscoverApi(
    httpClient: HttpClient,
    private val configProvider: () -> CustomSourceConfig,
    private val parser: DiscoveryFeedParser = DiscoveryFeedParser(),
) : DiscoverApi {

    /** 派生一个禁止跟随重定向的客户端（共享底层 engine），防止规则请求被 302 带到未确认域名 */
    private val ruleClient: HttpClient = httpClient.config { followRedirects = false }

    override suspend fun getFeed(cityId: String, cityName: String): DiscoverFeed {
        val config = configProvider()
        if (config.mode != CustomSourceMode.LOCAL_RULE || config.ruleJson.isBlank()) {
            throw DiscoverException.NotConfigured()
        }
        val id = cityId.trim()
        val name = cityName.trim()
        if (!isValidDiscoverCityId(id) || name.isBlank()) throw DiscoverException.InvalidCity()

        val inspection = try {
            when (val result = RuleValidator.inspect(config.ruleJson)) {
                is RuleValidationResult.Valid -> result.inspection
                is RuleValidationResult.Invalid ->
                    throw DiscoverException.InvalidResponse(
                        "本地规则校验失败：${result.errors.firstOrNull() ?: "格式错误"}"
                    )
            }
        } catch (e: DiscoverException) {
            throw e
        } catch (e: Exception) {
            throw DiscoverException.InvalidResponse("本地规则校验失败：${e.message ?: "格式错误"}")
        }
        if (!config.privacyConfirmed || config.approvedHosts.isEmpty()) {
            throw DiscoverException.InvalidResponse("本地规则尚未完成域名确认，请到「我的 → 数据源」重新导入")
        }
        val endpoint = inspection.document.endpoints.discovery
            ?: throw DiscoverException.NotConfigured(
                "当前本地规则尚未配置发现页（discovery）扩展能力，请更新规则文件后重新导入"
            )
        val doc = inspection.document

        val vars = buildRequestVars(config, doc, id, name)
        val request = endpoint.request
        val renderedUrl = appendQuery(
            RuleTemplate.render(request.url, vars).trim(),
            encodePairs(request.query, vars)
        )
        val parsedUrl = try {
            Url(renderedUrl)
        } catch (e: Exception) {
            throw DiscoverException.InvalidResponse("规则生成的发现页地址非法：${e.message}")
        }
        try {
            RuleValidator.assertRuntimeUrlAllowed(parsedUrl, config.approvedHosts)
        } catch (e: IOException) {
            throw DiscoverException.InvalidResponse(e.message ?: "安全拦截：目标域名不在白名单内")
        }

        val root = executeRuleRequest(doc, request, vars, parsedUrl)
        return parser.mapDecodedRoot(
            root = root,
            cityId = id,
            cityNameFallback = name,
            endpoint = endpoint
        )
    }

    private fun buildRequestVars(
        config: CustomSourceConfig,
        doc: RuleDocument,
        cityId: String,
        cityName: String,
    ): Map<String, String?> = mapOf(
        "baseUrl" to doc.baseUrl.trim().trimEnd('/'),
        "token" to config.token.trim(),
        "city.cityId" to cityId,
        "city.cityName" to cityName,
    )

    private suspend fun executeRuleRequest(
        doc: RuleDocument,
        request: RuleRequest,
        baseVars: Map<String, String?>,
        parsedUrl: Url,
    ): JsonElement {
        val vars = withComputedVars(request, baseVars)
        val effectiveTimeout = doc.timeoutMs.coerceIn(RuleDocument.MIN_TIMEOUT_MS, RuleDocument.MAX_TIMEOUT_MS)
        val method = if (request.method?.trim()?.uppercase() == "POST") HttpMethod.Post else HttpMethod.Get
        val renderedBody = request.body?.let { RuleTemplate.render(it, vars) }
            ?: request.form.takeIf { it.isNotEmpty() }?.let { encodePairs(it, vars) }
        val builder = HttpRequestBuilder().apply {
            url(parsedUrl)
            this.method = method
            timeout { requestTimeoutMillis = effectiveTimeout }
            for ((k, v) in doc.defaultHeaders) {
                val rendered = RuleTemplate.render(v, vars)
                if (rendered.isNotEmpty()) header(k, rendered)
            }
            for ((k, v) in request.headers) {
                val rendered = RuleTemplate.render(v, vars)
                if (rendered.isNotEmpty()) header(k, rendered)
            }
            if (renderedBody != null && method == HttpMethod.Post) {
                val contentType = runCatching { ContentType.parse(request.contentType ?: "application/json") }
                    .getOrDefault(ContentType.Application.Json)
                setBody(TextContent(renderedBody, contentType))
            }
        }

        val bodyText = try {
            ruleClient.prepareRequest(builder).execute { response ->
                val code = response.status.value
                if (code in 300..399) {
                    throw DiscoverException.InvalidResponse("安全拦截：本地规则发现接口不允许重定向（HTTP $code）")
                }
                if (code !in 200..299) throw DiscoverException.Http(code)
                val declaredLength = response.contentLength()
                if (declaredLength != null && declaredLength > RuleValidator.MAX_RESPONSE_BYTES) {
                    throw DiscoverException.InvalidResponse(
                        "发现接口响应体超过 ${RuleValidator.MAX_RESPONSE_BYTES / (1024 * 1024)} MB 上限"
                    )
                }
                val text = response.bodyAsText()
                if (text.encodeToByteArray().size > RuleValidator.MAX_RESPONSE_BYTES) {
                    throw DiscoverException.InvalidResponse(
                        "发现接口响应体超过 ${RuleValidator.MAX_RESPONSE_BYTES / (1024 * 1024)} MB 上限"
                    )
                }
                text
            }
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            throw e
        } catch (e: DiscoverException) {
            throw e
        } catch (e: Exception) {
            throw DiscoverException.Network(e)
        }
        if (bodyText.isBlank()) throw DiscoverException.InvalidResponse("发现接口返回了空响应")

        var text = bodyText
        for (step in request.response.orEmpty()) {
            val extract = step.extract ?: continue
            text = try {
                RuleCodec.extract(text, extract)
            } catch (e: IOException) {
                throw DiscoverException.InvalidResponse(e.message ?: "发现页响应包壳不符合规则")
            }
        }
        if (text.trimStart().startsWith("<")) {
            throw DiscoverException.InvalidResponse("发现页数据格式不正确")
        }
        val root = try {
            DiscoveryFeedParser.DefaultDiscoveryJson.parseToJsonElement(text)
        } catch (e: Exception) {
            throw DiscoverException.InvalidResponse("发现页数据格式不正确")
        }
        val check = request.successCheck ?: DiscoveryFeedParser.DEFAULT_SUCCESS_CHECK
        val actual = (RuleJsonPath.selectFirst(root, check.path) as? JsonPrimitive)?.content
        if (actual != check.equals) {
            val message = check.messagePath
                ?.let { (RuleJsonPath.selectFirst(root, it) as? JsonPrimitive)?.content }
                ?.trim()
                .orEmpty()
            throw DiscoverException.Api(
                status = actual?.takeIf { it.isNotBlank() } ?: "unknown",
                message = message.ifBlank { "发现服务暂时不可用" }
            )
        }
        var finalRoot = root
        for (step in request.response.orEmpty()) {
            val decode = step.decode ?: continue
            finalRoot = try {
                RuleCodec.decode(finalRoot, decode, RuleCodec.parseOps(decode.steps), vars)
            } catch (e: Exception) {
                throw DiscoverException.InvalidResponse(e.message ?: "发现页响应解码失败")
            }
        }
        return finalRoot
    }

    private fun withComputedVars(request: RuleRequest, vars: Map<String, String?>): Map<String, String?> {
        if (request.vars.isEmpty()) return vars
        val out = LinkedHashMap(vars)
        for ((name, template) in request.vars) {
            out[name] = RuleTemplate.render(template, out)
        }
        return out
    }

    private fun encodePairs(pairs: Map<String, String>, vars: Map<String, String?>): String =
        pairs.entries.joinToString("&") { (k, v) ->
            RuleTemplate.urlEncode(k) + "=" + RuleTemplate.urlEncode(RuleTemplate.render(v, vars))
        }

    private fun appendQuery(url: String, query: String): String {
        if (query.isEmpty()) return url
        val separator = when {
            !url.contains('?') -> "?"
            url.endsWith("?") || url.endsWith("&") -> ""
            else -> "&"
        }
        return url + separator + query
    }
}
