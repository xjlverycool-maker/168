package com.trackr.core.network.provider.rule

import com.trackr.core.domain.math.CoordTransform
import com.trackr.core.domain.math.RouteProjectionMath
import com.trackr.core.domain.privacy.LocationPurpose
import com.trackr.core.domain.privacy.LocationSanitizer
import com.trackr.core.model.BusLineDetail
import com.trackr.core.model.BusLineDirection
import com.trackr.core.model.BusLineSummary
import com.trackr.core.model.BusStop
import com.trackr.core.model.CityWeather
import com.trackr.core.model.CustomSourceConfig
import com.trackr.core.model.CustomSourceMode
import com.trackr.core.model.DataSourceType
import com.trackr.core.model.GeoPoint
import com.trackr.core.model.LineOperatingState
import com.trackr.core.model.LineTimetable
import com.trackr.core.model.LiveBus
import com.trackr.core.model.NearbyStop
import com.trackr.core.model.NearbyStopLineStatus
import com.trackr.core.model.ProvinceCityCatalog
import com.trackr.core.model.StandardCityCatalog
import com.trackr.core.model.TimetableDeparture
import com.trackr.core.model.TimetableDepartureStatus
import com.trackr.core.model.TimetableGroup
import com.trackr.core.model.TimetableSegment
import com.trackr.core.model.TimetableSummary
import com.trackr.core.model.TrafficSegment
import com.trackr.core.model.TransitCity
import com.trackr.core.model.TransitNotice
import com.trackr.core.model.TransitSearchResult
import com.trackr.core.network.provider.ITransitProvider
import com.trackr.core.network.provider.custom.CustomTransitProvider
import com.trackr.core.network.provider.custom.DataSourceNotConfiguredException
import com.trackr.core.network.provider.custom.ProtocolCity
import com.trackr.core.network.provider.model.LineDetailRequest
import com.trackr.core.network.provider.model.StopDetailRequest
import com.trackr.core.network.remote.common.BaseTransitApiClient
import com.trackr.core.network.remote.common.NetworkErrors
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.Url
import io.ktor.http.content.TextContent
import io.ktor.http.contentLength
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.cancel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.io.IOException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** 附近站逐站补查经停线路时最多同时发几个请求 */
private const val FILL_LINES_CONCURRENCY = 3

/** 首页每 3 秒轮询附近站：同一个站补查到的线路在这段时间内复用，不每轮都发 */
private val FILL_LINES_TTL = 20.seconds

/** 补查缓存最多记多少个站，超过就清空重来 */
private const val FILL_LINES_CACHE_MAX = 64

/** 上游明确提示可重试的业务错误文案（如「异常信息，请重试」），仅对此类瞬时错误做有限退避 */
private val RETRYABLE_BUSINESS_MARKERS = listOf("请重试", "稍后重试", "系统繁忙", "服务异常", "网络异常", "超时")

/** 可重试业务错误的退避间隔；总重试次数 = 列表长度 */
private val BUSINESS_RETRY_DELAYS = listOf(300.milliseconds, 900.milliseconds)

private fun isRetryableBusinessError(message: String?): Boolean =
    message != null && message.contains("规则数据源返回业务错误") &&
        RETRYABLE_BUSINESS_MARKERS.any(message::contains)

/** 城市图标等静态图片单次响应上限 1 MB（图标本身只有几十 KB） */
private const val MAX_ASSET_BYTES = 1024 * 1024

/**
 * 本地声明式 JSON 规则数据源解释器。
 *
 * 直接运行在 `:core:network` 的 `commonMain` 中，Android / iOS 共用。
 * 所有网络调用都会经过：
 * 1. 导入期静态审计 + 运行时 HTTPS 白名单复核（[RuleValidator.assertRuntimeUrlAllowed]）；
 * 2. 独立禁重定向 `HttpClient`（收到 3xx 立即中止）；
 * 3. 单次响应体流式 2 MB 上限截断 + 列表元素数量上限。
 */
class RuleBasedTransitProvider(
    httpClient: HttpClient,
    /** 三层位置隐私防护的坐标拦截层：规则源收到的坐标同样受控（默认只发城市中心 / 模糊坐标） */
    locationSanitizer: LocationSanitizer? = null,
    private val configProvider: () -> CustomSourceConfig
) : BaseTransitApiClient(httpClient, locationSanitizer = locationSanitizer), ITransitProvider {

    override val sourceType: DataSourceType = DataSourceType.CUSTOM

    override val cacheKey: String
        get() = configProvider().let { cfg ->
            if (cfg.mode == CustomSourceMode.LOCAL_RULE) cfg.ruleDigest.ifBlank { cfg.ruleName } else ""
        }

    /** 上次解析的规则原文和结果；多个请求并发读写，用 @Volatile 保证看到的是完整发布的那一份 */
    @Volatile
    private var cachedRule: Pair<String, RuleInspection>? = null

    /** 测试里换成可控的时钟 */
    internal var fillTimeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic

    private class FilledLines(val at: kotlin.time.ComparableTimeMark, val lines: List<NearbyStopLineStatus>)

    private val fillCacheLock = Mutex()
    private val fillCache = LinkedHashMap<String, FilledLines>()

    /** 会话预热单飞锁：并发请求同时到达时只发一次预热请求 */
    private val warmupLock = Mutex()

    /** 已完成预热的规则文档（按对象引用比较，规则更新后引用变化会重新预热） */
    @Volatile
    private var warmedDoc: RuleDocument? = null

    /**
     * 规则城市目录索引：把调用方传入的标准城市 adcode / 城市名映射到规则自己的 cityId。
     * 例如路线规划传入 adcode 610100，而规则数据源只认 076；不映射会让线路详情返回 0002「异常信息，请重试」。
     */
    @Volatile
    private var cachedRuleCityIndex: Pair<RuleDocument, Map<String, String>>? = null

    @Volatile
    private var ruleCityIndexLoading = false

    /** 规则声明了会话预热地址、但 HTTP 200 响应体不是合法 JSON（视为会话过期）时内部抛出 */
    private class NonJsonBodyException(val safeTarget: String, message: String, cause: Throwable?) : Exception(message, cause)

    private fun currentInspectionOrNull(): RuleInspection? {
        val cfg = configProvider()
        if (cfg.mode != CustomSourceMode.LOCAL_RULE || !cfg.isConfigured) return null
        val cached = cachedRule
        if (cached != null && cached.first == cfg.ruleJson) return cached.second
        val parsed = (RuleValidator.inspect(cfg.ruleJson) as? RuleValidationResult.Valid)?.inspection ?: return null
        cachedRule = cfg.ruleJson to parsed
        return parsed
    }

    private fun requireRule(): Pair<CustomSourceConfig, RuleInspection> {
        val cfg = configProvider()
        if (cfg.mode != CustomSourceMode.LOCAL_RULE || !cfg.isConfigured) {
            throw DataSourceNotConfiguredException()
        }
        val inspection = currentInspectionOrNull()
            ?: throw IOException("本地规则 JSON 校验未通过，请重新检查并导入")
        if (cfg.ruleDigest.isNotBlank() && cfg.ruleDigest != inspection.digest) {
            throw IOException("安全拦截：规则内容与已确认摘要不一致，请重新导入确认")
        }
        val unapproved = inspection.hosts.map { it.host }.filterNot { it in cfg.approvedHosts }
        if (unapproved.isNotEmpty()) {
            throw IOException("安全拦截：规则包含未经确认的域名（${unapproved.joinToString()}），请重新导入确认")
        }
        return cfg to inspection
    }

    override fun supportsLine(lineId: String): Boolean = true
    override fun supportsStop(request: StopDetailRequest): Boolean = true
    override fun supportsLocationRadar(): Boolean = currentInspectionOrNull()?.capabilities?.nearby == true
    override fun stopDetailIncludesBuses(): Boolean =
        currentInspectionOrNull()?.capabilities?.stopDetailIncludesBuses == true

    override suspend fun listAllLines(city: TransitCity): List<BusLineSummary>? {
        val (cfg, inspection) = runCatching { requireRule() }.getOrNull() ?: return null
        val endpoint = inspection.document.endpoints.lines ?: return null
        if (!inspection.capabilities.listAllLines) return null
        val vars = baseVars(cfg, inspection.document, city)
        val root = executeRuleRequest(cfg, inspection.document, endpoint.request, vars)
        return mapLinesList(root, endpoint.lines, RuleMapScope.ofRequest(vars))
    }

    override suspend fun getSupportedCities(): List<TransitCity> {
        val (cfg, inspection) = runCatching { requireRule() }.getOrNull() ?: return emptyList()
        val endpoint = inspection.document.endpoints.cities
        if (endpoint.static.isNotEmpty()) {
            return endpoint.static.mapNotNull(::parseStaticCityElement)
        }
        val req = endpoint.request ?: return emptyList()
        val vars = baseVars(cfg, inspection.document, city = null)
        val root = executeRuleRequest(cfg, inspection.document, req, vars, allowCityIndexLoad = false)
        val items = RuleJsonPath.selectAll(root, endpoint.itemsPath, RuleValidator.MAX_ITEMS)
        val scope = RuleMapScope.ofRequest(vars)
        return items.mapNotNull { item ->
            val f = scope.enter(item, endpoint.vars).on(item)
            val nameForLookup = f.readString(endpoint.cityName, "").trim()
            // 没给区划码时按城市名去标准区划表里找，只采用唯一匹配
            val givenAdcode = f.readStringOrNull(endpoint.adcode)
            val adcode = givenAdcode ?: StandardCityCatalog.findUniqueByName(nameForLookup)?.adcode
            val std = StandardCityCatalog.findByAdcode(adcode)
            val cityName = nameForLookup.ifBlank { std?.name.orEmpty() }
            if (cityName.isBlank()) return@mapNotNull null
            val cityId = f.readString(endpoint.cityId, "").trim()
                .ifBlank {
                    // 区划码是数据源给的就用它；按名字补的或没有区划码时，数据源只认识名字
                    if (std != null && givenAdcode != null) adcode.orEmpty() else cityName
                }
            val raw = TransitCity(
                cityId = cityId,
                cityName = cityName,
                pinyin = f.readString(endpoint.pinyin, ""),
                supportSubway = f.readBoolean(endpoint.supportSubway, false),
                isHot = f.readBoolean(endpoint.isHot, false),
                cityCode = adcode,
                province = f.readString(endpoint.province, ""),
                parentCity = f.readStringOrNull(endpoint.parentCity),
                // 图标只保留导入时确认过的域名，避免把数据里的任意地址交给 UI 去拉
                logoUrl = f.readStringOrNull(endpoint.logoUrl)
                    ?.trim()
                    ?.takeIf { isApprovedAssetUrl(it, cfg) }
            )
            normalizeCity(raw)
        }
    }

    /** 静态图片地址是否落在已确认的域名白名单里（HTTPS、静态 host） */
    private fun isApprovedAssetUrl(raw: String, cfg: CustomSourceConfig): Boolean {
        val parsed = runCatching { Url(raw) }.getOrNull() ?: return false
        return runCatching { RuleValidator.assertRuntimeUrlAllowed(parsed, cfg.approvedHosts) }.isSuccess
    }

    /**
     * 拉取规则声明的静态图片（目前用于城市图标）。
     * 失败一律返回 null：图标只是装饰，不影响公交数据。
     */
    override suspend fun fetchAsset(url: String): ByteArray? {
        val (cfg, inspection) = runCatching { requireRule() }.getOrNull() ?: return null
        val parsed = runCatching { Url(url.trim()) }.getOrNull() ?: return null
        if (!isApprovedAssetUrl(url, cfg)) return null
        val doc = inspection.document
        val effectiveTimeout = doc.timeoutMs.coerceIn(RuleDocument.MIN_TIMEOUT_MS, RuleDocument.MAX_TIMEOUT_MS)
        val vars = baseVars(cfg, doc, city = null)
        val builder = HttpRequestBuilder().apply {
            url(parsed)
            method = HttpMethod.Get
            timeout { requestTimeoutMillis = effectiveTimeout }
            for ((k, v) in doc.defaultHeaders) {
                val rendered = RuleTemplate.render(v, vars)
                if (rendered.isNotEmpty()) header(k, rendered)
            }
        }
        return try {
            httpClient.prepareRequest(builder).execute { response ->
                if (response.status.value !in 200..299) return@execute null
                val declaredLen = response.contentLength()
                if (declaredLen != null && declaredLen > MAX_ASSET_BYTES) return@execute null
                readBoundedBytes(response.bodyAsChannel(), MAX_ASSET_BYTES)
            }
        } catch (ce: CancellationException) {
            currentCoroutineContext().ensureActive()
            null
        } catch (e: Exception) {
            null
        }
    }

    override suspend fun resolveCityByLocation(wgsLat: Double, wgsLng: Double): String? =
        geocode(wgsLat, wgsLng)?.first

    override suspend fun resolveDistrictByLocation(wgsLat: Double, wgsLng: Double): String? =
        geocode(wgsLat, wgsLng)?.second

    override suspend fun resolveLocationByCoords(wgsLat: Double, wgsLng: Double): Pair<String?, String?> =
        geocode(wgsLat, wgsLng) ?: (null to null)

    private suspend fun geocode(wgsLat: Double, wgsLng: Double): Pair<String?, String?>? {
        val (cfg, inspection) = runCatching { requireRule() }.getOrNull() ?: return null
        if (!inspection.capabilities.geocode) return null
        val endpoint = inspection.document.endpoints.geocode ?: return null
        // 逆地理 / 解析城市只需要模糊坐标；关闭定位或未同意时只发当前城市中心（未接入隐私层时保持原样）
        val (safeLat, safeLng) = sanitizedOutbound(wgsLat, wgsLng, LocationPurpose.CITY_RESOLVE)
        val (reqLat, reqLng) = toRequestCoords(safeLat, safeLng, inspection.document.coordSystem.request)
        val vars = baseVars(cfg, inspection.document, city = null) + mapOf(
            "lat" to reqLat.toString(),
            "lng" to reqLng.toString()
        )
        val root = executeRuleRequest(cfg, inspection.document, endpoint.request, vars)
        val f = RuleMapScope.ofRequest(vars).enter(root, endpoint.vars).on(root)
        val city = f.readStringOrNull(endpoint.city)
        val district = f.readStringOrNull(endpoint.district)
        return city to district
    }

    override suspend fun search(
        city: TransitCity,
        keyword: String,
        userLat: Double?,
        userLng: Double?
    ): TransitSearchResult {
        val (cfg, inspection) = requireRule()
        val endpoint = inspection.document.endpoints.search
        // 搜索出网只带城市中心；本地站点距离 / 排序仍用原始 userLat/userLng
        val outboundUser = if (userLat != null && userLng != null) {
            sanitizedOutbound(userLat, userLng, LocationPurpose.TRANSIT_SEARCH)
        } else {
            null
        }
        val vars = baseVars(cfg, inspection.document, city) + buildMap {
            put("keyword", keyword)
            putCoords("userLat", "userLng", outboundUser?.first, outboundUser?.second, inspection.document.coordSystem.request)
        }
        val scope = RuleMapScope.ofRequest(vars)
        val responseCoords = inspection.document.coordSystem.response
        val (lines, stops) = coroutineScope {
            // 站点在另一个接口时两个请求并发；站点请求失败只丢站点，线路照常返回
            val stopsDeferred = endpoint.stopsRequest?.let { sr ->
                async {
                    try {
                        val stopsRoot = executeRuleRequest(cfg, inspection.document, sr.request, vars)
                        mapStopsList(stopsRoot, sr.stops, responseCoords, userLat, userLng, scope)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            }
            val root = executeRuleRequest(cfg, inspection.document, endpoint.request, vars)
            val mappedLines = mapLinesList(root, endpoint.lines, scope)
            val mappedStops = stopsDeferred?.await()
                ?: endpoint.stops?.let { mapStopsList(root, it, responseCoords, userLat, userLng, scope) }.orEmpty()
            mappedLines to mappedStops
        }
        val needle = keyword.trim()
        if (endpoint.keywordFilter.isEmpty() || needle.isEmpty()) {
            return TransitSearchResult(keyword = keyword, lines = lines, stops = stops)
        }
        // 接口只能拉全量时，在本地按关键字过滤
        val fields = endpoint.keywordFilter.toSet()
        fun hit(value: String) = value.contains(needle, ignoreCase = true)
        // 高德路线规划给出的线路名常带「路/线/区间」后缀（如「740路」），而规则数据源的线路名
        // 可能是纯编号（如「740」）。按字母数字主干比较，避免单向 contains 漏匹配，
        // 也避免直接用双向 contains 让「740路」误命中「7」「74」等短编号。
        val needleCore = lineNameCore(needle)
        fun hitLineName(value: String): Boolean {
            if (hit(value)) return true
            val core = lineNameCore(value)
            if (core.isEmpty() || needleCore.isEmpty()) return false
            return core == needleCore ||
                (needleCore.length >= 2 && core.startsWith(needleCore))
        }
        val filteredLines = lines.filter { summary ->
            ("name" in fields && hitLineName(summary.name)) ||
                ("lineNo" in fields && hitLineName(summary.lineNo)) ||
                summary.directions.any { dir ->
                    ("name" in fields && hitLineName(dir.name)) ||
                        ("lineNo" in fields && hitLineName(dir.lineNo)) ||
                        ("startStop" in fields && hit(dir.startStop)) ||
                        ("endStop" in fields && hit(dir.endStop))
                }
        }
        return TransitSearchResult(keyword = keyword, lines = filteredLines, stops = stops.filter { hit(it.name) })
    }

    /** 线路名主干：只保留 ASCII 字母与数字，用于「740路」↔「740」这类后缀差异的匹配 */
    private fun lineNameCore(value: String): String =
        value.filter { it in '0'..'9' || it in 'a'..'z' || it in 'A'..'Z' }.lowercase()

    /** 接入隐私拦截层后才收敛坐标；未接入（旧测试 / 兼容路径）保持原始行为 */
    private fun sanitizedOutbound(wgsLat: Double, wgsLng: Double, purpose: LocationPurpose): Pair<Double, Double> =
        if (locationSanitizer != null) outboundUserLatLng(wgsLat, wgsLng, purpose) else wgsLat to wgsLng

    override suspend fun getNearbyStops(
        city: TransitCity,
        wgsLat: Double,
        wgsLng: Double,
        limit: Int
    ): List<NearbyStop> {
        val (cfg, inspection) = requireRule()
        if (!inspection.capabilities.nearby) return emptyList()
        val endpoint = inspection.document.endpoints.nearby ?: return emptyList()
        val (safeLat, safeLng) = sanitizedOutbound(wgsLat, wgsLng, LocationPurpose.NEARBY_QUERY)
        val (reqLat, reqLng) = toRequestCoords(safeLat, safeLng, inspection.document.coordSystem.request)
        val vars = baseVars(cfg, inspection.document, city) + mapOf(
            "lat" to reqLat.toString(),
            "lng" to reqLng.toString(),
            "limit" to limit.toString()
        )
        val root = executeRuleRequest(cfg, inspection.document, endpoint.request, vars)
        val stops = mapStopsList(
            root, endpoint.stops, inspection.document.coordSystem.response, wgsLat, wgsLng, RuleMapScope.ofRequest(vars)
        ).take(limit.coerceAtLeast(1))
        if (!endpoint.fillLinesFromStop) return stops
        return fillLinesFromStop(cfg, inspection, city, stops)
    }

    /**
     * 附近站接口只给站时，逐站调 `stop` 端点补经停线路（最多 [FILL_LINES_CONCURRENCY] 个同时发）。
     * 补查只传站本身的信息，不传用户定位；某个站失败就保持没有线路（失败不缓存，下一轮再查）。
     * 查到的线路按站缓存 [FILL_LINES_TTL]，首页每轮轮询只重发附近站请求本身。
     */
    private suspend fun fillLinesFromStop(
        cfg: CustomSourceConfig,
        inspection: RuleInspection,
        city: TransitCity,
        stops: List<NearbyStop>
    ): List<NearbyStop> = coroutineScope {
        val gate = Semaphore(FILL_LINES_CONCURRENCY)
        stops.map { stop ->
            async {
                if (stop.lines.isNotEmpty()) return@async stop
                val key = "${inspection.digest}|${city.cityId}|${stop.stopId}|${stop.name}"
                val cached = fillCacheLock.withLock {
                    fillCache.remove(key)?.also { fillCache[key] = it }
                }?.takeIf { fillTimeSource.markNow() - it.at < FILL_LINES_TTL }
                if (cached != null) return@async stop.copy(lines = cached.lines)
                val hasCoord = stop.wgsLat != 0.0 && stop.wgsLng != 0.0
                val request = StopDetailRequest(
                    stopId = stop.stopId,
                    stopName = stop.name,
                    physicalStId = stop.physicalStId,
                    namesakeStId = stop.namesakeStId,
                    stationLat = stop.wgsLat.takeIf { hasCoord },
                    stationLng = stop.wgsLng.takeIf { hasCoord }
                )
                val lines = try {
                    gate.withPermit { fetchStopDetail(cfg, inspection, city, request) }
                        .firstOrNull { it.lines.isNotEmpty() }?.lines.orEmpty()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
                if (lines.isEmpty()) return@async stop
                fillCacheLock.withLock {
                    if (fillCache.size >= FILL_LINES_CACHE_MAX) {
                        fillCache.keys.firstOrNull()?.let(fillCache::remove)
                    }
                    fillCache[key] = FilledLines(fillTimeSource.markNow(), lines)
                }
                stop.copy(lines = lines)
            }
        }.awaitAll()
    }

    override suspend fun getStopDetail(city: TransitCity, request: StopDetailRequest): List<NearbyStop> {
        val (cfg, inspection) = requireRule()
        return fetchStopDetail(cfg, inspection, city, request)
    }

    private suspend fun fetchStopDetail(
        cfg: CustomSourceConfig,
        inspection: RuleInspection,
        city: TransitCity,
        request: StopDetailRequest
    ): List<NearbyStop> {
        val endpoint = inspection.document.endpoints.stop
        val vars = baseVars(cfg, inspection.document, city) + buildMap {
            put("stopId", request.stopId)
            put("stopName", request.stopName)
            put("physicalStId", request.physicalStId)
            put("namesakeStId", request.namesakeStId)
            putCoords("stationLat", "stationLng", request.stationLat, request.stationLng, inspection.document.coordSystem.request)
            putCoords("userLat", "userLng", request.userLat, request.userLng, inspection.document.coordSystem.request)
        }
        val root = executeRuleRequest(cfg, inspection.document, endpoint.request, vars)
        return mapStopsList(
            root, endpoint.stops, inspection.document.coordSystem.response, request.userLat, request.userLng,
            RuleMapScope.ofRequest(vars)
        )
    }

    override suspend fun getLineDetail(city: TransitCity, request: LineDetailRequest): BusLineDetail = coroutineScope {
        val (cfg, inspection) = requireRule()
        val doc = inspection.document
        val endpoint = doc.endpoints.line
        val vars = baseVars(cfg, doc, city) + buildMap {
            put("lineId", request.lineId)
            put("targetOrder", request.targetOrder?.toString())
            put("stationId", request.stationId)
            put("lineNameHint", request.lineNameHint)
            put("directionHint", request.directionHint.toString())
            putCoords("userLat", "userLng", request.wgsLat, request.wgsLng, doc.coordSystem.request)
        }
        // 车辆请求用不到主请求响应（没有 extractVars，就没有 detail.* 可引用）时两个请求同时发，首屏少等一个往返
        val earlyBusesRoot = endpoint.busesRequest
            ?.takeIf { endpoint.extractVars.isEmpty() }
            ?.let { br -> async { executeRuleRequest(cfg, doc, br.request, vars) } }
        // 轨迹请求同理；失败只丢轨迹，所以单独吞掉异常（协程取消照常抛出）
        val earlyPolylineRoot = endpoint.polylineRequest
            ?.takeIf { endpoint.extractVars.isEmpty() }
            ?.let { pr -> async { executeOptionalRuleRequest(cfg, doc, pr.request, vars) } }
        val root = executeRuleRequest(cfg, doc, endpoint.request, vars)
        // 主请求响应里提取给 busesRequest / polylineRequest 用的 detail.*（映射模板里也能用 req.detail.*）
        val extracted = HashMap<String, String?>(endpoint.extractVars.size)
        for ((key, path) in endpoint.extractVars) {
            val v = RuleJsonPath.selectFirst(root, path)
            extracted["detail.$key"] = (v as? JsonPrimitive)?.content ?: v?.toString()
        }
        val requestVars = vars + extracted
        val scope = RuleMapScope.ofRequest(requestVars).enter(root, endpoint.vars)
        val rootReader = scope.on(root)

        val stops = mapBusStops(root, endpoint.stops, doc.coordSystem.response, scope)
        val polyline = when (val polylineRequest = endpoint.polylineRequest) {
            null -> mapPolyline(root, endpoint.polyline, doc.coordSystem.response, scope)
            else -> {
                val polylineVars = if (endpoint.extractVars.isEmpty()) vars else requestVars
                val polylineRoot = earlyPolylineRoot?.await()
                    ?: if (endpoint.extractVars.isNotEmpty()) {
                        executeOptionalRuleRequest(cfg, doc, polylineRequest.request, polylineVars)
                    } else {
                        null
                    }
                if (polylineRoot == null) {
                    emptyList()
                } else {
                    val polylineScope = RuleMapScope.ofRequest(polylineVars).enter(polylineRoot, emptyMap())
                    mapPolyline(polylineRoot, polylineRequest.polyline, doc.coordSystem.response, polylineScope)
                }
            }
        }
        val lineDir = mapDirection(
            element = root,
            mapping = endpoint.line,
            fallbackLineId = request.lineId,
            fallbackName = request.lineNameHint,
            fallbackDirection = request.directionHint,
            fallbackStart = stops.firstOrNull()?.name.orEmpty(),
            fallbackEnd = stops.lastOrNull()?.name.orEmpty(),
            scope = scope
        )
        val reverseDir = endpoint.reverseDirection?.let { revMap ->
            val mapped = mapDirection(
                element = root,
                mapping = revMap,
                fallbackLineId = "",
                fallbackName = lineDir.name,
                fallbackDirection = if (lineDir.direction == 0) 1 else 0,
                scope = scope
            )
            mapped.takeIf { it.lineId.isNotBlank() }
        }

        var stateReader = rootReader
        var stateRule = endpoint.operatingState
        var descReader = rootReader
        var descRule = endpoint.statusDescription
        var nextDepartureReader = rootReader
        var nextDepartureRule = endpoint.nextDepartureFromStart
        val targetOrder = rootReader.readInt(endpoint.targetOrder, request.targetOrder ?: 0)
        var trafficSegments: List<TrafficSegment> = emptyList()
        // 方向隔离：站距档案只按当前方向的 lineId 与站表 order 构建，反方向不参与
        var directionProfile: DirectionDistanceProfile? = null
        val buses = when {
            endpoint.busesRequest != null -> {
                val br = endpoint.busesRequest
                val busesRoot = earlyBusesRoot?.await() ?: executeRuleRequest(cfg, doc, br.request, requestVars)
                val busesScope = scope.enter(busesRoot, br.vars)
                // 运营状态 / 说明 / 起点预计发车时间写在车辆请求里时，以车辆请求的响应为准；
                // 但起点预计发车时间在车辆响应里缺省（字段缺失或为空）时，保留主请求映射到的值。
                if (br.operatingState != null) {
                    stateReader = busesScope.on(busesRoot)
                    stateRule = br.operatingState
                }
                if (br.statusDescription != null) {
                    descReader = busesScope.on(busesRoot)
                    descRule = br.statusDescription
                }
                if (br.nextDepartureFromStart != null) {
                    val fromBuses = busesScope.on(busesRoot).readStringOrNull(br.nextDepartureFromStart)
                    if (!fromBuses.isNullOrBlank()) {
                        nextDepartureReader = busesScope.on(busesRoot)
                        nextDepartureRule = br.nextDepartureFromStart
                    }
                }
                trafficSegments = mapTrafficSegments(busesRoot, br.trafficSegments, busesScope)
                val stopDistancesRaw = (br.stopDistances ?: br.fallbackEstimate?.segmentDistances)
                    ?.let { readSegmentValues(busesRoot, it, busesScope) }
                directionProfile = DirectionDistanceProfile.resolveReal(
                    directionId = lineDir.lineId,
                    stops = stops,
                    rawDistances = stopDistancesRaw
                )
                mapLiveBuses(
                    root = busesRoot,
                    mapping = br.buses,
                    stops = stops,
                    orderResolve = br.orderResolve,
                    responseCoordSystem = doc.coordSystem.response,
                    scope = busesScope,
                    targetOrder = targetOrder,
                    segmentFallback = prepareSegmentFallback(busesRoot, br, busesScope, trafficSegments),
                    directionId = lineDir.lineId,
                    directionProfile = directionProfile
                )
            }
            endpoint.buses != null -> {
                mapLiveBuses(
                    root = root,
                    mapping = endpoint.buses,
                    stops = stops,
                    orderResolve = endpoint.busesOrderResolve,
                    responseCoordSystem = doc.coordSystem.response,
                    scope = scope,
                    targetOrder = targetOrder,
                    directionId = lineDir.lineId
                )
            }
            else -> emptyList()
        }

        val operatingState = parseOperatingState(stateReader.readString(stateRule, "RUNNING"))
        // 数据源提供真实站距时优先使用；否则由同方向站表坐标推算地理站距，让横排走向条按里程分配列宽。
        // 坐标推算值只进 stopDistancesMeters，不参与车辆段内进度（避免直线距离与道路里程偏差影响进度）。
        val railStopDistances = directionProfile?.stopDistances
            ?: DirectionDistanceProfile.fromCoordinates(lineDir.lineId, stops)?.stopDistances
            ?: emptyList()

        BusLineDetail(
            line = lineDir,
            reverseDirection = reverseDir,
            stops = stops,
            buses = buses,
            operatingState = operatingState,
            statusDescription = descReader.readString(descRule, ""),
            nextDepartureFromStart = nextDepartureReader.readStringOrNull(nextDepartureRule),
            targetOrder = targetOrder,
            polyline = polyline,
            trafficSegments = trafficSegments,
            stopDistancesMeters = railStopDistances
        )
    }

    /** 运营状态只认枚举名；接口给数字码时在规则里用 valueMap 转，认不出的按运营中 */
    private fun parseOperatingState(raw: String): LineOperatingState {
        val v = raw.trim()
        return LineOperatingState.entries.firstOrNull { it.name.equals(v, ignoreCase = true) }
            ?: LineOperatingState.RUNNING
    }

    override suspend fun getTimetable(
        city: TransitCity,
        line: BusLineDirection,
        atTimeHHMM: String?
    ): LineTimetable {
        val (cfg, inspection) = requireRule()
        if (!inspection.capabilities.timetable) {
            return LineTimetable(lineId = line.lineId, lineName = line.name, depDesc = "当前数据源未提供时刻表")
        }
        val endpoint = inspection.document.endpoints.timetable
            ?: return LineTimetable(lineId = line.lineId, lineName = line.name, depDesc = "当前数据源未提供时刻表")
        val vars = baseVars(cfg, inspection.document, city) + mapOf(
            "line.lineId" to line.lineId,
            "line.name" to line.name,
            "line.lineNo" to line.lineNo,
            "line.direction" to line.direction.toString(),
            // 线路编号 / 方向短变量：时刻表请求模板里可直接用 {{routeId}} / {{direction}}
            "routeId" to line.lineNo,
            "direction" to line.direction.toString(),
            "at" to atTimeHHMM
        )
        val root = executeRuleRequest(cfg, inspection.document, endpoint.request, vars)
        val scope = RuleMapScope.ofRequest(vars).enter(root, endpoint.vars)
        val rf = scope.on(root)
        val today = endpoint.todayDeparturesPath?.let { extractStringList(root, it) }.orEmpty()
        val yesterday = endpoint.yesterdayDeparturesPath?.let { extractStringList(root, it) }.orEmpty()
        val groups = endpoint.groups?.let { gm ->
            RuleJsonPath.selectAll(root, gm.itemsPath, RuleValidator.MAX_ITEMS).mapNotNull { el ->
                val itemScope = scope.enter(el, gm.vars)
                val gf = itemScope.on(el)
                val title = gf.readString(gm.title, "").trim()
                val peakRaw = gf.readStringOrNull(gm.peakLabel ?: gm.peakType)?.trim()
                val departuresCfg = gm.departures ?: gm.times
                val departures = departuresCfg?.let { dm ->
                    RuleJsonPath.selectAll(el, dm.itemsPath, RuleValidator.MAX_ITEMS).mapNotNull { dEl ->
                        val dScope = itemScope.enter(dEl, dm.vars)
                        val df = dScope.on(dEl)
                        val time = df.readString(dm.time, "").trim()
                        if (time.isEmpty()) return@mapNotNull null
                        TimetableDeparture(
                            time = time,
                            status = parseDepartureStatus(df.readStringOrNull(dm.status)),
                            isCancelled = df.readBoolean(dm.isCancelled ?: dm.isDeleted, false),
                            badgeText = df.readStringOrNull(dm.badgeText)?.trim()?.takeIf { it.isNotEmpty() },
                            noteDetail = df.readStringOrNull(dm.noteDetail ?: dm.notes)?.trim()?.takeIf { it.isNotEmpty() }
                        )
                    }
                }.orEmpty()
                if (title.isEmpty() && departures.isEmpty()) return@mapNotNull null
                TimetableGroup(
                    title = title,
                    peakLabel = resolvePeakLabel(peakRaw),
                    isCurrentGroup = gf.readBoolean(gm.isCurrentGroup, false),
                    departures = departures
                )
            }
        }.orEmpty()
        val segments = endpoint.segments?.let { segMap ->
            RuleJsonPath.selectAll(root, segMap.itemsPath, RuleValidator.MAX_ITEMS).map { el ->
                val sf = scope.enter(el, segMap.vars).on(el)
                TimetableSegment(
                    fromTime = sf.readString(segMap.fromTime, ""),
                    toTime = sf.readString(segMap.toTime, ""),
                    intervalMinutes = sf.readInt(segMap.intervalMinutes, -1),
                    intervalTips = sf.readString(segMap.intervalTips, ""),
                    departures = segMap.departuresPath?.let { extractStringList(el, it) }.orEmpty()
                )
            }
        }.orEmpty()
        val summaries = endpoint.summaries?.let { sm ->
            RuleJsonPath.selectAll(root, sm.itemsPath, RuleValidator.MAX_ITEMS).mapNotNull { el ->
                val itemScope = scope.enter(el, sm.vars)
                val sf = itemScope.on(el)
                val title = sf.readString(sm.title, "").trim()
                val details = sm.details?.let { dm ->
                    RuleJsonPath.selectAll(el, dm.itemsPath, RuleValidator.MAX_ITEMS).mapNotNull { dEl ->
                        val df = itemScope.enter(dEl, dm.vars).on(dEl)
                        listOf(df.readString(dm.title, "").trim(), df.readString(dm.content, "").trim())
                            .filter { it.isNotEmpty() }
                            .joinToString(" ")
                            .ifEmpty { null }
                    }
                }.orEmpty()
                val content = (listOf(sf.readString(sm.content, "").trim()) + details)
                    .filter { it.isNotEmpty() }
                    .joinToString("\n")
                if (title.isEmpty() || content.isEmpty()) {
                    null
                } else {
                    TimetableSummary(title = title, content = content)
                }
            }
        }.orEmpty()
        return LineTimetable(
            lineId = line.lineId,
            lineName = line.name,
            nextDeparture = rf.readStringOrNull(endpoint.nextDeparture),
            nextDepartureSource = rf.readStringOrNull(endpoint.nextDepartureSource),
            todayDepartures = today,
            yesterdayDepartures = yesterday,
            segments = segments,
            summaries = summaries,
            depDesc = rf.readString(endpoint.depDesc, ""),
            nextDepartureTime = rf.readStringOrNull(endpoint.nextDepartureTime)?.trim()?.takeIf { it.isNotEmpty() },
            isPlannedSchedule = rf.readBoolean(endpoint.isPlannedSchedule ?: endpoint.isSpecialPlan, false),
            groups = groups
        )
    }

    /** 高峰标签：数字码 1/2 转为早/晚高峰，0 视为无标签，其余按规则映射出的文本原样展示 */
    private fun resolvePeakLabel(raw: String?): String? = when (val v = raw?.trim().orEmpty()) {
        "", "0", "null" -> null
        "1" -> "早高峰"
        "2" -> "晚高峰"
        else -> v
    }

    /** 班次状态：兼容枚举名与数字码（1 已过 / 2 当前 / 3 未到） */
    private fun parseDepartureStatus(raw: String?): TimetableDepartureStatus =
        when (raw?.trim()?.uppercase().orEmpty()) {
            "1", "PAST", "HIS", "HISTORY" -> TimetableDepartureStatus.PAST
            "2", "CURRENT", "NOW" -> TimetableDepartureStatus.CURRENT
            "3", "UPCOMING", "FUTURE", "PRO" -> TimetableDepartureStatus.UPCOMING
            else -> TimetableDepartureStatus.UPCOMING
        }

    override suspend fun getNotices(city: TransitCity): List<TransitNotice> {
        val (cfg, inspection) = requireRule()
        val endpoint = inspection.document.endpoints.notice ?: return emptyList()
        val vars = baseVars(cfg, inspection.document, city)
        val root = executeRuleRequest(cfg, inspection.document, endpoint.request, vars)
        val scope = RuleMapScope.ofRequest(vars).enter(root, endpoint.vars)
        return RuleJsonPath.selectAll(root, endpoint.itemsPath, RuleValidator.MAX_ITEMS).mapNotNull { el ->
            val f = scope.enter(el, endpoint.vars).on(el)
            val title = f.readString(endpoint.title, "").trim()
            if (title.isEmpty()) return@mapNotNull null
            val link = f.readStringOrNull(endpoint.link).orEmpty()
            TransitNotice(
                id = f.readStringOrNull(endpoint.id) ?: link.takeIf { it.isNotBlank() } ?: title,
                title = title,
                summary = f.readString(endpoint.summary, "").trim(),
                author = f.readString(endpoint.author, "").trim(),
                timeText = f.readString(endpoint.timeText, "").trim(),
                link = link,
                publishedAtMillis = f.readStringOrNull(endpoint.publishedAtMillis)?.toLongOrNull() ?: 0L
            )
        }
    }

    override suspend fun getWeather(city: TransitCity): CityWeather? {
        val (cfg, inspection) = requireRule()
        val endpoint = inspection.document.endpoints.weather ?: return null
        val vars = baseVars(cfg, inspection.document, city)
        val root = executeRuleRequest(cfg, inspection.document, endpoint.request, vars)
        val f = RuleMapScope.ofRequest(vars).enter(root, endpoint.vars).on(root)
        val condition = f.readString(endpoint.condition, "").trim()
        if (condition.isEmpty()) return null
        return CityWeather(
            condition = condition,
            tempText = f.readString(endpoint.tempText, "").trim(),
            iconUrl = f.readStringOrNull(endpoint.iconUrl).orEmpty(),
            link = f.readStringOrNull(endpoint.link).orEmpty()
        )
    }

    /**
     * 地铁线路识别色：完全按规则里声明的两个实时请求执行，先取版本入口，再按返回地址取线路色数据。
     * 规则未声明时返回空表；动态取到的地址仍要过 `assertRuntimeUrlAllowed` 的 HTTPS 与白名单复核。
     */
    override suspend fun getMetroLineColors(city: TransitCity): Map<String, String> {
        val (cfg, inspection) = requireRule()
        val endpoint = inspection.document.endpoints.metroLineColors ?: return emptyMap()
        val vars = baseVars(cfg, inspection.document, city)
        val versionRoot = executeRuleRequest(cfg, inspection.document, endpoint.request, vars)
        val resolvedVars = resolveRuleCityVars(vars, inspection.document)
        val dataUrlPath = RuleTemplate.render(endpoint.dataUrlPath, resolvedVars)
        val dynamicUrl = (RuleJsonPath.selectFirst(versionRoot, dataUrlPath) as? JsonPrimitive)
            ?.content?.trim().orEmpty()
        // 版本入口没给出当前城市的数据地址时不猜地址，直接返回空表由上层退回算路明文色
        if (dynamicUrl.isEmpty()) return emptyMap()
        val staticHost = Url(RuleTemplate.render(endpoint.dataRequest.url, resolvedVars)).host
        val dynamicHost = runCatching { Url(dynamicUrl).host }.getOrNull()
        if (dynamicHost != staticHost) throw IOException("线路色数据地址与规则声明域名不一致")
        val root = executeRuleRequest(cfg, inspection.document, endpoint.dataRequest.copy(url = dynamicUrl), vars)
        val scope = RuleMapScope.ofRequest(vars)
        val colors = linkedMapOf<String, String>()
        for (item in RuleJsonPath.selectAll(root, endpoint.itemsPath, RuleValidator.MAX_ITEMS)) {
            val f = scope.on(item)
            val name = f.readString(endpoint.name, "").trim()
            val color = f.readString(endpoint.color, "").trim()
            if (name.isNotEmpty() && isValidRgbTriple(color)) colors[name] = color
        }
        return colors
    }

    private fun isValidRgbTriple(raw: String): Boolean {
        val parts = raw.split(",")
        if (parts.size != 3) return false
        return parts.all { part -> part.trim().toIntOrNull()?.let { it in 0..255 } == true }
    }

    // ---- 映射实现 ----

    private fun mapLinesList(root: JsonElement, mapping: LinesListMapping, scope: RuleMapScope): List<BusLineSummary> {
        val items = RuleJsonPath.selectAll(root, mapping.itemsPath, RuleValidator.MAX_ITEMS)
        if (mapping.mode.equals("grouped", ignoreCase = true)) {
            val dirPath = mapping.directionsPath ?: return emptyList()
            return items.mapNotNull { item ->
                val itemScope = scope.enter(item, mapping.vars)
                val f = itemScope.on(item)
                val name = f.readString(mapping.name, "").trim()
                val lineNo = f.readString(mapping.lineNo, name).trim()
                val isSubway = f.readBoolean(mapping.isSubway, false)
                val dirs = RuleJsonPath.selectAll(item, dirPath, RuleValidator.MAX_ITEMS).mapNotNull { dirEl ->
                    val df = itemScope.enter(dirEl, mapping.vars).on(dirEl)
                    val dir = BusLineDirection(
                        lineId = df.readString(mapping.lineId, "").trim(),
                        name = df.readString(mapping.name, name).trim().ifBlank { name },
                        lineNo = df.readString(mapping.lineNo, lineNo).trim(),
                        direction = df.readInt(mapping.direction, 0),
                        startStop = df.readString(mapping.startStop, ""),
                        endStop = df.readString(mapping.endStop, ""),
                        firstTime = df.readString(mapping.firstTime, ""),
                        lastTime = df.readString(mapping.lastTime, ""),
                        price = df.readString(mapping.price, ""),
                        source = DataSourceType.CUSTOM
                    )
                    dir.takeIf { it.lineId.isNotBlank() && it.name.isNotBlank() }
                }
                if (dirs.isEmpty()) return@mapNotNull null
                BusLineSummary(
                    name = name.ifBlank { dirs.first().name },
                    lineNo = lineNo.ifBlank { dirs.first().lineNo },
                    isSubway = isSubway,
                    directions = dirs,
                    source = DataSourceType.CUSTOM
                )
            }
        }

        // flat 模式：每项代表一个方向，按线路名聚合成 BusLineSummary
        val grouped = LinkedHashMap<String, MutableList<Pair<Boolean, BusLineDirection>>>()
        for (item in items) {
            val f = scope.enter(item, mapping.vars).on(item)
            val lineId = f.readString(mapping.lineId, "").trim()
            val name = f.readString(mapping.name, "").trim()
            if (lineId.isBlank() || name.isBlank()) continue
            val isSubway = f.readBoolean(mapping.isSubway, false)
            val dir = BusLineDirection(
                lineId = lineId,
                name = name,
                lineNo = f.readString(mapping.lineNo, "").trim(),
                direction = f.readInt(mapping.direction, 0),
                startStop = f.readString(mapping.startStop, ""),
                endStop = f.readString(mapping.endStop, ""),
                firstTime = f.readString(mapping.firstTime, ""),
                lastTime = f.readString(mapping.lastTime, ""),
                price = f.readString(mapping.price, ""),
                source = DataSourceType.CUSTOM
            )
            grouped.getOrPut(name) { ArrayList() }.add(isSubway to dir)
        }
        return grouped.map { (name, list) ->
            val dirs = list.map { it.second }.distinctBy { it.lineId }
            val lineNo = dirs.firstOrNull { it.lineNo.isNotBlank() }?.lineNo.orEmpty()
            BusLineSummary(
                name = name,
                lineNo = lineNo,
                isSubway = list.all { it.first },
                directions = dirs,
                source = DataSourceType.CUSTOM
            )
        }
    }

    private fun mapBusStops(
        root: JsonElement,
        mapping: BusStopMapping,
        responseCoordSystem: CoordSystemType,
        scope: RuleMapScope
    ): List<BusStop> {
        val items = RuleJsonPath.selectAll(root, mapping.itemsPath, RuleValidator.MAX_ITEMS)
        val joins = scope.prepareJoins(root, mapping.join)
        return items.mapIndexedNotNull { idx, item ->
            val f = scope.join(item, joins).enter(item, mapping.vars).on(item)
            val name = f.readString(mapping.name, "").trim()
            if (name.isBlank()) return@mapIndexedNotNull null
            val order = f.readInt(mapping.order, idx + 1).coerceAtLeast(1)
            val stopId = f.readString(mapping.stopId, "$order").trim()
            val rawLat = f.readDouble(mapping.lat, 0.0)
            val rawLng = f.readDouble(mapping.lng, 0.0)
            val (wgsLat, wgsLng) = fromResponseCoords(rawLat, rawLng, responseCoordSystem)
            BusStop(
                stopId = stopId,
                name = name,
                order = order,
                wgsLat = wgsLat,
                wgsLng = wgsLng,
                physicalStId = f.readStringOrNull(mapping.physicalStId),
                namesakeStId = f.readStringOrNull(mapping.namesakeStId),
                statusNote = f.readStringOrNull(mapping.statusNote),
                polylineIndex = f.readIntOrNull(mapping.polylineIndex ?: mapping.niheIndex)
            )
        }
    }

    /** 拟合轨迹：按 `coordSystem.response` 换算为 WGS-84，丢弃空坐标点 */
    private fun mapPolyline(
        root: JsonElement,
        mapping: PolylineMapping?,
        responseCoordSystem: CoordSystemType,
        scope: RuleMapScope
    ): List<GeoPoint> {
        if (mapping == null) return emptyList()
        val pointScope = scope.enter(root, mapping.vars)
        return RuleJsonPath.selectAll(root, mapping.itemsPath, RuleValidator.MAX_ITEMS).mapNotNull { el ->
            val f = pointScope.on(el)
            val rawLat = f.readDouble(mapping.lat, 0.0)
            val rawLng = f.readDouble(mapping.lng, 0.0)
            if (rawLat == 0.0 && rawLng == 0.0) return@mapNotNull null
            val (wgsLat, wgsLng) = fromResponseCoords(rawLat, rawLng, responseCoordSystem)
            GeoPoint(lat = wgsLat, lng = wgsLng)
        }
    }

    /** 站间路况：每项对应轨迹上相邻两个点之间的路段，按数组下标对齐 */
    private fun mapTrafficSegments(
        root: JsonElement,
        mapping: TrafficSegmentsMapping?,
        scope: RuleMapScope
    ): List<TrafficSegment> {
        if (mapping == null) return emptyList()
        val segmentScope = scope.enter(root, mapping.vars)
        val levelRule = mapping.congestionLevel ?: mapping.congestionColor
        return RuleJsonPath.selectAll(root, mapping.itemsPath, RuleValidator.MAX_ITEMS).map { el ->
            val f = segmentScope.on(el)
            TrafficSegment(
                congestionLevel = f.readString(levelRule, "").trim().lowercase(),
                speedMetersPerMin = f.readDoubleOrNull(mapping.speedMetersPerMin)
            )
        }
    }

    /** 站间数组兜底估算的预解析结果：数组只读一次，逐车按站序累加（语义见 [FallbackEstimateMapping]） */
    private class SegmentFallbackContext(
        val distances: List<Double?>,
        val speeds: List<Double?>?,
        val distanceToNextStop: FieldRule?,
        val dwellSecondsPerStop: Int
    )

    private fun prepareSegmentFallback(
        root: JsonElement,
        br: LineBusesRequest,
        scope: RuleMapScope,
        mappedTraffic: List<TrafficSegment>
    ): SegmentFallbackContext? {
        val fb = br.fallbackEstimate ?: return null
        val speeds = when {
            fb.segmentSpeeds != null -> readSegmentValues(root, fb.segmentSpeeds, scope)
            // 复用站间路况里已经读到的速度数组（与本层 vars 同一作用域）
            br.trafficSegments?.speedMetersPerMin != null -> mappedTraffic.map { it.speedMetersPerMin }
            else -> null
        }
        return SegmentFallbackContext(
            distances = readSegmentValues(root, fb.segmentDistances, scope),
            speeds = speeds,
            distanceToNextStop = fb.distanceToNextStop,
            dwellSecondsPerStop = fb.dwellSecondsPerStop.coerceAtLeast(0)
        )
    }

    private fun readSegmentValues(
        root: JsonElement,
        mapping: SegmentValuesMapping,
        scope: RuleMapScope
    ): List<Double?> =
        RuleJsonPath.selectAll(root, mapping.itemsPath, RuleValidator.MAX_ITEMS).map { el ->
            // value 留空对象 {} 时直接读标量数字数组元素（如 stopDistances: [0.0, 447.08, ...]）
            if (mapping.value.paths.isEmpty()) (el as? JsonPrimitive)?.content?.toDoubleOrNull()
            else scope.on(el).readDoubleOrNull(mapping.value)
        }

    private fun mapLiveBuses(
        root: JsonElement,
        mapping: LiveBusMapping,
        stops: List<BusStop>,
        orderResolve: String,
        responseCoordSystem: CoordSystemType,
        scope: RuleMapScope,
        targetOrder: Int = 0,
        segmentFallback: SegmentFallbackContext? = null,
        directionId: String = "",
        directionProfile: DirectionDistanceProfile? = null
    ): List<LiveBus> {
        val items = RuleJsonPath.selectAll(root, mapping.itemsPath, RuleValidator.MAX_ITEMS)
        val stopOrderById = stops.associate { it.stopId to it.order }
        val stopByOrder = stops.associateBy { it.order }
        val resolveMode = orderResolve.trim().lowercase()
        val sortedValidStops = if (resolveMode == "bycoord") {
            stops.filter { it.wgsLat != 0.0 && it.wgsLng != 0.0 }.sortedBy { it.order }
        } else {
            emptyList()
        }

        val joins = scope.prepareJoins(root, mapping.join)
        return items.mapIndexedNotNull { idx, item ->
            val f = scope.join(item, joins).enter(item, mapping.vars).on(item)
            val rawLat = f.readDouble(mapping.lat, 0.0)
            val rawLng = f.readDouble(mapping.lng, 0.0)
            val (wgsLat, wgsLng) = fromResponseCoords(rawLat, rawLng, responseCoordSystem)
            val isArrived = f.readBoolean(mapping.isArrived, false)

            var projectedProgress: Float? = null
            val rawOrder = when (resolveMode) {
                "bystopid" -> {
                    val stopId = f.readStringOrNull(mapping.currentStopId)
                    stopId?.let { stopOrderById[it] }
                        ?: f.readInt(mapping.order, 0)
                }
                "bycoord" -> {
                    val proj = projectBusToSortedStops(wgsLat, wgsLng, sortedValidStops)
                    if (proj != null) {
                        projectedProgress = proj.second
                        proj.first
                    } else {
                        f.readInt(mapping.order, 0)
                    }
                }
                else -> f.readInt(mapping.order, 0)
            }
            if (rawOrder <= 0) {
                // 站点页的来车可以只有时间没有站序（规则显式开 keepWithoutOrder 时）
                val keep = mapping.keepWithoutOrder &&
                    (isArrived || f.readInt(mapping.etaSeconds, -1) >= 0)
                if (!keep) return@mapIndexedNotNull null
            }
            val order = rawOrder.coerceAtLeast(0)

            val plate = sanitizeBusPlate(f.readString(mapping.plateOrFleetNo, ""))
            val busId = f.readString(mapping.busId, "").trim()
                .ifBlank { plate.ifBlank { "bus-$order-$idx" } }
            val rawAngle = f.readDoubleOrNull(mapping.angle)?.toFloat()?.let { a ->
                val normalized = a % 360f
                if (normalized < 0f) normalized + 360f else normalized
            }

            val rawDistanceToTargetMeters = f.readIntOrNull(mapping.distanceToTargetMeters)
            val progressFromDistances = directionProfile?.progressFor(
                directionId = directionId,
                order = order,
                targetOrder = targetOrder,
                distanceToTargetMeters = rawDistanceToTargetMeters,
                isArrived = isArrived
            )
            val explicitProgress = f.readDoubleOrNull(mapping.segmentProgress)?.toFloat()
            val segmentProgress = when {
                isArrived -> 1.0f
                progressFromDistances != null -> progressFromDistances
                explicitProgress != null -> explicitProgress.coerceIn(0f, 1f)
                projectedProgress != null -> projectedProgress.coerceIn(0f, 1f)
                wgsLat != 0.0 && wgsLng != 0.0 -> RouteProjectionMath.computeSegmentProgress(
                    busLat = wgsLat,
                    busLng = wgsLng,
                    isArrived = false,
                    prevStop = stopByOrder[order - 1],
                    targetStop = stopByOrder[order]
                )
                else -> 1.0f
            }

            // 服务端没给到站距离 / ETA 时，按站间数组兜底估算（服务端给了的字段不动）
            var distanceToTargetMeters = rawDistanceToTargetMeters
            var etaSeconds = f.readInt(mapping.etaSeconds, -1)
            if (segmentFallback != null && order >= 1 && targetOrder >= order) {
                val estimated = SegmentEtaEstimator.estimate(
                    busOrder = order,
                    targetOrder = targetOrder,
                    isArrived = isArrived,
                    distanceToNextStop = segmentFallback.distanceToNextStop?.let { f.readDoubleOrNull(it) } ?: 0.0,
                    distances = segmentFallback.distances,
                    speeds = segmentFallback.speeds,
                    dwellSecondsPerStop = segmentFallback.dwellSecondsPerStop
                )
                if (estimated != null) {
                    if (distanceToTargetMeters == null) distanceToTargetMeters = estimated.distanceMeters
                    if (etaSeconds < 0) etaSeconds = estimated.etaSeconds ?: -1
                }
            }

            LiveBus(
                busId = busId,
                plateOrFleetNo = plate,
                order = order,
                segmentProgress = segmentProgress,
                isArrived = isArrived,
                wgsLat = wgsLat,
                wgsLng = wgsLng,
                capacityLevel = f.readInt(mapping.capacityLevel, 0),
                distanceToTargetMeters = distanceToTargetMeters,
                etaSeconds = etaSeconds,
                expectedArrivalTimeText = f.readStringOrNull(mapping.expectedArrivalTimeText),
                nextStopName = f.readStringOrNull(mapping.nextStopName),
                angle = rawAngle,
                polylineIndex = f.readIntOrNull(mapping.polylineIndex ?: mapping.nihePointIndex)
            )
        }
    }

    private fun mapStopsList(
        root: JsonElement,
        mapping: StopsListMapping,
        responseCoordSystem: CoordSystemType,
        userLat: Double?,
        userLng: Double?,
        scope: RuleMapScope
    ): List<NearbyStop> {
        val items = RuleJsonPath.selectAll(root, mapping.itemsPath, RuleValidator.MAX_ITEMS)
        val joins = scope.prepareJoins(root, mapping.join)
        return items.mapNotNull { item ->
            val itemScope = scope.join(item, joins).enter(item, mapping.vars)
            val f = itemScope.on(item)
            val name = f.readString(mapping.name, "").trim()
            if (name.isBlank()) return@mapNotNull null
            val stopId = f.readString(mapping.stopId, name).trim()
            val rawLat = f.readDouble(mapping.lat, 0.0)
            val rawLng = f.readDouble(mapping.lng, 0.0)
            val (wgsLat, wgsLng) = fromResponseCoords(rawLat, rawLng, responseCoordSystem)
            val serverDist = f.readIntOrNull(mapping.distanceMeters)
            val dist = resolveDistance(serverDist, userLat, userLng, wgsLat, wgsLng)
            val isSubway = f.readBoolean(mapping.isSubway, false) || isSubwayStationName(name)

            val lines = mapping.lines?.let { lm ->
                RuleJsonPath.selectAll(item, lm.itemsPath, RuleValidator.MAX_ITEMS).mapNotNull { lineEl ->
                    val lineScope = itemScope.enter(lineEl, lm.vars)
                    val lf = lineScope.on(lineEl)
                    val dir = mapDirection(lineEl, lm.line, scope = lineScope)
                    if (dir.lineId.isBlank() || dir.name.isBlank()) return@mapNotNull null
                    val approaching = lm.approachingBuses?.let { busMap ->
                        mapLiveBuses(lineEl, busMap, emptyList(), "direct", responseCoordSystem, lineScope)
                    }.orEmpty()
                    NearbyStopLineStatus(
                        line = dir,
                        targetOrder = lf.readInt(lm.targetOrder, 0),
                        targetStopId = lf.readString(lm.targetStopId, stopId),
                        targetStopName = lf.readString(lm.targetStopName, name),
                        statusText = lf.readString(lm.statusText, ""),
                        statusDetail = lf.readString(lm.statusDetail, ""),
                        preArrivalTime = lf.readStringOrNull(lm.preArrivalTime),
                        approachingBuses = approaching
                    )
                }
            }.orEmpty()

            NearbyStop(
                stopId = stopId,
                name = name,
                distanceMeters = dist,
                wgsLat = wgsLat,
                wgsLng = wgsLng,
                physicalStId = f.readStringOrNull(mapping.physicalStId),
                namesakeStId = f.readStringOrNull(mapping.namesakeStId),
                isSubway = isSubway,
                lines = lines,
                source = DataSourceType.CUSTOM
            )
        }
    }

    private fun mapDirection(
        element: JsonElement,
        mapping: DirectionMapping?,
        fallbackLineId: String = "",
        fallbackName: String = "",
        fallbackDirection: Int = 0,
        fallbackStart: String = "",
        fallbackEnd: String = "",
        scope: RuleMapScope = RuleMapScope.EMPTY
    ): BusLineDirection {
        val ef = scope.enter(element, mapping?.vars.orEmpty()).on(element)
        val lineId = ef.readString(mapping?.lineId, fallbackLineId).trim()
        val name = ef.readString(mapping?.name, fallbackName).trim()
        return BusLineDirection(
            lineId = lineId,
            name = name,
            lineNo = ef.readString(mapping?.lineNo, "").trim(),
            direction = ef.readInt(mapping?.direction, fallbackDirection),
            startStop = ef.readString(mapping?.startStop, fallbackStart),
            endStop = ef.readString(mapping?.endStop, fallbackEnd),
            firstTime = ef.readString(mapping?.firstTime, ""),
            lastTime = ef.readString(mapping?.lastTime, ""),
            price = ef.readString(mapping?.price, ""),
            source = DataSourceType.CUSTOM
        )
    }

    private fun parseStaticCityElement(element: JsonElement): TransitCity? = when (element) {
        is JsonPrimitive -> {
            if (!element.isString) return null
            val code = element.content.trim()
            StandardCityCatalog.findByAdcode(code)?.toTransitCity(cityId = code)
        }
        is JsonObject -> {
            val wire = runCatching { CustomTransitProvider.protocolJson.decodeFromJsonElement<ProtocolCity>(element) }
                .getOrNull() ?: return null
            val std = StandardCityCatalog.findByAdcode(wire.adcode)
            val cityName = wire.cityName.trim().ifBlank { std?.name.orEmpty() }
            if (cityName.isBlank()) return null
            val cityId = wire.cityId.trim().ifBlank { if (std != null) wire.adcode?.trim().orEmpty() else "" }
            normalizeCity(wire.copy(cityId = cityId, cityName = cityName).toDomain())
        }
        else -> null
    }

    private fun normalizeCity(city: TransitCity): TransitCity {
        // 热门标记由数据源给，这里不并入标准表，交给协调器按整批列表决定是否兜底
        val normalized = StandardCityCatalog.normalize(city, applyStandardHot = false)
        return if (normalized.province.isBlank() || normalized.province == "其他") {
            normalized.copy(
                province = ProvinceCityCatalog.inferProvince(normalized.cityName, normalized.cityCode)
            )
        } else {
            normalized
        }
    }

    private fun extractStringList(root: JsonElement, path: String): List<String> =
        RuleJsonPath.selectAll(root, path, RuleValidator.MAX_ITEMS)
            .mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.takeIf(String::isNotEmpty) }

    // ---- HTTP 安全沙箱执行 ----

    /**
     * 执行一条规则请求。规则声明了 `defaultRequest.warmupUrl` 时：
     * 1. 首次请求前先 `GET warmupUrl` 预热会话（单飞，并发不重复预热）；
     * 2. 请求收到 HTTP 200 但响应体不是合法 JSON 时，视为会话过期——重置预热状态、重新预热一次并重试当前请求。
     */
    /** 可选请求（如轨迹）：失败返回 null，不影响主数据；协程取消照常抛出 */
    private suspend fun executeOptionalRuleRequest(
        cfg: CustomSourceConfig,
        doc: RuleDocument,
        request: RuleRequest,
        vars: Map<String, String?>
    ): JsonElement? = try {
        executeRuleRequest(cfg, doc, request, vars)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun executeRuleRequest(
        cfg: CustomSourceConfig,
        doc: RuleDocument,
        request: RuleRequest,
        baseRequestVars: Map<String, String?>,
        allowCityIndexLoad: Boolean = true
    ): JsonElement {
        val hasWarmup = !doc.defaultRequest?.warmupUrl.isNullOrBlank()
        if (hasWarmup) ensureWarmup(cfg, doc, baseRequestVars)
        if (allowCityIndexLoad) ensureRuleCityIndex(doc)
        var lastError: IOException? = null
        repeat(BUSINESS_RETRY_DELAYS.size + 1) { attempt ->
            try {
                val result = try {
                    executeRuleRequestOnce(cfg, doc, request, baseRequestVars, allowNonJson = hasWarmup)
                } catch (e: NonJsonBodyException) {
                    // 会话过期：清掉预热标记后重新预热（其他协程若已重做则复用），再重试一次当前请求
                    warmedDoc = null
                    ensureWarmup(cfg, doc, baseRequestVars)
                    executeRuleRequestOnce(cfg, doc, request, baseRequestVars, allowNonJson = false)
                }
                lastError = null
                return result
            } catch (e: IOException) {
                if (attempt < BUSINESS_RETRY_DELAYS.size && isRetryableBusinessError(e.message)) {
                    lastError = e
                    delay(BUSINESS_RETRY_DELAYS[attempt])
                    return@repeat
                }
                throw e
            }
        }
        throw lastError ?: IOException("规则数据源请求失败")
    }

    /** 按规则摘要单飞预热会话：已预热直接返回；并发到达时只有一个协程真正发 GET */
    private suspend fun ensureWarmup(
        cfg: CustomSourceConfig,
        doc: RuleDocument,
        vars: Map<String, String?>
    ) {
        val template = doc.defaultRequest?.warmupUrl?.trim().orEmpty()
        if (template.isEmpty() || warmedDoc === doc) return
        warmupLock.withLock {
            if (warmedDoc === doc) return
            performWarmup(cfg, doc, template, vars)
            warmedDoc = doc
        }
    }

    /** 执行一次会话预热 GET（不解析响应内容，Cookie 由客户端 HttpCookies 插件保存） */
    private suspend fun performWarmup(
        cfg: CustomSourceConfig,
        doc: RuleDocument,
        template: String,
        vars: Map<String, String?>
    ) {
        val renderedUrl = RuleTemplate.render(template, vars).trim()
        val parsedUrl = try {
            Url(renderedUrl)
        } catch (e: Exception) {
            throw IOException("规则预热的请求地址非法：${e.message}", e)
        }
        RuleValidator.assertRuntimeUrlAllowed(parsedUrl, cfg.approvedHosts)
        val safeTarget = safeUrl(parsedUrl)
        val effectiveTimeout = doc.timeoutMs.coerceIn(RuleDocument.MIN_TIMEOUT_MS, RuleDocument.MAX_TIMEOUT_MS)
        val builder = HttpRequestBuilder().apply {
            url(parsedUrl)
            method = HttpMethod.Get
            timeout { requestTimeoutMillis = effectiveTimeout }
            for ((k, v) in doc.defaultHeaders) {
                val rendered = RuleTemplate.render(v, vars)
                if (rendered.isNotEmpty()) header(k, rendered)
            }
        }
        try {
            httpClient.prepareRequest(builder).execute { response ->
                val code = response.status.value
                if (code in 300..399) {
                    throw IOException("安全拦截：本地规则数据源不允许重定向（HTTP $code，$safeTarget）")
                }
                if (code !in 200..299) {
                    throw IOException("规则数据源会话预热返回 HTTP $code（$safeTarget）")
                }
                val declaredLen = response.contentLength()
                if (declaredLen != null && declaredLen > RuleValidator.MAX_RESPONSE_BYTES) {
                    throw IOException(
                        "规则数据源响应体超过 ${RuleValidator.MAX_RESPONSE_BYTES / (1024 * 1024)} MB 上限（$safeTarget）"
                    )
                }
                readBoundedUtf8(response.bodyAsChannel(), RuleValidator.MAX_RESPONSE_BYTES, safeTarget)
            }
        } catch (ce: CancellationException) {
            currentCoroutineContext().ensureActive()
            throw IOException("规则数据源会话预热被取消（$safeTarget）")
        } catch (ioe: IOException) {
            throw ioe
        } catch (e: Exception) {
            throw NetworkErrors.sanitize(e, safeTarget)
        }
    }

    private suspend fun executeRuleRequestOnce(
        cfg: CustomSourceConfig,
        doc: RuleDocument,
        request: RuleRequest,
        baseRequestVars: Map<String, String?>,
        allowNonJson: Boolean
    ): JsonElement {
        val vars = withComputedVars(request, resolveRuleCityVars(baseRequestVars, doc))
        val renderedUrl = appendQuery(RuleTemplate.render(request.url, vars).trim(), encodePairs(request.query, vars))
        val parsedUrl = try {
            Url(renderedUrl)
        } catch (e: Exception) {
            throw IOException("规则生成的请求地址非法：${e.message}", e)
        }
        // 运行时二次复核：强制 HTTPS、禁私网、必须在已确认域名白名单内
        RuleValidator.assertRuntimeUrlAllowed(parsedUrl, cfg.approvedHosts)
        val safeTarget = safeUrl(parsedUrl)

        val effectiveTimeout = doc.timeoutMs.coerceIn(RuleDocument.MIN_TIMEOUT_MS, RuleDocument.MAX_TIMEOUT_MS)
        val method = when (request.method?.trim()?.uppercase()) {
            "POST" -> HttpMethod.Post
            else -> HttpMethod.Get
        }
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
                val ct = runCatching { ContentType.parse(request.contentType ?: "application/json") }
                    .getOrDefault(ContentType.Application.Json)
                setBody(TextContent(renderedBody, ct))
            }
        }

        val bodyText = try {
            httpClient.prepareRequest(builder).execute { response ->
                val code = response.status.value
                if (code in 300..399) {
                    throw IOException("安全拦截：本地规则数据源不允许重定向（HTTP $code，$safeTarget）")
                }
                if (code !in 200..299) {
                    throw IOException("规则数据源返回 HTTP $code（$safeTarget）")
                }
                val declaredLen = response.contentLength()
                if (declaredLen != null && declaredLen > RuleValidator.MAX_RESPONSE_BYTES) {
                    throw IOException(
                        "规则数据源响应体超过 ${RuleValidator.MAX_RESPONSE_BYTES / (1024 * 1024)} MB 上限（$safeTarget）"
                    )
                }
                readBoundedUtf8(response.bodyAsChannel(), RuleValidator.MAX_RESPONSE_BYTES, safeTarget)
            }
        } catch (ce: CancellationException) {
            currentCoroutineContext().ensureActive()
            throw IOException("规则数据源请求被取消（$safeTarget）")
        } catch (ioe: IOException) {
            throw ioe
        } catch (e: Exception) {
            throw NetworkErrors.sanitize(e, safeTarget)
        }

        if (bodyText.isBlank()) {
            throw IOException("规则数据源返回了空响应（$safeTarget）")
        }
        // 预处理第一段：解析 JSON 之前剥掉外层前后缀
        var text = bodyText
        for (step in request.response.orEmpty()) {
            val extract = step.extract ?: continue
            text = try {
                RuleCodec.extract(text, extract)
            } catch (e: IOException) {
                throw IOException("${e.message}（$safeTarget）", e)
            }
        }
        var root = try {
            RuleValidator.ruleJson.parseToJsonElement(text)
        } catch (e: Exception) {
            val message = "规则数据源响应不是合法 JSON（$safeTarget）：${e.message}"
            if (allowNonJson) throw NonJsonBodyException(safeTarget, message, e)
            throw IOException(message, e)
        }
        // parseToJsonElement 是宽松解析：纯文本会变成 JSON 字符串字面量；数据接口响应应是对象或数组
        if (root !is JsonObject && root !is JsonArray) {
            val message = "规则数据源响应不是合法 JSON（$safeTarget）：响应体不是 JSON 对象或数组"
            if (allowNonJson) throw NonJsonBodyException(safeTarget, message, null)
            throw IOException(message)
        }

        request.successCheck?.let { check ->
            val actual = (RuleJsonPath.selectFirst(root, check.path) as? JsonPrimitive)?.content
            if (actual != check.equals) {
                val msg = check.messagePath
                    ?.let { (RuleJsonPath.selectFirst(root, it) as? JsonPrimitive)?.content }
                    ?.takeIf { it.isNotBlank() }
                    ?: "业务状态码=${actual ?: "空"}"
                throw IOException("规则数据源返回业务错误：$msg（$safeTarget）")
            }
        }
        // 预处理第二段：业务状态校验通过后，把加密 / 编码的字段解成新的根节点
        for (step in request.response.orEmpty()) {
            val decode = step.decode ?: continue
            root = try {
                RuleCodec.decode(root, decode, RuleCodec.parseOps(decode.steps), vars)
            } catch (e: IOException) {
                throw IOException("${e.message}（$safeTarget）", e)
            } catch (e: IllegalArgumentException) {
                throw IOException("${e.message}（$safeTarget）", e)
            }
        }
        return root
    }

    /** `query` / `form`：值按模板渲染后做 URL 编码，拼成 `a=1&b=2`（空值也保留成 `a=`） */
    private fun encodePairs(pairs: Map<String, String>, vars: Map<String, String?>): String =
        pairs.entries.joinToString("&") { (k, v) ->
            RuleTemplate.urlEncode(k) + "=" + RuleTemplate.urlEncode(RuleTemplate.render(v, vars))
        }

    private fun appendQuery(url: String, query: String): String {
        if (query.isEmpty()) return url
        val sep = when {
            !url.contains('?') -> "?"
            url.endsWith('?') || url.endsWith('&') -> ""
            else -> "&"
        }
        return url + sep + query
    }

    /** 渲染请求的计算变量（按书写顺序，后面的可以引用前面的），合进模板变量 */
    private fun withComputedVars(request: RuleRequest, vars: Map<String, String?>): Map<String, String?> {
        if (request.vars.isEmpty()) return vars
        val out = LinkedHashMap(vars)
        for ((name, template) in request.vars) {
            out[name] = RuleTemplate.render(template, out)
        }
        return out
    }

    private suspend fun readBoundedUtf8(
        channel: ByteReadChannel,
        maxBytes: Int,
        safeTarget: String
    ): String {
        val out = ByteArray(min(maxBytes, 16 * 1024))
        var buf = out
        var total = 0
        val chunk = ByteArray(8 * 1024)
        while (!channel.isClosedForRead) {
            val n = channel.readAvailable(chunk, 0, chunk.size)
            if (n < 0) break
            if (n == 0) {
                // 暂时没数据：挂起等下一段，不能直接 continue，否则会空转吃满 CPU；通道已关则结束
                if (!channel.awaitContent()) break
                continue
            }
            if (total + n > maxBytes) {
                channel.cancel(null)
                throw IOException(
                    "规则数据源响应体超过 ${maxBytes / (1024 * 1024)} MB 上限（$safeTarget）"
                )
            }
            if (total + n > buf.size) {
                val newSize = min(maxBytes, max(buf.size * 2, total + n))
                buf = buf.copyOf(newSize)
            }
            chunk.copyInto(buf, destinationOffset = total, startIndex = 0, endIndex = n)
            total += n
        }
        return buf.decodeToString(startIndex = 0, endIndex = total)
    }

    private suspend fun readBoundedBytes(
        channel: ByteReadChannel,
        maxBytes: Int
    ): ByteArray? {
        var buf = ByteArray(min(maxBytes, 16 * 1024))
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
                return null
            }
            if (total + n > buf.size) {
                buf = buf.copyOf(min(maxBytes, max(buf.size * 2, total + n)))
            }
            chunk.copyInto(buf, destinationOffset = total, startIndex = 0, endIndex = n)
            total += n
        }
        return if (total == 0) null else buf.copyOf(total)
    }

    // ---- 变量与坐标系辅助 ----

    /** 懒加载一次规则自己的城市目录，建立 adcode / 城市名 → 规则 cityId 映射 */
    private suspend fun ensureRuleCityIndex(doc: RuleDocument) {
        if (cachedRuleCityIndex?.first === doc || ruleCityIndexLoading) return
        val endpoint = doc.endpoints.cities
        if (endpoint.static.isEmpty() && endpoint.request == null) return
        ruleCityIndexLoading = true
        try {
            val index = HashMap<String, String>()
            for (c in getSupportedCities()) {
                val id = c.cityId.trim()
                if (id.isEmpty()) continue
                index.putIfAbsent(id, id)
                c.cityCode?.trim()?.takeIf { it.isNotEmpty() }?.let { index.putIfAbsent(it, id) }
                c.cityName.trim().takeIf { it.isNotEmpty() }?.let { index.putIfAbsent(it, id) }
                c.cityName.trim().removeSuffix("市").takeIf { it.isNotEmpty() }?.let { index.putIfAbsent(it, id) }
            }
            cachedRuleCityIndex = doc to index
        } catch (_: Exception) {
            // 目录不可用时保持调用方原始 cityId，避免阻断主链路
        } finally {
            ruleCityIndexLoading = false
        }
    }

    private fun baseVars(
        cfg: CustomSourceConfig,
        doc: RuleDocument,
        city: TransitCity?
    ): Map<String, String?> = buildMap {
        put("baseUrl", doc.baseUrl.trim().trimEnd('/'))
        put("token", cfg.token.trim())
        if (city != null) {
            put("city.cityId", city.cityId)
            put("city.cityName", city.cityName)
            put("city.adcode", city.cityCode)
            put("city.province", city.province)
        }
    }

    /** 发请求前把调用方标准 adcode / 城市名归一为规则自己的 cityId */
    private fun resolveRuleCityVars(vars: Map<String, String?>, doc: RuleDocument): Map<String, String?> {
        val index = cachedRuleCityIndex?.takeIf { it.first === doc }?.second ?: return vars
        val raw = vars["city.cityId"]?.trim().orEmpty()
        val adcode = vars["city.adcode"]?.trim().orEmpty()
        val cityName = vars["city.cityName"]?.trim().orEmpty()
        val candidates = buildList {
            if (raw.isNotEmpty()) add(raw)
            if (adcode.isNotEmpty()) add(adcode)
            if (cityName.isNotEmpty()) {
                add(cityName)
                add(cityName.removeSuffix("市"))
            }
            if (adcode.length >= 4) add(adcode.take(4))
        }
        val mapped = candidates.firstNotNullOfOrNull(index::get) ?: return vars
        return if (mapped == raw) vars else vars + ("city.cityId" to mapped)
    }

    private fun MutableMap<String, String?>.putCoords(
        latKey: String,
        lngKey: String,
        wgsLat: Double?,
        wgsLng: Double?,
        target: CoordSystemType
    ) {
        if (wgsLat == null || wgsLng == null || (wgsLat == 0.0 && wgsLng == 0.0)) return
        val (lat, lng) = toRequestCoords(wgsLat, wgsLng, target)
        put(latKey, lat.toString())
        put(lngKey, lng.toString())
    }

    private fun toRequestCoords(
        wgsLat: Double,
        wgsLng: Double,
        target: CoordSystemType
    ): Pair<Double, Double> {
        if (wgsLat == 0.0 && wgsLng == 0.0) return 0.0 to 0.0
        return when (target) {
            CoordSystemType.WGS84 -> wgsLat to wgsLng
            CoordSystemType.GCJ02 -> CoordTransform.wgs84ToGcj02(wgsLat, wgsLng)
            CoordSystemType.BD09 -> CoordTransform.wgs84ToBd09(wgsLat, wgsLng)
        }
    }

    private fun fromResponseCoords(
        lat: Double,
        lng: Double,
        source: CoordSystemType
    ): Pair<Double, Double> {
        if (lat == 0.0 && lng == 0.0) return 0.0 to 0.0
        return when (source) {
            CoordSystemType.WGS84 -> lat to lng
            CoordSystemType.GCJ02 -> CoordTransform.gcj02ToWgs84(lat, lng)
            CoordSystemType.BD09 -> CoordTransform.bd09ToWgs84(lat, lng)
        }
    }

    /** 将仅提供坐标的车辆投影到站点折线上，估算 `(targetOrder, segmentProgress)` */
    internal fun projectBusToStops(
        busLat: Double,
        busLng: Double,
        stops: List<BusStop>
    ): Pair<Int, Float>? {
        if (busLat == 0.0 || busLng == 0.0) return null
        val valid = stops.filter { it.wgsLat != 0.0 && it.wgsLng != 0.0 }.sortedBy { it.order }
        return projectBusToSortedStops(busLat, busLng, valid)
    }

    private fun projectBusToSortedStops(
        busLat: Double,
        busLng: Double,
        valid: List<BusStop>
    ): Pair<Int, Float>? {
        if (busLat == 0.0 || busLng == 0.0) return null
        if (valid.isEmpty()) return null
        if (valid.size == 1) return valid.first().order to 1.0f

        val k = cos(busLat * PI / 180.0)
        val px = busLng * k
        val py = busLat

        var bestDistSq = Double.POSITIVE_INFINITY
        var bestOrder = valid.first().order
        var bestT = 1.0f

        for (i in 0 until valid.lastIndex) {
            val a = valid[i]
            val b = valid[i + 1]
            val ax = a.wgsLng * k
            val ay = a.wgsLat
            val bx = b.wgsLng * k
            val by = b.wgsLat
            val dx = bx - ax
            val dy = by - ay
            val dd = dx * dx + dy * dy
            val t = if (dd <= 1e-12) 0.0 else (((px - ax) * dx + (py - ay) * dy) / dd).coerceIn(0.0, 1.0)
            val projX = ax + t * dx
            val projY = ay + t * dy
            val distSq = (px - projX) * (px - projX) + (py - projY) * (py - projY)
            if (distSq < bestDistSq) {
                bestDistSq = distSq
                if (i == 0 && t <= 0.01) {
                    bestOrder = a.order
                    bestT = 1.0f
                } else {
                    bestOrder = b.order
                    bestT = t.toFloat()
                }
            }
        }
        return if (sqrt(bestDistSq).isFinite()) bestOrder to bestT else null
    }
}
