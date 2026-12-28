package com.trackr.core.network.weather

import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.encodeURLParameter
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

/**
 * Starplucker 只读地理编码客户端（纯 HTTPS + 零鉴权，不走彩云 ticket 代理）：
 *
 * - 正向地理编码：`GET https://starplucker.cyapi.cn/v3/geo/geocode?query={keyword}&limit=5&lang=zh_CN`
 *   返回 `{"items":[{"name":"滴道区","latitude":45.349068,"longitude":130.844193}]}`；
 * - 逆向地理编码：`GET https://starplucker.cyapi.cn/v3/geo/reverse?latitude={lat}&longitude={lng}&lang=zh_CN`
 *   返回 `{"name":"滴道区","address":"黑龙江省 鸡西市 滴道区"}`。
 *
 * 每次请求前都经 [WeatherOutboundHosts.requireAllowed] 校验：只允许该域名的两个只读路径与 HTTPS，
 * 防止被改写到广告 / 埋点域名或明文 HTTP。失败统一抛 [WeatherException]，由调用方静默降级。
 */
class StarpluckerGeoClient(
    private val http: HttpClient,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val userAgent: String = CaiyunWeatherClient.DEFAULT_USER_AGENT,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
) {
    /** 正向地理编码：按关键词搜索候选区县（最多 [limit] 条，默认 5 条中文结果）。 */
    suspend fun geocode(
        keyword: String,
        limit: Int = DEFAULT_LIMIT,
        lang: String = DEFAULT_LANG,
    ): List<GeoPlace> {
        val trimmed = keyword.trim()
        require(trimmed.isNotEmpty()) { "地理编码关键词不能为空" }
        require(limit in 1..MAX_LIMIT) { "候选数量不合法：$limit" }
        val target = "$baseUrl/v3/geo/geocode" +
            "?query=${trimmed.encodeURLParameter()}&limit=$limit&lang=${lang.encodeURLParameter()}"
        val root = request(target)
        val response = try {
            WeatherJson.decodeFromJsonElement<GeoCodeResponse>(root)
        } catch (_: SerializationException) {
            throw WeatherException.InvalidResponse()
        } catch (_: IllegalArgumentException) {
            throw WeatherException.InvalidResponse()
        }
        return response.items.mapNotNull { item ->
            val name = item.name.trim()
            val lat = item.latitude ?: return@mapNotNull null
            val lng = item.longitude ?: return@mapNotNull null
            if (name.isEmpty() || !lat.isFinite() || !lng.isFinite()) return@mapNotNull null
            if (lat !in -90.0..90.0 || lng !in -180.0..180.0) return@mapNotNull null
            GeoPlace(name = name, address = item.address.trim(), latitude = lat, longitude = lng)
        }
    }

    /** 逆向地理编码：坐标 → 区县级地名（`name`）+ 完整地址（`address`）；两个字段都为空时返回 null。 */
    suspend fun reverse(
        longitude: Double,
        latitude: Double,
        lang: String = DEFAULT_LANG,
    ): GeoPlace? {
        validateCoordinates(longitude, latitude)
        val target = "$baseUrl/v3/geo/reverse" +
            "?latitude=${CaiyunWeatherClient.coordinate(latitude)}" +
            "&longitude=${CaiyunWeatherClient.coordinate(longitude)}&lang=${lang.encodeURLParameter()}"
        val root = request(target)
        val response = try {
            WeatherJson.decodeFromJsonElement<GeoReverseResponse>(root)
        } catch (_: SerializationException) {
            throw WeatherException.InvalidResponse()
        } catch (_: IllegalArgumentException) {
            throw WeatherException.InvalidResponse()
        }
        val name = response.name.trim()
        val address = response.address.trim()
        if (name.isEmpty() && address.isEmpty()) return null
        return GeoPlace(name = name.ifEmpty { address }, address = address)
    }

    private suspend fun request(target: String): JsonObject {
        WeatherOutboundHosts.requireAllowed(target)
        val response = send {
            http.get(target) {
                timeout { requestTimeoutMillis = timeoutMs }
                header(HttpHeaders.Accept, ContentType.Application.Json.toString())
                header(HttpHeaders.UserAgent, userAgent)
            }
        }
        val text = readBody(response)
        if (!response.status.isSuccess()) {
            throw WeatherException.Http(response.status.value, text, "地理编码请求失败（HTTP ${response.status.value}）")
        }
        val element = try {
            WeatherJson.parseToJsonElement(text)
        } catch (_: SerializationException) {
            throw WeatherException.Api("invalid_json", "地理编码接口返回了非 JSON 响应")
        } catch (_: IllegalArgumentException) {
            throw WeatherException.Api("invalid_json", "地理编码接口返回了非 JSON 响应")
        }
        return element as? JsonObject
            ?: throw WeatherException.Api("invalid_json", "地理编码接口返回了非 JSON 响应")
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

    private fun validateCoordinates(longitude: Double, latitude: Double) {
        require(longitude.isFinite() && longitude in -180.0..180.0) { "经度不合法：$longitude" }
        require(latitude.isFinite() && latitude in -90.0..90.0) { "纬度不合法：$latitude" }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://starplucker.cyapi.cn"
        const val DEFAULT_LIMIT = 5
        const val MAX_LIMIT = 20
        const val DEFAULT_LANG = "zh_CN"
        const val DEFAULT_TIMEOUT_MS = 10_000L
    }
}
