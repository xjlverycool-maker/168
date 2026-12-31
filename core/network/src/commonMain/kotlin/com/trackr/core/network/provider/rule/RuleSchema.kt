package com.trackr.core.network.provider.rule

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 本地声明式 JSON 规则数据源 Schema（v1，见 docs/rule-schema-v1.md）。
 *
 * 所有模型均位于 `:core:network` 的 `commonMain`，Android / iOS 共享同一套纯 Kotlin 解释器，
 * 不执行任何脚本代码。
 */
@Serializable
data class RuleDocument(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val name: String = "",
    val description: String = "",
    val baseUrl: String = "",
    val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    val coordSystem: RuleCoordSystem = RuleCoordSystem(),
    val defaultHeaders: Map<String, String> = emptyMap(),
    /** 所有请求的公共部分，各端点的 `request` 只写和它不同的地方（合并规则见 [RequestDefaults]） */
    val defaultRequest: RequestDefaults? = null,
    val capabilities: RuleCapabilities? = null,
    /** 城市图标等静态图片的域名白名单（必须是 https 静态 host，导入确认时一并列出） */
    val assetHosts: List<String> = emptyList(),
    val endpoints: RuleEndpoints
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        /**
         * 兼容的规则 Schema 版本：
         * - v1：公交查询端点（cities / search / line / stop / nearby ...）；
         * - v2：在 v1 基础上增加可选的能力声明与 `endpoints.discovery`（发现页异构信息流）。
         * 旧版本 App 导入 v2 规则会因版本号不认识而拒绝，不会半解析。
         */
        val SUPPORTED_SCHEMA_VERSIONS: Set<Int> = setOf(1, 2)
        const val DISCOVERY_SCHEMA_VERSION = 2
        const val MIN_TIMEOUT_MS = 3_000L
        const val DEFAULT_TIMEOUT_MS = 15_000L
        const val MAX_TIMEOUT_MS = 20_000L
    }
}

@Serializable(with = CoordSystemTypeSerializer::class)
enum class CoordSystemType {
    WGS84,
    GCJ02,
    BD09;

    companion object {
        fun parse(raw: String?): CoordSystemType? {
            val normalized = raw?.trim()?.uppercase()?.replace("-", "")?.replace("_", "") ?: return null
            return when (normalized) {
                "WGS84" -> WGS84
                "GCJ02" -> GCJ02
                "BD09" -> BD09
                else -> null
            }
        }
    }
}

internal object CoordSystemTypeSerializer : KSerializer<CoordSystemType> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("com.trackr.core.network.provider.rule.CoordSystemType", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: CoordSystemType) = encoder.encodeString(value.name)

    override fun deserialize(decoder: Decoder): CoordSystemType {
        val raw = decoder.decodeString()
        return CoordSystemType.parse(raw)
            ?: throw IllegalArgumentException("不支持的坐标系：$raw（仅支持 WGS84 / GCJ02 / BD09）")
    }
}

@Serializable
data class RuleCoordSystem(
    val request: CoordSystemType = CoordSystemType.WGS84,
    val response: CoordSystemType = CoordSystemType.WGS84
)

@Serializable
data class RuleCapabilities(
    val nearby: Boolean? = null,
    val geocode: Boolean? = null,
    val timetable: Boolean? = null,
    val stopDetailIncludesBuses: Boolean? = null,
    val listAllLines: Boolean? = null,
    /** 发现页（`endpoints.discovery`）是否可用；不写时按是否配置了 discovery 端点推断 */
    val discovery: Boolean? = null,
    /** 是否提供线路拟合轨迹（`endpoints.line.polyline`）；不写时按是否配置了 polyline 推断 */
    val polyline: Boolean? = null,
    /** 是否提供站间路况（`endpoints.line.busesRequest.trafficSegments`）；不写时按是否配置推断 */
    val trafficSegments: Boolean? = null,
    /** 是否支持换乘算路（`endpoints.transfer`）；不写时按是否配置推断 */
    val transfer: Boolean? = null,
    /** 是否支持换乘方案批量实时到站（`endpoints.batchRealtime`）；不写时按是否配置推断 */
    val batchRealtime: Boolean? = null
)

/** 结合端点配置与可选显式声明算出的有效能力集合 */
data class RuleEffectiveCapabilities(
    val nearby: Boolean,
    val geocode: Boolean,
    val timetable: Boolean,
    val stopDetailIncludesBuses: Boolean,
    val listAllLines: Boolean,
    val discovery: Boolean = false,
    val polyline: Boolean = false,
    val trafficSegments: Boolean = false,
    val transfer: Boolean = false,
    val batchRealtime: Boolean = false
)

@Serializable
data class RuleEndpoints(
    val cities: CitiesEndpoint,
    val search: SearchEndpoint,
    val line: LineEndpoint,
    val stop: StopEndpoint,
    val nearby: NearbyEndpoint? = null,
    val geocode: GeocodeEndpoint? = null,
    val timetable: TimetableEndpoint? = null,
    val lines: LinesEndpoint? = null,
    /** 首页公告（数据源有时才显示入口） */
    val notice: NoticeEndpoint? = null,
    /** 首页标题旁的天气小字 */
    val weather: WeatherEndpoint? = null,
    /** 发现页异构信息流（schemaVersion 2 起支持；无此端点时发现页走内置接口） */
    val discovery: DiscoveryEndpoint? = null,
    /** 换乘算路端点（schemaVersion 2 起支持；可选，复用本规则的请求与响应预处理管线） */
    val transfer: TransferEndpoint? = null,
    /** 换乘方案实时到站端点（schemaVersion 2 起支持；可选，不得携带用户坐标） */
    val batchRealtime: BatchRealtimeEndpoint? = null,
    /** 地铁线路识别色实时端点（可选；先取版本入口，再按返回地址取线路色数据） */
    val metroLineColors: MetroLineColorsEndpoint? = null
)

@Serializable
data class RuleRequest(
    /** `GET` / `POST`；不写时取 `defaultRequest.method`，再没有就是 `GET` */
    val method: String? = null,
    /** 不写时取 `defaultRequest.url` */
    val url: String = "",
    val headers: Map<String, String> = emptyMap(),
    /**
     * 查询参数：名字 → 模板。渲染后由引擎做 URL 编码，拼到 [url] 后面（已有 `?` 时用 `&` 接上）。
     * 值里不要再写 `|url`。
     */
    val query: Map<String, String> = emptyMap(),
    /**
     * 表单体（仅 POST）：名字 → 模板，渲染后由引擎编码成 `a=1&b=2`，
     * 默认 `Content-Type: application/x-www-form-urlencoded`。不能和 [body] 同时写。
     */
    val form: Map<String, String> = emptyMap(),
    val body: String? = null,
    /** 不写时：有 [form] 用表单类型，否则 `application/json` */
    val contentType: String? = null,
    /** 显式忽略 `defaultRequest.successCheck`（用于响应结构与默认约定不同的独立端点） */
    val skipDefaultSuccessCheck: Boolean = false,
    val successCheck: SuccessCheck? = null,
    /**
     * 本请求的计算变量：名字 → 模板，按书写顺序渲染，后面的可以引用前面的。
     * 用法如签名：`"vars": {"signSrc": "lineId={{lineId}}salt"}`，再在 URL 里写 `{{signSrc|md5}}`。
     */
    val vars: Map<String, String> = emptyMap(),
    /**
     * 响应预处理，按顺序执行：`extract` 在解析 JSON 之前处理原始文本，`decode` 在 [successCheck] 之后
     * 把某个字段解码 / 解密成新的响应根节点。所有 `extract` 必须写在 `decode` 前面。
     */
    val response: List<ResponseStep>? = null
)

/**
 * 顶层 `defaultRequest`：每个端点请求的公共部分。合并规则：
 * - `method`、`url`、`contentType`、`successCheck`：请求没写时用这里的；
 * - `headers`、`query`、`vars`：这里的在前，请求里同名的覆盖；
 * - `form`：只合进 POST 请求，且请求自己写了 `body` 时不合；
 * - `response`：请求没写（不是写了空数组）时用这里的，写 `[]` 表示这个请求不做预处理。
 */
@Serializable
data class RequestDefaults(
    val method: String? = null,
    val url: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val query: Map<String, String> = emptyMap(),
    val form: Map<String, String> = emptyMap(),
    val contentType: String? = null,
    val successCheck: SuccessCheck? = null,
    val vars: Map<String, String> = emptyMap(),
    val response: List<ResponseStep>? = null,
    /**
     * 可选会话预热地址（支持 `{{baseUrl}}` 等变量）：规则写了它时，引擎在首次数据请求前先 `GET` 一次
     * 该地址（携带 Cookie 会话）；后续请求收到 200 但响应体不是合法 JSON（会话过期）时，
     * 自动重置预热状态、重新预热并重试当前请求一次。
     */
    val warmupUrl: String? = null
)

internal const val FORM_CONTENT_TYPE = "application/x-www-form-urlencoded"

/** 把 [RequestDefaults] 合进一个请求，得到 method / contentType 都已确定的请求 */
internal fun RuleRequest.withDefaults(d: RequestDefaults?): RuleRequest {
    val effMethod = (method ?: d?.method ?: "GET").trim().uppercase()
    val effForm = if (d != null && effMethod == "POST" && body == null) d.form + form else form
    return copy(
        method = effMethod,
        url = url.ifBlank { d?.url.orEmpty() },
        headers = if (d == null) headers else d.headers + headers,
        query = if (d == null) query else d.query + query,
        form = effForm,
            contentType = contentType ?: d?.contentType ?: if (effForm.isNotEmpty()) FORM_CONTENT_TYPE else "application/json",
            successCheck = if (skipDefaultSuccessCheck) null else (successCheck ?: d?.successCheck),
        vars = if (d == null) vars else d.vars + vars,
        response = response ?: d?.response ?: emptyList()
    )
}

/** 把顶层默认请求合进全部端点请求（导入校验前做，校验和运行时看到的都是合并后的请求） */
internal fun RuleDocument.withRequestDefaults(): RuleDocument {
    val d = defaultRequest
    fun RuleRequest.m() = withDefaults(d)
    val e = endpoints
    return copy(
        endpoints = e.copy(
            cities = e.cities.copy(request = e.cities.request?.m()),
            search = e.search.copy(
                request = e.search.request.m(),
                stopsRequest = e.search.stopsRequest?.let { it.copy(request = it.request.m()) }
            ),
            line = e.line.copy(
                request = e.line.request.m(),
                busesRequest = e.line.busesRequest?.let { it.copy(request = it.request.m()) },
                polylineRequest = e.line.polylineRequest?.let { it.copy(request = it.request.m()) }
            ),
            stop = e.stop.copy(request = e.stop.request.m()),
            nearby = e.nearby?.let { it.copy(request = it.request.m()) },
            geocode = e.geocode?.let { it.copy(request = it.request.m()) },
            timetable = e.timetable?.let { it.copy(request = it.request.m()) },
            lines = e.lines?.let { it.copy(request = it.request.m()) },
            notice = e.notice?.let { it.copy(request = it.request.m()) },
            weather = e.weather?.let { it.copy(request = it.request.m()) },
            discovery = e.discovery?.let { it.copy(request = it.request.m()) },
            transfer = e.transfer?.let { it.copy(request = it.request.m()) },
            batchRealtime = e.batchRealtime?.let { it.copy(request = it.request.m()) },
            metroLineColors = e.metroLineColors?.let {
                it.copy(request = it.request.m(), dataRequest = it.dataRequest.m())
            }
        )
    )
}

/** 一个响应预处理步骤，`extract` 和 `decode` 二选一 */
@Serializable
data class ResponseStep(
    val extract: ExtractStep? = null,
    val decode: DecodeStep? = null
)

/** 剥掉响应文本外层的前后缀：开始标记（after / afterLast）和结束标记（before / beforeLast）各最多一个 */
@Serializable
data class ExtractStep(
    val after: String? = null,
    val afterLast: String? = null,
    val before: String? = null,
    val beforeLast: String? = null
)

/**
 * 取 [path] 处的字符串，按 [steps] 依次变换，结果作为新的响应根节点。
 * 步骤：`"base64"`、`"hex"`、`"utf8"`、`"json"`（必须是最后一步）或
 * `{"aes": {"mode": "ECB|CBC", "key": "...", "keyEncoding": "utf8|hex|base64", "iv": "...", "ivEncoding": "..."}}`。
 */
@Serializable
data class DecodeStep(
    val path: String,
    val steps: List<JsonElement> = emptyList()
)

@Serializable
data class SuccessCheck(
    val path: String,
    val equals: String,
    val messagePath: String? = null
)

/**
 * 字段映射规则：JSON 中支持简写字符串 `"$.name"` 或完整对象 `{"path": ["$.a", "$.b"], ...}`。
 */
@Serializable(with = FieldRuleSerializer::class)
data class FieldRule(
    val paths: List<String> = emptyList(),
    val default: JsonPrimitive? = null,
    val scale: Double? = null,
    val offset: Double? = null,
    val split: String? = null,
    val index: Int? = null,
    val equals: String? = null,
    val trueValues: List<String> = emptyList(),
    val valueMap: Map<String, String> = emptyMap(),
    val template: String? = null,
    /**
     * 从取到的文字里只取第几个数字（从 0 数，负数从后数），如「2分钟/480米」取 0 得 `2`、取 1 得 `480`。
     * 在 path / template / split 之后、valueMap 之前做；文字里没有这么多数字时按没取到处理，走 default。
     */
    val numberAt: Int? = null
)

internal object FieldRuleSerializer : KSerializer<FieldRule> {
    override val descriptor: SerialDescriptor = JsonElement.serializer().descriptor

    override fun deserialize(decoder: Decoder): FieldRule {
        val jsonDecoder = decoder as? JsonDecoder
            ?: throw IllegalStateException("FieldRuleSerializer 仅支持 JSON")
        return when (val element = jsonDecoder.decodeJsonElement()) {
            is JsonPrimitive -> {
                if (!element.isString) throw IllegalArgumentException("字段映射简写必须是 JSONPath 字符串")
                FieldRule(paths = listOf(element.content))
            }
            is JsonObject -> {
                val paths = when (val p = element["path"]) {
                    null, is JsonNull -> emptyList()
                    is JsonPrimitive -> if (p.isString) listOf(p.content) else emptyList()
                    is JsonArray -> p.mapNotNull { (it as? JsonPrimitive)?.takeIf { prim -> prim.isString }?.content }
                    else -> throw IllegalArgumentException("FieldRule.path 必须是字符串或字符串数组")
                }
                val defaultPrim = (element["default"] as? JsonPrimitive)?.takeUnless { it is JsonNull }
                val scale = (element["scale"] as? JsonPrimitive)?.doubleOrNull
                val offset = (element["offset"] as? JsonPrimitive)?.doubleOrNull
                val split = (element["split"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                val index = (element["index"] as? JsonPrimitive)?.intOrNull
                val equals = (element["equals"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content
                val trueValues = (element["trueValues"] as? JsonArray)?.mapNotNull {
                    (it as? JsonPrimitive)?.takeUnless { prim -> prim is JsonNull }?.content
                }.orEmpty()
                val valueMap = (element["valueMap"] as? JsonObject)?.mapNotNull { (k, v) ->
                    val prim = (v as? JsonPrimitive)?.takeUnless { it is JsonNull } ?: return@mapNotNull null
                    k to prim.content
                }?.toMap().orEmpty()
                val template = (element["template"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                val numberAt = (element["numberAt"] as? JsonPrimitive)?.intOrNull
                FieldRule(
                    paths = paths,
                    default = defaultPrim,
                    scale = scale,
                    offset = offset,
                    split = split,
                    index = index,
                    equals = equals,
                    trueValues = trueValues,
                    valueMap = valueMap,
                    template = template,
                    numberAt = numberAt
                )
            }
            else -> throw IllegalArgumentException("字段映射必须是字符串或对象")
        }
    }

    override fun serialize(encoder: Encoder, value: FieldRule) {
        val jsonEncoder = encoder as? JsonEncoder
            ?: throw IllegalStateException("FieldRuleSerializer 仅支持 JSON")
        val isSimple = value.paths.size == 1 &&
            value.default == null &&
            value.scale == null &&
            value.offset == null &&
            value.split == null &&
            value.index == null &&
            value.equals == null &&
            value.trueValues.isEmpty() &&
            value.valueMap.isEmpty() &&
            value.template == null &&
            value.numberAt == null
        if (isSimple) {
            jsonEncoder.encodeJsonElement(JsonPrimitive(value.paths.first()))
            return
        }
        val obj = buildJsonObject {
            if (value.paths.size == 1) {
                put("path", value.paths.first())
            } else if (value.paths.size > 1) {
                put("path", JsonArray(value.paths.map(::JsonPrimitive)))
            }
            value.default?.let { put("default", it) }
            value.scale?.let { put("scale", it) }
            value.offset?.let { put("offset", it) }
            value.split?.let { put("split", it) }
            value.index?.let { put("index", it) }
            value.equals?.let { put("equals", it) }
            if (value.trueValues.isNotEmpty()) {
                put("trueValues", JsonArray(value.trueValues.map(::JsonPrimitive)))
            }
            if (value.valueMap.isNotEmpty()) {
                put("valueMap", JsonObject(value.valueMap.mapValues { JsonPrimitive(it.value) }))
            }
            value.template?.let { put("template", it) }
            value.numberAt?.let { put("numberAt", it) }
        }
        jsonEncoder.encodeJsonElement(obj)
    }
}

@Serializable
data class CitiesEndpoint(
    /** 本层的命名中间值：先按字段规则算出来，再给本层和下层的 `template` 用（见 docs/rule-schema-v1.md 3.2） */
    val vars: Map<String, FieldRule> = emptyMap(),
    val static: List<JsonElement> = emptyList(),
    val request: RuleRequest? = null,
    val itemsPath: String = "$[*]",
    val adcode: FieldRule? = null,
    val cityId: FieldRule? = null,
    val cityName: FieldRule? = null,
    val pinyin: FieldRule? = null,
    val province: FieldRule? = null,
    val parentCity: FieldRule? = null,
    val isHot: FieldRule? = null,
    val supportSubway: FieldRule? = null,
    /** 城市图标地址；域名必须在文档级 `assetHosts` 里声明 */
    val logoUrl: FieldRule? = null
)

@Serializable
data class DirectionMapping(
    /** 本层的命名中间值：先按字段规则算出来，再给本层和下层的 `template` 用（见 docs/rule-schema-v1.md 3.2） */
    val vars: Map<String, FieldRule> = emptyMap(),
    val lineId: FieldRule? = null,
    val name: FieldRule? = null,
    val lineNo: FieldRule? = null,
    val direction: FieldRule? = null,
    val startStop: FieldRule? = null,
    val endStop: FieldRule? = null,
    val firstTime: FieldRule? = null,
    val lastTime: FieldRule? = null,
    val price: FieldRule? = null
)

@Serializable
data class LinesListMapping(
    /** 本层的命名中间值：先按字段规则算出来，再给本层和下层的 `template` 用（见 docs/rule-schema-v1.md 3.2） */
    val vars: Map<String, FieldRule> = emptyMap(),
    /** `"flat"`（每项是一条方向，按线路名聚合）或 `"grouped"`（每项含 `directionsPath` 子数组） */
    val mode: String = "flat",
    val itemsPath: String,
    val directionsPath: String? = null,
    val name: FieldRule? = null,
    val lineNo: FieldRule? = null,
    val isSubway: FieldRule? = null,
    val lineId: FieldRule? = null,
    val direction: FieldRule? = null,
    val startStop: FieldRule? = null,
    val endStop: FieldRule? = null,
    val firstTime: FieldRule? = null,
    val lastTime: FieldRule? = null,
    val price: FieldRule? = null
)

@Serializable
data class SearchEndpoint(
    val request: RuleRequest,
    val lines: LinesListMapping,
    val stops: StopsListMapping? = null,
    /**
     * 搜站点要另发一个请求时写这里（线路和站点是两个接口）。和主请求并发，失败只影响站点结果；
     * 写了它就不能再写上面的 [stops]。
     */
    val stopsRequest: SearchStopsRequest? = null,
    /**
     * 接口不按关键字搜索（只能拉全量列表）时，在本地按关键字过滤：列出要匹配的字段，
     * 可选 `name`、`lineNo`、`startStop`、`endStop`。不区分大小写的包含匹配；站点按名称过滤。留空不过滤。
     */
    val keywordFilter: List<String> = emptyList()
) {
    companion object {
        val KEYWORD_FILTER_FIELDS = setOf("name", "lineNo", "startStop", "endStop")
    }
}

/** `search.stopsRequest`：搜站点的第二个请求，变量和主请求相同（`keyword`、`userLat` / `userLng`、`city.*`） */
@Serializable
data class SearchStopsRequest(
    val request: RuleRequest,
    val stops: StopsListMapping
)

@Serializable
data class LinesEndpoint(
    val request: RuleRequest,
    val lines: LinesListMapping
)

@Serializable
data class BusStopMapping(
    /** 按字段关联同一响应里的另一个数组，匹配上的元素里算出的值当作本层 vars 用（见 docs/rule-schema-v1.md 3.2） */
    val join: List<JoinRule> = emptyList(),
    /** 本层的命名中间值：先按字段规则算出来，再给本层和下层的 `template` 用（见 docs/rule-schema-v1.md 3.2） */
    val vars: Map<String, FieldRule> = emptyMap(),
    val itemsPath: String,
    val stopId: FieldRule? = null,
    val name: FieldRule,
    val order: FieldRule? = null,
    val lat: FieldRule? = null,
    val lng: FieldRule? = null,
    val physicalStId: FieldRule? = null,
    val namesakeStId: FieldRule? = null,
    val statusNote: FieldRule? = null,
    /** 站点在拟合轨迹（`endpoints.line.polyline`）上的落点下标；别名 `niheIndex` 同样接受 */
    val polylineIndex: FieldRule? = null,
    val niheIndex: FieldRule? = null
)

@Serializable
data class LiveBusMapping(
    /** 按字段关联同一响应里的另一个数组，匹配上的元素里算出的值当作本层 vars 用（见 docs/rule-schema-v1.md 3.2） */
    val join: List<JoinRule> = emptyList(),
    /** 本层的命名中间值：先按字段规则算出来，再给本层和下层的 `template` 用（见 docs/rule-schema-v1.md 3.2） */
    val vars: Map<String, FieldRule> = emptyMap(),
    val itemsPath: String,
    val busId: FieldRule? = null,
    val plateOrFleetNo: FieldRule? = null,
    val order: FieldRule? = null,
    /** 当接口用站点 ID 标识车辆位置时，配合 `orderResolve = "byStopId"` 反查 1-based 站序 */
    val currentStopId: FieldRule? = null,
    val isArrived: FieldRule? = null,
    val segmentProgress: FieldRule? = null,
    val lat: FieldRule? = null,
    val lng: FieldRule? = null,
    val etaSeconds: FieldRule? = null,
    val distanceToTargetMeters: FieldRule? = null,
    val expectedArrivalTimeText: FieldRule? = null,
    val capacityLevel: FieldRule? = null,
    val nextStopName: FieldRule? = null,
    /** 车头朝向角（度） */
    val angle: FieldRule? = null,
    /** 车辆在拟合轨迹上的落点下标；别名 `nihePointIndex` 同样接受 */
    val polylineIndex: FieldRule? = null,
    val nihePointIndex: FieldRule? = null,
    /**
     * 只用于站点的 `approachingBuses`：站序取不到（≤0）但有 ETA 或已到站的车也保留，`order` 记 0，
     * 页面只按时间显示。这种车没法拿来追踪，所以写了它 `capabilities.stopDetailIncludesBuses` 不能是 true
     * （「一起等」会改查线路详情）。默认 false：没有站序的车丢掉。
     */
    val keepWithoutOrder: Boolean = false
)

/**
 * 关联另一个数组：在响应根的 [itemsPath] 上按 [key] 建索引，当前元素按 [on] 算出的值去找，
 * 找到的那一项上按 [vars] 算出命名值，给当前元素的模板用。键比较前去掉首尾空白；同键多项取第一项。
 *
 * ```json
 * "join": [{
 *   "itemsPath": "$.etaList[*]", "key": "$.plate", "on": "$.busNo",
 *   "vars": { "etaMin": "$.minutes" }
 * }],
 * "etaSeconds": { "template": "{{etaMin}}", "scale": 60 }
 * ```
 */
@Serializable
data class JoinRule(
    val itemsPath: String,
    val key: FieldRule,
    val on: FieldRule,
    val vars: Map<String, FieldRule> = emptyMap()
)

@Serializable
data class LineBusesRequest(
    val request: RuleRequest,
    /** `"direct"`（直接读 order）| `"byStopId"`（按 currentStopId 匹配站表）| `"byCoord"`（按经纬度投影到站表） */
    val orderResolve: String = "direct",
    val buses: LiveBusMapping,
    /** 在车辆请求响应根上算出的命名中间值，给下面几个字段的模板用 */
    val vars: Map<String, FieldRule> = emptyMap(),
    /** 写了就从车辆请求的响应里读运营状态，覆盖主请求读到的 */
    val operatingState: FieldRule? = null,
    /** 写了就从车辆请求的响应里读状态说明，覆盖主请求读到的 */
    val statusDescription: FieldRule? = null,
    /** 写了就从车辆请求的响应里读起点预计发车时间（如 `$.planTime`），覆盖主请求读到的；车辆响应里没有（缺失或为空）时仍保留主请求读到的值 */
    val nextDepartureFromStart: FieldRule? = null,
    /** 站间路况（相邻轨迹点路段，按数组下标对应）；可选 */
    val trafficSegments: TrafficSegmentsMapping? = null,
    /** 服务端没给 ETA / 到站距离时的本地兜底估算；可选 */
    val fallbackEstimate: FallbackEstimateMapping? = null,
    /**
     * 真实站间距离数组（米）；数组元素为标量数字时 [SegmentValuesMapping.value] 留空对象 `{}`。
     * 与站表对齐：首项 0.0 且长度 = 站点数，或长度 = 站点数 - 1 均可。
     * 不写时回退读 [fallbackEstimate] 的 `segmentDistances`，两者都无则不提供站距。
     */
    val stopDistances: SegmentValuesMapping? = null
)

/**
 * 本地兜底估算：服务端没给 ETA（或到站距离）时，按车辆站序沿「站间距离数组」累加剩余里程，
 * 再结合「站间速度数组」估算到站耗时。只对 `1 ≤ 车辆站序 ≤ targetOrder` 的车辆生效，
 * 且不覆盖服务端已经给到的值。站间数组下标 `i` 对应「第 `i+1` 站 → 第 `i+2` 站」这一段：
 *
 * ```
 * 里程 = distanceToNextStop + Σ segmentDistances[o-1 .. target-2]
 * 耗时 = (未到站 ? distanceToNextStop / 速度[o-2] : 0)
 *      + Σ (segmentDistances[i] / 速度[i] + dwellSecondsPerStop)
 * ```
 *
 * `o` 是车辆站序（站表 `order`），`target` 是目标站序；已到站的车辆在 `i = o-1` 这一段不加停站耗时。
 * 里程与耗时分别计算：用到的任一下标越界、速度为 0 或缺失时只放弃对应的一项估算。
 */
@Serializable
data class FallbackEstimateMapping(
    /** 站间距离数组（米），每项按 [SegmentValuesMapping.value] 取数 */
    val segmentDistances: SegmentValuesMapping,
    /** 站间速度数组（米/分钟）；不写时复用 [LineBusesRequest.trafficSegments] 每项的速度 */
    val segmentSpeeds: SegmentValuesMapping? = null,
    /** 车辆到下一站的距离（米）；不写或取不到时按 0 算 */
    val distanceToNextStop: FieldRule? = null,
    /** 每停靠一站额外计入的秒数（如 30） */
    val dwellSecondsPerStop: Int = 0
)

/** 按 [itemsPath] 取出数组，每项按 [value] 取一个数值（站间距离 / 站间速度这类与站序对齐的数组） */
@Serializable
data class SegmentValuesMapping(
    val itemsPath: String,
    val value: FieldRule
)

/**
 * 拟合轨迹映射：响应里按 [itemsPath] 取出轨迹点数组，经纬度经 `coordSystem.response` 转 WGS-84。
 * 点名 `polyline` 在 `endpoints.line` 下。
 */
@Serializable
data class PolylineMapping(
    /** 本层的命名中间值：先按字段规则算出来，再给本层和下层模板用 */
    val vars: Map<String, FieldRule> = emptyMap(),
    val itemsPath: String,
    val lat: FieldRule,
    val lng: FieldRule
)

/**
 * 站间路况映射：响应里按 [itemsPath] 取出路段数组，每项对应轨迹上相邻两点之间的路段。
 * 拥堵等级字段兼容 `congestionLevel` 与 `congestionColor` 两种写法。
 */
@Serializable
data class TrafficSegmentsMapping(
    /** 本层的命名中间值：先按字段规则算出来，再给本层和下层模板用 */
    val vars: Map<String, FieldRule> = emptyMap(),
    val itemsPath: String,
    /** 拥堵等级：`green` / `orange` / `red`；别名 `congestionColor` 同样接受 */
    val congestionLevel: FieldRule? = null,
    val congestionColor: FieldRule? = null,
    /** 路段速度（米/分钟） */
    val speedMetersPerMin: FieldRule? = null
)

@Serializable
data class LineEndpoint(
    val request: RuleRequest,
    /** 从主请求响应提取给 `busesRequest` 使用的变量，模板中通过 `{{detail.<key>}}` 引用 */
    val extractVars: Map<String, String> = emptyMap(),
    /** 在主请求响应根上算出的命名中间值，给 `line` / `reverseDirection` / `operatingState` 等根级字段的模板用 */
    val vars: Map<String, FieldRule> = emptyMap(),
    val line: DirectionMapping? = null,
    val reverseDirection: DirectionMapping? = null,
    val operatingState: FieldRule? = null,
    val statusDescription: FieldRule? = null,
    val nextDepartureFromStart: FieldRule? = null,
    val targetOrder: FieldRule? = null,
    val stops: BusStopMapping,
    val buses: LiveBusMapping? = null,
    val busesOrderResolve: String = "direct",
    val busesRequest: LineBusesRequest? = null,
    /** 线路拟合轨迹；可选。轨迹和主请求在同一个响应里时写这里 */
    val polyline: PolylineMapping? = null,
    /**
     * 轨迹来自另一个请求时写这里（与主请求、`busesRequest` 并发），和 [polyline] 只能写一个。
     * 轨迹请求失败只丢轨迹，不影响线路、站表与车辆；`vars` 里可用 `{{detail.<key>}}` 引用主请求的 `extractVars`。
     */
    val polylineRequest: LinePolylineRequest? = null
)

/** 轨迹的第二个请求：`request` 的响应按 [polyline] 取出拟合轨迹点 */
@Serializable
data class LinePolylineRequest(
    val request: RuleRequest,
    val polyline: PolylineMapping
)

@Serializable
data class StopLineMapping(
    /** 本层的命名中间值：先按字段规则算出来，再给本层和下层的 `template` 用（见 docs/rule-schema-v1.md 3.2） */
    val vars: Map<String, FieldRule> = emptyMap(),
    val itemsPath: String,
    val line: DirectionMapping,
    val targetOrder: FieldRule? = null,
    val targetStopId: FieldRule? = null,
    val targetStopName: FieldRule? = null,
    val statusText: FieldRule? = null,
    /** 状态文字的第二行（`nextOperationTimeDesc`，如「末班 19:30」） */
    val statusDetail: FieldRule? = null,
    val preArrivalTime: FieldRule? = null,
    val approachingBuses: LiveBusMapping? = null
)

@Serializable
data class StopsListMapping(
    /** 按字段关联同一响应里的另一个数组，匹配上的元素里算出的值当作本层 vars 用（见 docs/rule-schema-v1.md 3.2） */
    val join: List<JoinRule> = emptyList(),
    /** 本层的命名中间值：先按字段规则算出来，再给本层和下层的 `template` 用（见 docs/rule-schema-v1.md 3.2） */
    val vars: Map<String, FieldRule> = emptyMap(),
    val itemsPath: String,
    val stopId: FieldRule? = null,
    val name: FieldRule,
    val distanceMeters: FieldRule? = null,
    val lat: FieldRule? = null,
    val lng: FieldRule? = null,
    val physicalStId: FieldRule? = null,
    val namesakeStId: FieldRule? = null,
    val isSubway: FieldRule? = null,
    val lines: StopLineMapping? = null
)

@Serializable
data class StopEndpoint(
    val request: RuleRequest,
    val stops: StopsListMapping
)

@Serializable
data class NearbyEndpoint(
    val request: RuleRequest,
    val stops: StopsListMapping,
    /**
     * 附近站接口只给站、不给经停线路时写 `true`：对返回的每个站（最多 `limit` 个、并发 ≤3）
     * 再调一次 `stop` 端点，拿它的经停线路补上；某个站补查失败就保持没有线路。
     * 已经映射出线路的站不再补查。
     */
    val fillLinesFromStop: Boolean = false
)

@Serializable
data class GeocodeEndpoint(
    /** 本层的命名中间值：先按字段规则算出来，再给本层和下层的 `template` 用（见 docs/rule-schema-v1.md 3.2） */
    val vars: Map<String, FieldRule> = emptyMap(),
    val request: RuleRequest,
    val city: FieldRule? = null,
    val district: FieldRule? = null
)

@Serializable
data class TimetableSegmentMapping(
    /** 本层的命名中间值：先按字段规则算出来，再给本层和下层的 `template` 用（见 docs/rule-schema-v1.md 3.2） */
    val vars: Map<String, FieldRule> = emptyMap(),
    val itemsPath: String,
    val fromTime: FieldRule? = null,
    val toTime: FieldRule? = null,
    val intervalMinutes: FieldRule? = null,
    val intervalTips: FieldRule? = null,
    val departuresPath: String? = null
)

@Serializable
data class TimetableEndpoint(
    /** 本层的命名中间值：先按字段规则算出来，再给本层和下层的 `template` 用（见 docs/rule-schema-v1.md 3.2） */
    val vars: Map<String, FieldRule> = emptyMap(),
    val request: RuleRequest,
    val nextDeparture: FieldRule? = null,
    val nextDepartureSource: FieldRule? = null,
    val todayDeparturesPath: String? = null,
    val yesterdayDeparturesPath: String? = null,
    val depDesc: FieldRule? = null,
    val segments: TimetableSegmentMapping? = null,
    /** 线路信息（票价、运营时间、里程等）：每项渲染为「标题 + 正文」，正文为空的不显示 */
    val summaries: TimetableSummaryMapping? = null,
    /** 下一班预计发车时刻（分组时刻表摘要卡） */
    val nextDepartureTime: FieldRule? = null,
    /** 是否计划时刻表（true = 计划时刻，false = 历史推算）；别名 `isSpecialPlan` 同样接受 */
    val isPlannedSchedule: FieldRule? = null,
    val isSpecialPlan: FieldRule? = null,
    /** 分组时刻表（高峰 / 平峰、工作日 / 节假日等） */
    val groups: TimetableGroupsMapping? = null
)

/** 分组时刻表：组列表及每组内的班次列表 */
@Serializable
data class TimetableGroupsMapping(
    /** 本层的命名中间值：先按字段规则算出来，再给本层和下层模板用 */
    val vars: Map<String, FieldRule> = emptyMap(),
    val itemsPath: String,
    val title: FieldRule? = null,
    /** 高峰标签：可直接给文本（如「早高峰」），也可给编码 `1`/`2`（引擎转为早高峰/晚高峰）；别名 `peakType` 同样接受 */
    val peakLabel: FieldRule? = null,
    val peakType: FieldRule? = null,
    val isCurrentGroup: FieldRule? = null,
    /** 组内班次列表；别名 `times` 同样接受 */
    val departures: TimetableDeparturesMapping? = null,
    val times: TimetableDeparturesMapping? = null
)

/** 分组时刻表内的班次列表 */
@Serializable
data class TimetableDeparturesMapping(
    /** 本层的命名中间值：先按字段规则算出来，再给本层和下层模板用 */
    val vars: Map<String, FieldRule> = emptyMap(),
    val itemsPath: String,
    val time: FieldRule? = null,
    /** 班次状态：`PAST` / `CURRENT` / `UPCOMING` 或数字码 `1` / `2` / `3` */
    val status: FieldRule? = null,
    /** 是否停发；别名 `isDeleted` 同样接受 */
    val isCancelled: FieldRule? = null,
    val isDeleted: FieldRule? = null,
    val badgeText: FieldRule? = null,
    /** 班次备注详情；别名 `notes` 同样接受 */
    val noteDetail: FieldRule? = null,
    val notes: FieldRule? = null
)

@Serializable
data class TimetableSummaryMapping(
    /** 本层的命名中间值：先按字段规则算出来，再给本层和下层的 `template` 用 */
    val vars: Map<String, FieldRule> = emptyMap(),
    val itemsPath: String,
    val title: FieldRule? = null,
    val content: FieldRule? = null,
    /** 子条目（如运营时间按季节分段），每项渲染成「标题 正文」一行，接到正文后面 */
    val details: TimetableSummaryDetailsMapping? = null
)

@Serializable
data class TimetableSummaryDetailsMapping(
    val vars: Map<String, FieldRule> = emptyMap(),
    val itemsPath: String,
    val title: FieldRule? = null,
    val content: FieldRule? = null
)

@Serializable
data class NoticeEndpoint(
    /** 本层的命名中间值：先按字段规则算出来，再给本层和下层的 `template` 用 */
    val vars: Map<String, FieldRule> = emptyMap(),
    val request: RuleRequest,
    /** 公告列表（按数据源顺序，引擎不再排序） */
    val itemsPath: String,
    val id: FieldRule? = null,
    val title: FieldRule,
    val summary: FieldRule? = null,
    val author: FieldRule? = null,
    val timeText: FieldRule? = null,
    val link: FieldRule? = null,
    val publishedAtMillis: FieldRule? = null
)

@Serializable
data class WeatherEndpoint(
    val vars: Map<String, FieldRule> = emptyMap(),
    val request: RuleRequest,
    /** 天气现象（「小雪」）；取不到时整条天气不显示 */
    val condition: FieldRule,
    /** 温度，规则里用 template 补单位，如「1℃」 */
    val tempText: FieldRule? = null,
    val iconUrl: FieldRule? = null,
    val link: FieldRule? = null
)

// ---- schemaVersion 2：发现页（异构信息流） ----

/**
 * 发现页端点配置：请求模板 + 各模块字段映射。
 *
 * 各城市 `getInfo` 返回的模块并不一致（本地热点型 / 段子轻量型），因此所有模块映射都可选：
 * 规则里没配、或配了但响应里取不到 / 是空数组时，解析结果就是空模块，UI 侧自动零占位折叠。
 */
@Serializable
data class DiscoveryEndpoint(
    val vars: Map<String, FieldRule> = emptyMap(),
    val request: RuleRequest,
    val meta: DiscoveryMetaMapping = DiscoveryMetaMapping(),
    val weather: DiscoveryWeatherMapping? = null,
    val hots: DiscoveryHotListMapping? = null,
    val hotSearch: DiscoveryHotSearchMapping? = null,
    val activities: DiscoveryActivityMapping? = null,
    val flights: DiscoveryFlightMapping? = null,
    val recruits: DiscoveryRecruitMapping? = null,
    val memes: DiscoveryMemeMapping? = null
)

@Serializable
data class DiscoveryMetaMapping(
    val title: FieldRule? = null,
    val cityName: FieldRule? = null,
    val dateText: FieldRule? = null
)

@Serializable
data class DiscoveryWeatherMapping(
    /** 天气对象在响应根上的路径（例如 `$.jsonr.data.weather`）；缺失 / null 时整个天气模块折叠 */
    val rootPath: String = "$.jsonr.data.weather",
    val tempLow: FieldRule? = null,
    val tempHigh: FieldRule? = null,
    val sunRise: FieldRule? = null,
    val sunSet: FieldRule? = null,
    val hourly: DiscoveryHourlyMapping? = null
)

@Serializable
data class DiscoveryHourlyMapping(
    val itemsPath: String = "$.hourlyList[*]",
    val condition: FieldRule? = null,
    val iconUrl: FieldRule? = null,
    val predictDate: FieldRule? = null,
    val predictHour: FieldRule? = null,
    val temp: FieldRule? = null
)

@Serializable
data class DiscoveryHotListMapping(
    val itemsPath: String = "$.jsonr.data.hots[*]",
    val id: FieldRule? = null,
    val title: FieldRule? = null,
    val desc: FieldRule? = null,
    val imageUrl: FieldRule? = null,
    val link: FieldRule? = null,
    val publishDate: FieldRule? = null
)

@Serializable
data class DiscoveryHotSearchMapping(
    val itemsPath: String = "$.jsonr.data.wbs[*]",
    val order: FieldRule? = null,
    val title: FieldRule? = null,
    val tag: FieldRule? = null,
    val link: FieldRule? = null,
    /** 微博 App 内跳转链接：只保留原始值，不直接打开 */
    val deepLink: FieldRule? = null,
    val updateTime: FieldRule? = null
)

@Serializable
data class DiscoveryActivityMapping(
    val itemsPath: String = "$.jsonr.data.contents[*]",
    val id: FieldRule? = null,
    val title: FieldRule? = null,
    val tag: FieldRule? = null,
    val showDesc: FieldRule? = null,
    val price: FieldRule? = null,
    val showDate: FieldRule? = null,
    val poiName: FieldRule? = null,
    val address: FieldRule? = null,
    /** 公交直达提示（如「乘坐 190 路到海珠广场下车」） */
    val routeDesc: FieldRule? = null,
    val coordinate: FieldRule? = null,
    val imageUrl: FieldRule? = null,
    val link: FieldRule? = null
)

@Serializable
data class DiscoveryFlightMapping(
    val itemsPath: String = "$.jsonr.data.airs[*]",
    val departure: FieldRule? = null,
    val destination: FieldRule? = null,
    val departureDate: FieldRule? = null,
    val price: FieldRule? = null,
    val imageUrl: FieldRule? = null,
    val link: FieldRule? = null
)

@Serializable
data class DiscoveryRecruitMapping(
    val itemsPath: String = "$.jsonr.data.recruits[*]",
    val job: FieldRule? = null,
    val unitName: FieldRule? = null,
    val address: FieldRule? = null,
    val deadline: FieldRule? = null,
    val count: FieldRule? = null,
    val link: FieldRule? = null
)

@Serializable
data class DiscoveryMemeMapping(
    val itemsPath: String = "$.jsonr.data.memes[*]",
    val id: FieldRule? = null,
    val title: FieldRule? = null,
    val content: FieldRule? = null,
    val imageUrl: FieldRule? = null,
    val link: FieldRule? = null,
    val publishDate: FieldRule? = null
)

// ---- schemaVersion 2：可选换乘算路与批量实时到站 ----

/**
 * 换乘算路端点声明（schemaVersion 2 起支持，可选）。
 *
 * 复用 [RuleRequest] 既有的 `extract` / `decode` 响应预处理管线，不引入独立字段映射 DSL。
 * 可用模板变量：`originLat`、`originLng`、`originName`、`destLat`、`destLng`、`destName`、
 * `departureTimeMillis`、`isScheduled`、`strategyCode`。其中起终点坐标属于用户位置数据，
 * 静态校验会把引用这些变量的域名标记为「接收位置」，在导入确认弹窗中公示。
 *
 * 规则文件只声明协议映射，仓库不内置任何第三方接口地址或密钥参数。
 */
@Serializable
data class TransferEndpoint(
    val request: RuleRequest,
    val schemesPath: String = "$.schemes[*]",
    val schemeId: FieldRule? = null,
    val durationSeconds: FieldRule? = null,
    val walkingMeters: FieldRule? = null,
    val transferCount: FieldRule? = null,
    val costText: FieldRule? = null,
    val tagsPath: String? = null,
    val segmentsPath: String? = null,
    val segment: TransferSegmentMapping? = null
)

/** 换乘方案内的单个出行段映射；字段规则沿用 [FieldRule] */
@Serializable
data class TransferSegmentMapping(
    val vars: Map<String, FieldRule> = emptyMap(),
    val type: FieldRule? = null,
    val lineId: FieldRule? = null,
    val lineName: FieldRule? = null,
    val directionText: FieldRule? = null,
    val boardingStopId: FieldRule? = null,
    val boardingStopName: FieldRule? = null,
    val alightingStopId: FieldRule? = null,
    val alightingStopName: FieldRule? = null,
    val stopCount: FieldRule? = null,
    val distanceMeters: FieldRule? = null,
    val durationSeconds: FieldRule? = null,
    val candidateLinesPath: String? = null
)

/**
 * 换乘方案实时到站端点声明（schemaVersion 2 起支持，可选）。
 *
 * 可用模板变量：`scene`（列表页 / 详情页）、`lineStnPairs`（`lineId,stopId;` 去重拼接）。
 * 按隐私红线，本端点不得携带用户定位坐标；若规则写了坐标变量，静态校验仍会按隐私审计标记。
 */
@Serializable
data class BatchRealtimeEndpoint(
    val request: RuleRequest,
    val itemsPath: String = "$.realInfos[*]",
    val lineId: FieldRule? = null,
    val stopId: FieldRule? = null,
    val busesPath: String? = null,
    val etaSeconds: FieldRule? = null,
    val distanceStops: FieldRule? = null,
    val isArrived: FieldRule? = null
)

/**
 * 地铁线路识别色实时端点声明（可选，v1 / v2 规则均可配置）。
 *
 * 仓库不内置任何第三方接口地址或线路色值：先请求 [request] 取当前版本与数据地址，
 * 从版本响应按 [dataUrlPath] 取出实际数据地址覆盖 [dataRequest] 的 url 再请求，
 * 最后按 [itemsPath] 逐项读 [name] 与 [color] 得到「线路名 → "R,G,B"」。不涉及用户坐标。
 */
@Serializable
data class MetroLineColorsEndpoint(
    val request: RuleRequest,
    val dataUrlPath: String,
    val dataRequest: RuleRequest,
    val itemsPath: String = "$.l[*]",
    val name: FieldRule = FieldRule(paths = listOf("$.name")),
    val color: FieldRule = FieldRule(paths = listOf("$.color"))
)
