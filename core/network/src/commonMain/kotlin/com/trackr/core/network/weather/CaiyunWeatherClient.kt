package com.trackr.core.network.weather

import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.encodeURLParameter
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.put
import kotlin.time.Clock

/**
 * 彩云天气 H5 接口客户端（与参考项目 `src/caiyun.ts` 行为一致）。
 *
 * 请求流程（来自抓包）：
 * 1. `POST {proxy}/api/ticket` 取临时 ticket；
 * 2. `POST {proxy}/api/?ticket=...`，body 为 `{"url":"https://api.caiyunapp.com/..."}`，
 *    目标 URL 中的 `<t1>` / `<t2.5>` 占位符由 H5 服务端替换为实际 token；
 * 3. 401/403 时清掉缓存的 ticket，重新取一次并重试；其余 HTTP 错误与 `status != ok` 直接抛 [WeatherException]。
 *
 * ticket 只保存在内存里，不落盘、不打印、不写日志。
 */
class CaiyunWeatherClient(
    private val http: HttpClient,
    private val proxyBaseUrl: String = DEFAULT_PROXY_BASE_URL,
    private val apiBaseUrl: String = DEFAULT_API_BASE_URL,
    private val webBaseUrl: String = DEFAULT_WEB_BASE_URL,
    private val userAgent: String = DEFAULT_USER_AGENT,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val nowSeconds: () -> Long = { Clock.System.now().epochSeconds },
) {
    private val ticketMutex = Mutex()
    private var cachedTicket: String? = null

    /** 天气 v2.5：16 天日预报、120 小时小时预报、预警；`begin` 默认取当前时间前一天（与 H5 抓包一致）。 */
    suspend fun getWeather(
        longitude: Double,
        latitude: Double,
        dailySteps: Int = 16,
        hourlySteps: Int = 120,
        alert: Boolean = true,
        begin: Long? = null,
    ): CaiyunWeatherResponse {
        validateCoordinates(longitude, latitude)
        requireAllowedHosts()
        val beginSeconds = begin ?: (nowSeconds() - ONE_DAY_SECONDS)
        val target = "$apiBaseUrl/v2.5/<t2.5>/${coordinate(longitude)},${coordinate(latitude)}/weather" +
            "?dailysteps=$dailySteps&hourlysteps=$hourlySteps&alert=$alert&begin=$beginSeconds"
        return fetchViaProxy(target)
    }

    /** 生活指数 v1：一次取 8 类 fields。 */
    suspend fun getLifeIndices(longitude: Double, latitude: Double): CaiyunLifeIndexResponse {
        validateCoordinates(longitude, latitude)
        requireAllowedHosts()
        val target = "$apiBaseUrl/v1/lifeindex/?token=<t1>" +
            "&lng=${coordinate(longitude)}&lat=${coordinate(latitude)}" +
            "&fields=${LIFE_INDEX_FIELDS.joinToString(",")}"
        return fetchViaProxy(target)
    }

    /**
     * 天气与生活指数并行请求：天气失败整体失败；生活指数失败时降级为空响应（不阻断主天气）。
     */
    suspend fun getWeatherReport(longitude: Double, latitude: Double): WeatherReport = coroutineScope {
        val weather = async { getWeather(longitude, latitude) }
        val life = async {
            try {
                getLifeIndices(longitude, latitude)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                CaiyunLifeIndexResponse(status = "unavailable")
            }
        }
        WeatherReport(weather.await(), life.await())
    }

    /**
     * 车辆限行 v1：走同一个 H5 ticket 代理转发（`POST https://h5.caiyunapp.com/api/?ticket=`），
     * 目标 URL 改为 **HTTPS**（抓包里官方 H5 用的是明文 `http://api.caiyunapp.com/...`，已整改）。
     * 直连模式需要真实 token，而 token 只由 H5 服务端在 `<t1>` 处注入，因此统一走代理通道。
     */
    suspend fun getVehicleLimit(longitude: Double, latitude: Double): CaiyunVehicleLimitResponse {
        validateCoordinates(longitude, latitude)
        requireAllowedHosts()
        val target = "$apiBaseUrl/v1/vehicle_limit" +
            "?lng=${coordinate(longitude)}&lat=${coordinate(latitude)}&token=<t1>"
        return fetchViaProxy(target)
    }

    /** 彩云坐标转区县名：参数顺序是「纬度,经度」，不走 ticket。 */
    suspend fun reverseGeocode(longitude: Double, latitude: Double): String {
        validateCoordinates(longitude, latitude)
        requireAllowedHosts()
        val target = "$webBaseUrl/fcgi-bin/v1/coord2text.py" +
            "?latlng=${coordinate(latitude)},${coordinate(longitude)}"
        WeatherOutboundHosts.requireAllowed(target)
        val response = send {
            http.get(target) {
                requestTimeout(timeoutMs)
                header(HttpHeaders.Accept, ContentType.Application.Json.toString())
                header(HttpHeaders.UserAgent, userAgent)
            }
        }
        val text = readBody(response)
        if (!response.status.isSuccess()) {
            throw WeatherException.Http(response.status.value, text, "彩云接口请求失败（HTTP ${response.status.value}）")
        }
        val root = parseObject(text)
        val status = root.stringOrNull("status") ?: "unknown"
        val address = root.stringOrNull("address")
        if (status != "ok" || address == null) {
            throw WeatherException.Api(status, "彩云坐标转区县名失败：$status")
        }
        return address.trim()
    }

    private suspend fun getTicket(forceRefresh: Boolean = false): String = ticketMutex.withLock {
        if (forceRefresh) cachedTicket = null
        cachedTicket ?: requestTicket().also { cachedTicket = it }
    }

    private suspend fun requestTicket(): String {
        WeatherOutboundHosts.requireAllowed("$proxyBaseUrl/api/ticket")
        val response = send {
            http.post("$proxyBaseUrl/api/ticket") {
                requestTimeout(timeoutMs)
                header(HttpHeaders.Accept, ContentType.Application.Json.toString())
                header(HttpHeaders.Origin, "https://caiyunapp.com")
                header(HttpHeaders.Referrer, "https://caiyunapp.com/")
                header(HttpHeaders.UserAgent, userAgent)
                header(X_REQUESTED_WITH, APP_REQUESTED_WITH)
            }
        }
        val text = readBody(response)
        if (!response.status.isSuccess()) {
            throw WeatherException.Http(response.status.value, text, "获取彩云 H5 ticket 失败（HTTP ${response.status.value}）")
        }
        val root = parseObject(text)
        val ticket = root.stringOrNull("ticket")
        if (ticket.isNullOrBlank()) {
            throw WeatherException.Api("invalid_ticket", "ticket 响应缺少 ticket 字段")
        }
        return ticket
    }

    private suspend inline fun <reified T> fetchViaProxy(target: String): T {
        val ticket = getTicket()
        return try {
            postToProxy<T>(ticket, target)
        } catch (error: WeatherException.Http) {
            if (error.status == 401 || error.status == 403) {
                postToProxy<T>(getTicket(forceRefresh = true), target)
            } else {
                throw error
            }
        }
    }

    private suspend inline fun <reified T> postToProxy(ticket: String, target: String): T {
        val body = buildJsonObject { put("url", target) }.toString()
        val response = send {
            http.post("$proxyBaseUrl/api/?ticket=${ticket.encodeURLParameter()}") {
                requestTimeout(timeoutMs)
                header(HttpHeaders.Accept, ContentType.Application.Json.toString())
                header(HttpHeaders.ContentType, "application/json;charset=utf-8")
                header(HttpHeaders.Origin, proxyBaseUrl)
                header(HttpHeaders.Referrer, "https://h5.caiyunapp.com/h5?source=trackr")
                header(HttpHeaders.UserAgent, userAgent)
                header(X_REQUESTED_WITH, APP_REQUESTED_WITH)
                header(HttpHeaders.Cookie, "ticket=$ticket")
                setBody(body)
            }
        }
        val text = readBody(response)
        if (!response.status.isSuccess()) {
            throw WeatherException.Http(response.status.value, text, "彩云 API 请求失败（HTTP ${response.status.value}）")
        }
        val root = parseObject(text)
        val status = root.stringOrNull("status") ?: "unknown"
        if (status != "ok") {
            throw WeatherException.Api(status, "彩云 API 返回失败：$status")
        }
        return try {
            WeatherJson.decodeFromJsonElement<T>(root)
        } catch (error: SerializationException) {
            throw WeatherException.InvalidResponse()
        } catch (error: IllegalArgumentException) {
            throw WeatherException.InvalidResponse()
        }
    }

    private suspend fun send(block: suspend () -> HttpResponse): HttpResponse = try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (error: WeatherException) {
        throw error
    } catch (error: Throwable) {
        throw WeatherException.Network(error)
    }

    private suspend fun readBody(response: HttpResponse): String = try {
        response.bodyAsText()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        throw WeatherException.Network(error)
    }

    private fun parseObject(text: String): JsonObject {
        val element = try {
            WeatherJson.parseToJsonElement(text)
        } catch (error: SerializationException) {
            throw WeatherException.Api("invalid_json", "彩云接口返回了非 JSON 响应")
        } catch (error: IllegalArgumentException) {
            throw WeatherException.Api("invalid_json", "彩云接口返回了非 JSON 响应")
        }
        return element as? JsonObject
            ?: throw WeatherException.Api("invalid_json", "彩云接口返回了非 JSON 响应")
    }

    private fun JsonObject.stringOrNull(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    /** 三个基址都必须在天气域名白名单内，否则在发请求前就拒绝（防广告 / 埋点域名回流）。 */
    private fun requireAllowedHosts() {
        WeatherOutboundHosts.requireAllowed(proxyBaseUrl)
        WeatherOutboundHosts.requireAllowed(apiBaseUrl)
    }

    private fun validateCoordinates(longitude: Double, latitude: Double) {
        require(longitude.isFinite() && longitude in -180.0..180.0) { "经度不合法：$longitude" }
        require(latitude.isFinite() && latitude in -90.0..90.0) { "纬度不合法：$latitude" }
    }

    companion object {
        const val DEFAULT_PROXY_BASE_URL = "https://h5.caiyunapp.com"
        const val DEFAULT_API_BASE_URL = "https://api.caiyunapp.com"
        const val DEFAULT_WEB_BASE_URL = "https://caiyunapp.com"
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; 23078RKD5C Build/TP1A.220624.014; wv) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/146.0.7680.119 Mobile Safari/537.36"
        const val DEFAULT_TIMEOUT_MS = 15_000L
        const val APP_REQUESTED_WITH = "com.trackr.app"
        const val X_REQUESTED_WITH = "x-requested-with"
        private const val ONE_DAY_SECONDS = 86_400L

        /** JS 数字转字符串的等价写法：整数不带 `.0`，用于拼接接口 URL 中的坐标。 */
        fun coordinate(value: Double): String =
            if (value.isFinite() && value == value.toLong().toDouble()) value.toLong().toString() else value.toString()
    }
}

/** 给 `HttpRequestBuilder` 设单请求超时（依赖客户端已安装 HttpTimeout 插件）。 */
private fun io.ktor.client.request.HttpRequestBuilder.requestTimeout(millis: Long) {
    timeout { requestTimeoutMillis = millis }
}
