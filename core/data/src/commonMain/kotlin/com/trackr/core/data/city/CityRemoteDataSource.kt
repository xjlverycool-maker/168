package com.trackr.core.data.city

import com.trackr.core.model.CityDataEntry
import com.trackr.core.model.CityDataSourceInfo
import com.trackr.core.model.CityUpdateDefaults
import com.trackr.core.model.CustomSourceConfig
import com.trackr.core.model.CustomSourceMode
import com.trackr.core.model.ProvinceCityCatalog
import com.trackr.core.model.StandardCityCatalog
import com.trackr.core.model.TransitCity
import com.trackr.core.network.provider.ITransitProvider
import com.trackr.core.network.remote.common.NetworkErrors
import io.ktor.client.HttpClient
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.Url
import io.ktor.http.contentLength
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

/** 一次远端城市列表拉取的结果 */
sealed interface CityFetchResult {
    /** 拉取并解析成功（尚未做城市字段校验，由仓库校验后决定是否接受） */
    data class Success(val entries: List<CityDataEntry>, val sourceLabel: String) : CityFetchResult

    /** 当前没有配置可用的远端数据源 */
    data object NotConfigured : CityFetchResult

    /** 网络 / HTTP / JSON / 超时 / 大小超限等失败；[message] 已脱敏，不含令牌、签名、Cookie 或 URL query */
    data class Failure(val message: String) : CityFetchResult
}

/**
 * 远端城市数据源抽象。
 *
 * 当前实现 [ConfiguredCityRemoteDataSource] 复用项目现有配置（「我的 → 数据源」里的 [CustomSourceConfig]）：
 * - 标准协议 v1：与 `CustomTransitProvider` 同一个 `/v1/cities` 接口、同一个共享 Ktor [HttpClient]、
 *   同一个 HTTPS BaseUrl 与可选 `Authorization: Bearer <token>`；
 * - 本地 JSON 规则：复用 [ITransitProvider]（`RuleBasedTransitProvider`）的城市列表映射与域名白名单。
 *
 * 不硬编码任何抓包 URL、过期签名、密钥或 Cookie；UI 不允许任意指定远端地址。
 */
interface CityRemoteDataSource {
    /** 当前配置下发数据源的界面描述（已脱敏，绝不含令牌 / 签名 / Cookie） */
    fun sourceInfo(): CityDataSourceInfo

    /** 拉取远端城市列表；不抛异常（取消除外） */
    suspend fun fetchCities(): CityFetchResult
}

/**
 * 基于项目现有「数据源」配置的远端城市数据源实现。
 *
 * 响应体读取有 1 MiB 上限（先看 Content-Length，再边读边数），外层有 15 秒总超时（共享客户端另设 20 秒）。
 */
class ConfiguredCityRemoteDataSource(
    private val httpClient: HttpClient,
    private val configProvider: () -> CustomSourceConfig,
    /** 本地 JSON 规则模式下复用已有实现；未传时规则模式返回未配置 */
    private val ruleProvider: ITransitProvider? = null,
    private val ioJson: Json = Json { ignoreUnknownKeys = true; explicitNulls = false },
    /** 单次拉取总超时（默认 15 秒；测试可调小） */
    private val timeoutMillis: Long = CityUpdateDefaults.REQUEST_TIMEOUT_MILLIS
) : CityRemoteDataSource {

    override fun sourceInfo(): CityDataSourceInfo {
        val config = configProvider()
        if (!config.isConfigured) {
            return CityDataSourceInfo(
                configured = false,
                title = "未配置",
                detail = "请先在「我的 → 数据源」填写 HTTPS 服务地址或导入本地规则"
            )
        }
        return when (config.mode) {
            CustomSourceMode.PROTOCOL_V1 -> {
                val host = runCatching { Url(config.normalizedBaseUrl).host }.getOrNull().orEmpty()
                CityDataSourceInfo(
                    configured = host.isNotBlank(),
                    title = "Trackr 数据源协议 v1",
                    detail = if (host.isNotBlank()) "服务主机：$host" else "服务地址格式不正确"
                )
            }
            CustomSourceMode.LOCAL_RULE -> CityDataSourceInfo(
                configured = true,
                title = "本地 JSON 规则",
                detail = "规则：${config.ruleName.trim().ifBlank { config.ruleDigest.take(8).ifBlank { "未命名" } }}"
            )
        }
    }

    override suspend fun fetchCities(): CityFetchResult {
        val config = configProvider()
        if (!config.isConfigured) return CityFetchResult.NotConfigured
        return when (config.mode) {
            CustomSourceMode.PROTOCOL_V1 -> fetchProtocolV1(config)
            CustomSourceMode.LOCAL_RULE -> fetchLocalRule(config)
        }
    }

    private suspend fun fetchProtocolV1(config: CustomSourceConfig): CityFetchResult {
        val target = "${config.normalizedBaseUrl}/v1/cities"
        val parsedUrl = runCatching { Url(target) }.getOrNull()
            ?: return CityFetchResult.Failure("数据源地址格式不正确")
        val safeTarget = NetworkErrors.safeUrl(parsedUrl)
        return try {
            val result = withTimeout(timeoutMillis) {
                val response = httpClient.request(target) {
                    method = HttpMethod.Get
                    header(HttpHeaders.Accept, "application/json")
                    if (config.token.isNotBlank()) {
                        header(HttpHeaders.Authorization, "Bearer ${config.token.trim()}")
                    }
                }
                readResponse(response, safeTarget)
            }
            result
        } catch (t: TimeoutCancellationException) {
            CityFetchResult.Failure("请求超时，请检查网络后重试")
        } catch (ce: CancellationException) {
            currentCoroutineContext().ensureActive()
            CityFetchResult.Failure("请求已取消")
        } catch (e: Exception) {
            failureOf(e, safeTarget)
        }
    }

    private suspend fun readResponse(response: HttpResponse, safeTarget: String): CityFetchResult {
        val status = response.status.value
        if (status !in 200..299) {
            return CityFetchResult.Failure("远端数据源返回 HTTP $status（$safeTarget）")
        }
        val declared = response.contentLength()
        if (declared != null && declared > CityUpdateDefaults.MAX_RESPONSE_BYTES) {
            return CityFetchResult.Failure(
                "远端城市数据超过 ${CityUpdateDefaults.MAX_RESPONSE_BYTES / 1024} KB 上限（$safeTarget）"
            )
        }
        val text = try {
            readBoundedUtf8(response.bodyAsChannel(), CityUpdateDefaults.MAX_RESPONSE_BYTES, safeTarget)
        } catch (ce: CancellationException) {
            currentCoroutineContext().ensureActive()
            throw ce
        } catch (e: Exception) {
            return failureOf(e, safeTarget)
        }
        if (text.isBlank()) return CityFetchResult.Failure("远端数据源返回了空响应（$safeTarget）")
        val entries = try {
            parseProtocolCityArray(text)
        } catch (e: Exception) {
            return CityFetchResult.Failure(e.message?.take(200) ?: "远端城市数据 JSON 解析失败")
        }
        val host = runCatching { Url(safeTarget).host }.getOrNull().orEmpty()
        return CityFetchResult.Success(
            entries = entries,
            sourceLabel = if (host.isNotBlank()) "Trackr 数据源协议 v1 · $host" else "Trackr 数据源协议 v1"
        )
    }

    private suspend fun fetchLocalRule(config: CustomSourceConfig): CityFetchResult {
        val provider = ruleProvider ?: return CityFetchResult.Failure("本地规则数据源不可用")
        val label = "本地规则 · ${config.ruleName.trim().ifBlank { config.ruleDigest.take(8).ifBlank { "未命名" } }}"
        return try {
            val cities = withTimeout(timeoutMillis) {
                provider.getSupportedCities()
            }
            CityFetchResult.Success(cities.map(::entryOf), label)
        } catch (t: TimeoutCancellationException) {
            CityFetchResult.Failure("请求超时，请检查网络后重试")
        } catch (ce: CancellationException) {
            currentCoroutineContext().ensureActive()
            CityFetchResult.Failure("请求已取消")
        } catch (e: Exception) {
            failureOf(e, "local-rule")
        }
    }

    /** 现有 TransitCity 转快照条目；缺坐标时用本地已知城市中心补全（不联网、不伪造） */
    private fun entryOf(city: TransitCity): CityDataEntry {
        val center = ProvinceCityCatalog.findCityCenterCoordinates(city.cityName)
        return CityDataEntry.from(city, center?.first, center?.second)
    }

    private fun failureOf(error: Throwable, safeTarget: String): CityFetchResult {
        if (error is TimeoutCancellationException || error is HttpRequestTimeoutException ||
            error is ConnectTimeoutException || error::class.simpleName == "SocketTimeoutException"
        ) {
            return CityFetchResult.Failure("请求超时，请检查网络后重试")
        }
        val sanitized = runCatching { NetworkErrors.sanitize(error, safeTarget).message }.getOrNull().orEmpty()
        val text = sanitized.ifBlank { "拉取城市数据失败，请稍后重试" }
            .replace(Regex("""(?i)bearer\s+\S+"""), "Bearer ***")
            .take(200)
        return CityFetchResult.Failure(text)
    }

    private suspend fun readBoundedUtf8(channel: ByteReadChannel, maxBytes: Int, safeTarget: String): String {
        var buf = ByteArray(minOf(maxBytes, 16 * 1024))
        var total = 0
        val chunk = ByteArray(8 * 1024)
        while (!channel.isClosedForRead) {
            val n = channel.readAvailable(chunk, 0, chunk.size)
            if (n < 0) break
            if (n == 0) {
                if (!channel.awaitContent()) break
                continue
            }
            if (total + n > maxBytes) {
                channel.cancel(null)
                throw IllegalStateException(
                    "远端城市数据超过 ${maxBytes / 1024} KB 上限（$safeTarget）"
                )
            }
            if (total + n > buf.size) {
                buf = buf.copyOf(minOf(maxBytes, maxOf(buf.size * 2, total + n)))
            }
            chunk.copyInto(buf, destinationOffset = total, startIndex = 0, endIndex = n)
            total += n
        }
        return buf.decodeToString(startIndex = 0, endIndex = total)
    }

    // ---- 协议 JSON 解析 ----

    /**
     * 解析 `/v1/cities` 响应数组：
     * - 字符串元素：6 位国标 adcode 简写；
     * - 对象元素：`cityId` / `cityName` / `pinyin` / `supportSubway` / `isHot` / `adcode`（或 `cityCode`）/
     *   `province` / `parentCity` / `logoUrl`，以及可选的 `lat`（`latitude`）/ `lng`（`longitude`）。
     */
    internal fun parseProtocolCityArray(text: String): List<CityDataEntry> {
        val root = try {
            ioJson.parseToJsonElement(text)
        } catch (e: Exception) {
            throw IllegalArgumentException("远端响应不是合法 JSON")
        }
        val array = root as? JsonArray ?: throw IllegalArgumentException("远端城市列表不是 JSON 数组")
        if (array.size > CityUpdateDefaults.MAX_CITIES * 2) {
            throw IllegalArgumentException("远端城市列表条数过多（${array.size}）")
        }
        return array.mapIndexed { index, element -> parseCityElement(element, index) }
    }

    private fun parseCityElement(element: JsonElement, index: Int): CityDataEntry {
        val position = "第 ${index + 1} 项"
        return when (element) {
            is JsonPrimitive -> {
                if (!element.isString) throw IllegalArgumentException("$position：不支持的 JSON 值")
                val adcode = element.content.trim()
                val std = StandardCityCatalog.findByAdcode(adcode)
                    ?: throw IllegalArgumentException("$position：未知行政区划码（$adcode）")
                val center = ProvinceCityCatalog.findCityCenterCoordinates(std.name)
                CityDataEntry(
                    cityId = adcode,
                    cityName = std.name,
                    pinyin = "",
                    supportSubway = false,
                    isHot = std.isHot,
                    cityCode = std.adcode,
                    province = std.province,
                    parentCity = std.parentCity,
                    logoUrl = null,
                    latitude = center?.first,
                    longitude = center?.second
                )
            }
            is JsonObject -> parseCityObject(element, position)
            else -> throw IllegalArgumentException("$position：不支持的 JSON 值")
        }
    }

    private fun parseCityObject(obj: JsonObject, position: String): CityDataEntry {
        val rawAdcode = obj.stringField("adcode", "cityCode")?.trim()?.takeIf { it.isNotEmpty() }
        val std = rawAdcode?.let { StandardCityCatalog.findByAdcode(it) }
        val rawName = obj.stringField("cityName", "name")?.trim().orEmpty()
        val cityName = rawName.ifBlank { std?.name.orEmpty() }
        val cityId = obj.stringField("cityId")?.trim().orEmpty().ifBlank {
            rawAdcode ?: cityName
        }
        val pinyin = obj.stringField("pinyin")?.trim().orEmpty()
        val supportSubway = obj.booleanField("supportSubway") ?: false
        val isHot = obj.booleanField("isHot", "hot") ?: false
        val rawProvince = obj.stringField("province")?.trim().orEmpty()
        val province = when {
            rawProvince.isNotEmpty() && rawProvince != "其他" -> rawProvince
            std != null -> std.province
            else -> ProvinceCityCatalog.inferProvince(cityName, rawAdcode)
        }
        val rawParent = obj.stringField("parentCity")?.trim()?.takeIf { it.isNotEmpty() }
        val parentCity = rawParent ?: std?.parentCity
        val logoUrl = obj.stringField("logoUrl")?.trim()?.takeIf { it.isNotEmpty() }
        var lat = obj.doubleField("lat", "latitude")
        var lng = obj.doubleField("lng", "longitude")
        if (lat == null && lng == null) {
            val center = ProvinceCityCatalog.findCityCenterCoordinates(cityName)
            if (center != null) {
                lat = center.first
                lng = center.second
            }
        }
        return CityDataEntry(
            cityId = cityId,
            cityName = cityName,
            pinyin = pinyin,
            supportSubway = supportSubway,
            isHot = isHot,
            cityCode = rawAdcode,
            province = province,
            parentCity = parentCity,
            logoUrl = logoUrl,
            latitude = lat,
            longitude = lng
        )
    }

    private fun JsonObject.stringField(vararg names: String): String? {
        for (name in names) {
            val element = this[name] ?: continue
            if (element is JsonNull) continue
            if (element is JsonPrimitive) {
                if (element.isString) return element.content
                return element.content
            }
            throw IllegalArgumentException("字段 $name 不是字符串")
        }
        return null
    }

    private fun JsonObject.booleanField(vararg names: String): Boolean? {
        for (name in names) {
            val element = this[name] ?: continue
            if (element is JsonNull) continue
            val primitive = element as? JsonPrimitive ?: throw IllegalArgumentException("字段 $name 不是布尔值")
            primitive.booleanOrNull?.let { return it }
            if (primitive.isString) {
                when (primitive.content.trim().lowercase()) {
                    "true", "1" -> return true
                    "false", "0" -> return false
                }
            }
            throw IllegalArgumentException("字段 $name 不是布尔值")
        }
        return null
    }

    private fun JsonObject.doubleField(vararg names: String): Double? {
        for (name in names) {
            val element = this[name] ?: continue
            if (element is JsonNull) continue
            val primitive = element as? JsonPrimitive ?: throw IllegalArgumentException("字段 $name 不是数字")
            val value = primitive.doubleOrNull ?: primitive.content.trim().toDoubleOrNull()
                ?: throw IllegalArgumentException("字段 $name 不是数字")
            return value
        }
        return null
    }
}
