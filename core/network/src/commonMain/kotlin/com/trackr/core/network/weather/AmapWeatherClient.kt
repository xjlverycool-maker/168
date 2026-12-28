package com.trackr.core.network.weather

import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 高德 Web 服务客户端（逆地理编码 + 坐标转换），对应参考项目 `src/amap.ts`。
 *
 * key / jscode 由调用方通过 lambda 提供（来自环境变量 / 本机设置），不写进源码。
 * 抓包里的高德 key 已确认失效（INVALID_USER_SCODE），不可复用。
 */
class AmapWeatherClient(
    private val http: HttpClient,
    private val keyProvider: () -> String,
    private val jscodeProvider: () -> String = { "" },
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
) {
    val isConfigured: Boolean get() = keyProvider().isNotBlank()

    /** 逆地理编码：坐标应为高德/GCJ-02。 */
    suspend fun regeo(
        longitude: Double,
        latitude: Double,
        extensions: String = "base",
        radius: Int? = null,
        language: String = "zh_cn",
    ): AmapRegeoResult {
        validateCoordinates(longitude, latitude)
        val params = buildList {
            add("key" to requireKey())
            add("s" to "rsv3")
            add("language" to language)
            add("location" to "${CaiyunWeatherClient.coordinate(longitude)},${CaiyunWeatherClient.coordinate(latitude)}")
            add("extensions" to if (extensions == "all") "all" else "base")
            add("output" to "json")
            radius?.let { add("radius" to it.toString()) }
            appendJscode(this)
        }
        val root = request(buildUrl("/v3/geocode/regeo", params))
        val regeocode = root["regeocode"] as? JsonObject
        val formatted = regeocode?.stringOrNull("formatted_address")
        val component = regeocode?.get("addressComponent") as? JsonObject
        val city = firstText(component?.get("city"))
            ?: firstText(component?.get("province"))
            ?: firstText(component?.get("township"))
        val address = firstText(component?.get("district"))
            ?: firstText(component?.get("city"))
            ?: firstText(component?.get("province"))
            ?: formatted?.takeIf { it.isNotBlank() }
            ?: ""
        return AmapRegeoResult(
            address = address,
            formattedAddress = formatted?.takeIf { it.isNotBlank() },
            cityName = city,
            adcode = firstText(component?.get("adcode")),
        )
    }

    /** GPS / mapbar / baidu 坐标转高德坐标。 */
    suspend fun convertCoordinates(
        longitude: Double,
        latitude: Double,
        coordsys: String = "gps",
    ): List<AmapCoordinate> {
        validateCoordinates(longitude, latitude)
        val params = buildList {
            add("key" to requireKey())
            add("s" to "rsv3")
            add("locations" to "${CaiyunWeatherClient.coordinate(longitude)},${CaiyunWeatherClient.coordinate(latitude)}")
            add("coordsys" to if (coordsys == "mapbar" || coordsys == "baidu") coordsys else "gps")
            add("output" to "json")
            appendJscode(this)
        }
        val root = request(buildUrl("/v3/assistant/coordinate/convert", params))
        return parseAmapLocations(root.stringOrNull("locations"))
    }

    private fun requireKey(): String {
        val key = keyProvider().trim()
        if (key.isBlank()) throw WeatherException.Configuration("未配置高德 Web 服务 key（AMAP_KEY）")
        return key
    }

    private fun appendJscode(list: MutableList<Pair<String, String>>) {
        val jscode = jscodeProvider().trim()
        if (jscode.isNotBlank()) list.add("jscode" to jscode)
    }

    private fun buildUrl(path: String, params: List<Pair<String, String>>): String {
        val builder = URLBuilder(baseUrl.trimEnd('/') + path)
        params.forEach { (name, value) -> builder.parameters.append(name, value) }
        return builder.buildString()
    }

    private suspend fun request(url: String): JsonObject {
        val response: HttpResponse = try {
            http.get(url) {
                timeout { requestTimeoutMillis = timeoutMs }
                header(HttpHeaders.Accept, ContentType.Application.Json.toString())
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: WeatherException) {
            throw error
        } catch (error: Throwable) {
            throw WeatherException.Network(error)
        }
        val text = try {
            response.bodyAsText()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            throw WeatherException.Network(error)
        }
        if (!response.status.isSuccess()) {
            throw WeatherException.Http(response.status.value, text, "高德接口请求失败（HTTP ${response.status.value}）")
        }
        // Json 配置开启了宽松解析，未加引号的纯文本也会被当成 JsonPrimitive，这里先挡掉非对象响应。
        val trimmed = text.trim()
        if (!trimmed.startsWith("{")) {
            throw WeatherException.Api("invalid_json", "高德接口返回了非 JSON 响应")
        }
        val element = try {
            WeatherJson.parseToJsonElement(trimmed)
        } catch (error: SerializationException) {
            throw WeatherException.Api("invalid_json", "高德接口返回了非 JSON 响应")
        } catch (error: IllegalArgumentException) {
            throw WeatherException.Api("invalid_json", "高德接口返回了非 JSON 响应")
        }
        val root = element as? JsonObject
            ?: throw WeatherException.Api("invalid_response", "高德接口返回格式不正确")
        val status = root.stringOrNull("status")
            ?: throw WeatherException.Api("invalid_response", "高德接口返回格式不正确")
        if (status != "1") {
            val info = root.stringOrNull("info") ?: "unknown"
            val infocode = root.stringOrNull("infocode") ?: ""
            throw WeatherException.Api(info, "高德接口返回失败：$info${if (infocode.isNotBlank()) "（$infocode）" else ""}")
        }
        return root
    }

    private fun JsonObject.stringOrNull(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private fun firstText(value: Any?): String? = when (value) {
        is JsonPrimitive -> if (value.isString) value.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } else null
        is JsonArray -> value.asSequence()
            .filterIsInstance<JsonPrimitive>()
            .mapNotNull { it.contentOrNull?.trim() }
            .firstOrNull { it.isNotEmpty() }
        else -> null
    }

    private fun validateCoordinates(longitude: Double, latitude: Double) {
        require(longitude.isFinite() && longitude in -180.0..180.0) { "经度不合法：$longitude" }
        require(latitude.isFinite() && latitude in -90.0..90.0) { "纬度不合法：$latitude" }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://restapi.amap.com"
        const val DEFAULT_TIMEOUT_MS = 15_000L

        /** 解析高德坐标转换返回的 `lng,lat;lng,lat` 列表。 */
        fun parseAmapLocations(value: String?): List<AmapCoordinate> {
            if (value.isNullOrBlank()) return emptyList()
            return value.split(';').mapNotNull { part ->
                val pieces = part.split(',')
                if (pieces.size != 2) return@mapNotNull null
                val longitude = pieces[0].trim().toDoubleOrNull() ?: return@mapNotNull null
                val latitude = pieces[1].trim().toDoubleOrNull() ?: return@mapNotNull null
                if (!longitude.isFinite() || !latitude.isFinite()) return@mapNotNull null
                AmapCoordinate(longitude, latitude)
            }
        }
    }
}
