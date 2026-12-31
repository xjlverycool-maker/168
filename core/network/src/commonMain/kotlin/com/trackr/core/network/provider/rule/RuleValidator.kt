package com.trackr.core.network.provider.rule

import io.ktor.http.URLProtocol
import io.ktor.http.Url
import kotlinx.io.IOException
import kotlinx.serialization.json.Json

/** 某个目标域名的隐私审计摘要（用于导入二次确认弹窗展示） */
data class RuleHostInfo(
    val host: String,
    val receivesLocation: Boolean,
    val endpoints: List<String>
)

/** 通过静态校验后的规则解析与隐私审计结果 */
data class RuleInspection(
    val document: RuleDocument,
    val digest: String,
    val ruleName: String,
    val hosts: List<RuleHostInfo>,
    val hasLocationHosts: Boolean,
    val capabilities: RuleEffectiveCapabilities
) {
    val approvedHostsCsv: String
        get() = hosts.map { it.host }.sorted().joinToString(",")
}

sealed interface RuleValidationResult {
    data class Valid(val inspection: RuleInspection) : RuleValidationResult
    data class Invalid(val errors: List<String>) : RuleValidationResult
}

/**
 * 本地 JSON 规则静态校验器与运行时安全护栏。
 *
 * 防护要点：
 * 1. 规则文件 ≤ 256 KB，防止超大配置膨胀本地存储或拖慢解析。
 * 2. 所有端点 URL 展开 `{{baseUrl}}` 后，scheme 与 host 必须是静态字面 HTTPS 常量（禁止动态拼域名）。
 * 3. 禁止 localhost / 私有网段 / 链路本地地址（防 SSRF）与 `user@host` 凭据欺骗语法。
 * 4. 静态汇总所有目标域名以及是否发送定位坐标（`lat`/`lng`/`userLat`/`userLng`），供导入前二次确认。
 * 5. 运行时发请求前按 [assertRuntimeUrlAllowed] 二次复核最终 URL 在已确认的白名单内。
 */
object RuleValidator {

    const val MAX_RULE_BYTES = 256 * 1024
    const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
    const val MAX_ITEMS = 2_000
    /** 每个映射最多几个 join */
    const val MAX_JOINS = 4

    /** 起点/终点坐标也是用户位置数据，必须纳入导入前隐私审计 */
    private val LOCATION_VARS = setOf(
        "lat", "lng", "userLat", "userLng",
        "originLat", "originLng", "destLat", "destLng",
        "origin_lat", "origin_lng", "dest_lat", "dest_lng"
    )

    internal val ruleJson = Json {
        ignoreUnknownKeys = true
        isLenient = false
        explicitNulls = false
        coerceInputValues = true
    }

    fun inspect(rawJson: String): RuleValidationResult {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            return RuleValidationResult.Invalid(listOf("规则 JSON 不能为空"))
        }
        val bytes = trimmed.encodeToByteArray()
        if (bytes.size > MAX_RULE_BYTES) {
            return RuleValidationResult.Invalid(listOf("规则 JSON 大小不能超过 ${MAX_RULE_BYTES / 1024} KB"))
        }

        val doc = try {
            // defaultRequest 先合进每个端点请求，下面校验的和运行时用的都是合并后的请求
            ruleJson.decodeFromString(RuleDocument.serializer(), trimmed).withRequestDefaults()
        } catch (e: Exception) {
            return RuleValidationResult.Invalid(listOf("JSON 解析失败：${e.message ?: "格式错误"}"))
        }

        val errors = ArrayList<String>()

        if (doc.schemaVersion !in RuleDocument.SUPPORTED_SCHEMA_VERSIONS) {
            errors += "不支持的 schemaVersion：${doc.schemaVersion}（当前支持 ${RuleDocument.SUPPORTED_SCHEMA_VERSIONS.joinToString(" / ")}）"
        }
        if (doc.endpoints.discovery != null && doc.schemaVersion < RuleDocument.DISCOVERY_SCHEMA_VERSION) {
            errors += "endpoints.discovery 需要 schemaVersion ${RuleDocument.DISCOVERY_SCHEMA_VERSION} 及以上（当前：${doc.schemaVersion}）"
        }
        if (doc.capabilities?.discovery == true && doc.endpoints.discovery == null) {
            errors += "capabilities.discovery 声明为 true，但未配置 endpoints.discovery"
        }
        if (doc.endpoints.transfer != null || doc.endpoints.batchRealtime != null) {
            if (doc.schemaVersion < RuleDocument.DISCOVERY_SCHEMA_VERSION) {
                errors += "endpoints.transfer / endpoints.batchRealtime 需要 schemaVersion ${RuleDocument.DISCOVERY_SCHEMA_VERSION} 及以上（当前：${doc.schemaVersion}）"
            }
        }
        if (doc.capabilities?.transfer == true && doc.endpoints.transfer == null) {
            errors += "capabilities.transfer 声明为 true，但未配置 endpoints.transfer"
        }
        if (doc.capabilities?.batchRealtime == true && doc.endpoints.batchRealtime == null) {
            errors += "capabilities.batchRealtime 声明为 true，但未配置 endpoints.batchRealtime"
        }

        val normalizedBaseUrl = doc.baseUrl.trim().trimEnd('/')
        if (normalizedBaseUrl.isNotEmpty()) {
            validateStaticHttpsAuthority(normalizedBaseUrl, "baseUrl", errors)
        }

        for ((k, v) in doc.defaultHeaders) {
            RuleTemplate.validate(v)?.let { errors += "defaultHeaders[$k]：$it" }
        }
        // defaultHeaders 会渲染进每一个请求，用到的变量要算进每个端点的隐私审计
        val defaultHeaderVars = doc.defaultHeaders.values.flatMapTo(HashSet()) { RuleTemplate.extractVariables(it) }

        // 收集各端点请求并做静态审计
        val endpointRequests = ArrayList<Pair<String, RuleRequest>>()

        // cities: static 或 request 必须二选一
        if (doc.endpoints.cities.static.isEmpty() && doc.endpoints.cities.request == null) {
            errors += "endpoints.cities 必须提供 static 列表或 request"
        }
        doc.endpoints.cities.request?.let { endpointRequests += "cities" to it }
        endpointRequests += "search" to doc.endpoints.search.request
        doc.endpoints.search.stopsRequest?.let { endpointRequests += "search.stops" to it.request }
        endpointRequests += "line" to doc.endpoints.line.request
        doc.endpoints.line.busesRequest?.let { endpointRequests += "line.buses" to it.request }
        doc.endpoints.line.polylineRequest?.let { endpointRequests += "line.polyline" to it.request }
        endpointRequests += "stop" to doc.endpoints.stop.request
        doc.endpoints.nearby?.let { endpointRequests += "nearby" to it.request }
        doc.endpoints.geocode?.let { endpointRequests += "geocode" to it.request }
        doc.endpoints.timetable?.let { endpointRequests += "timetable" to it.request }
        doc.endpoints.lines?.let { endpointRequests += "lines" to it.request }
        doc.endpoints.notice?.let { endpointRequests += "notice" to it.request }
        doc.endpoints.weather?.let { endpointRequests += "weather" to it.request }
        doc.endpoints.discovery?.let { endpointRequests += "discovery" to it.request }
        doc.endpoints.transfer?.let { endpointRequests += "transfer" to it.request }
        doc.endpoints.batchRealtime?.let { endpointRequests += "batchRealtime" to it.request }
        doc.endpoints.metroLineColors?.let { colors ->
            endpointRequests += "metroLineColors" to colors.request
            endpointRequests += "metroLineColors.data" to colors.dataRequest
            RuleTemplate.validate(colors.dataUrlPath)?.let {
                errors += "endpoints.metroLineColors.dataUrlPath：$it"
            }
            RuleJsonPath.validate(colors.itemsPath)?.let {
                errors += "endpoints.metroLineColors.itemsPath：$it"
            }
        }
        // 可选会话预热地址：按 GET 请求纳入域名白名单与隐私审计（运行时它也要过 assertRuntimeUrlAllowed）
        val warmupUrl = doc.defaultRequest?.warmupUrl?.trim().orEmpty()
        if (warmupUrl.isNotEmpty()) {
            endpointRequests += "warmup" to RuleRequest(method = "GET", url = warmupUrl, response = emptyList())
        }

        val hostEndpoints = LinkedHashMap<String, MutableList<String>>()
        val hostReceivesLocation = HashMap<String, Boolean>()

        for ((label, req) in endpointRequests) {
            val method = req.method.orEmpty().trim().uppercase()
            if (method != "GET" && method != "POST") {
                errors += "endpoints.$label.request.method 仅支持 GET 或 POST（当前：$method）"
            }
            if (req.url.isBlank()) {
                errors += "endpoints.$label.request.url 不能为空（请求里和 defaultRequest 里都没写）"
            }
            RuleTemplate.validate(req.url)?.let { errors += "endpoints.$label.request.url：$it" }
            validatePairs(req.query, "endpoints.$label.request.query", errors)
            validatePairs(req.form, "endpoints.$label.request.form", errors)
            if (req.form.isNotEmpty() && method != "POST") {
                errors += "endpoints.$label.request.form 只能用在 POST 请求里（GET 的参数写 query）"
            }
            if (req.form.isNotEmpty() && req.body != null) {
                errors += "endpoints.$label.request 不能同时写 form 和 body"
            }
            req.body?.let { body ->
                RuleTemplate.validate(body)?.let { errors += "endpoints.$label.request.body：$it" }
            }
            for ((hk, hv) in req.headers) {
                RuleTemplate.validate(hv)?.let { errors += "endpoints.$label.request.headers[$hk]：$it" }
            }
            req.successCheck?.let { sc ->
                RuleJsonPath.validate(sc.path)?.let { errors += "endpoints.$label.successCheck.path：$it" }
                sc.messagePath?.let { mp ->
                    RuleJsonPath.validate(mp)?.let { errors += "endpoints.$label.successCheck.messagePath：$it" }
                }
            }
            validateComputedVars(req, "endpoints.$label.request.vars", errors)
            validateResponseSteps(req, "endpoints.$label.request.response", errors)

            val expandedBase = expandBaseUrlOnly(req.url, normalizedBaseUrl)
            val host = validateStaticHttpsAuthority(expandedBase, "endpoints.$label.request.url", errors)
            if (host != null) {
                val list = hostEndpoints.getOrPut(host) { ArrayList() }
                if (label !in list) list += label

                val varsUsed = expandComputedVars(
                    req,
                    buildSet {
                        addAll(defaultHeaderVars)
                        addAll(RuleTemplate.extractVariables(req.url))
                        req.headers.values.forEach { addAll(RuleTemplate.extractVariables(it)) }
                        req.body?.let { addAll(RuleTemplate.extractVariables(it)) }
                        req.query.values.forEach { addAll(RuleTemplate.extractVariables(it)) }
                        req.form.values.forEach { addAll(RuleTemplate.extractVariables(it)) }
                    }
                )
                val sendsLoc = label == "nearby" || label == "geocode" || varsUsed.any { it in LOCATION_VARS }
                if (sendsLoc) hostReceivesLocation[host] = true
            }
        }

        if (hostEndpoints.isEmpty()) {
            errors += "规则中未检测到任何有效的 HTTPS 目标域名"
        }

        // 城市图标等静态图片：域名必须显式声明，和端点域名一起进导入确认清单
        if (doc.endpoints.cities.logoUrl != null && doc.assetHosts.isEmpty()) {
            errors += "endpoints.cities.logoUrl 需要同时在 assetHosts 里声明图标域名"
        }
        for (assetHost in doc.assetHosts) {
            val trimmed = assetHost.trim()
            if (trimmed.isEmpty()) {
                errors += "assetHosts 不能包含空项"
                continue
            }
            val host = validateStaticHttpsAuthority("https://$trimmed/", "assetHosts", errors)
            if (host != null) {
                val list = hostEndpoints.getOrPut(host) { ArrayList() }
                if ("assets" !in list) list += "assets"
            }
        }

        // 附近站逐站补查：发给 stop 端点的是用户身边的站，等于间接告诉它用户在哪
        if (doc.endpoints.nearby?.fillLinesFromStop == true) {
            hostEndpoints.filterValues { "stop" in it }.keys.forEach { hostReceivesLocation[it] = true }
        }

        // 校验所有 JSONPath 与枚举配置
        validateMappings(doc, errors)

        if (errors.isNotEmpty()) {
            return RuleValidationResult.Invalid(errors)
        }

        val hosts = hostEndpoints.map { (host, eps) ->
            RuleHostInfo(
                host = host,
                receivesLocation = hostReceivesLocation[host] == true,
                endpoints = eps
            )
        }
        val capabilities = resolveCapabilities(doc)
        val ruleName = doc.name.trim().ifBlank { hosts.first().host }
        val digest = sha256Hex(bytes)

        return RuleValidationResult.Valid(
            RuleInspection(
                document = doc,
                digest = digest,
                ruleName = ruleName,
                hosts = hosts,
                hasLocationHosts = hosts.any { it.receivesLocation },
                capabilities = capabilities
            )
        )
    }

    /** 运行时发包前二次复核：必须为 HTTPS、不能是私网地址、且必须在已确认域名白名单内 */
    fun assertRuntimeUrlAllowed(url: Url, approvedHosts: Set<String>) {
        if (url.protocol != URLProtocol.HTTPS) {
            throw IOException("安全拦截：本地规则模式仅允许 HTTPS 请求")
        }
        if (url.user != null || url.password != null) {
            throw IOException("安全拦截：不允许在 URL 中携带凭据")
        }
        val host = url.host.trim().lowercase()
        if (host.isEmpty() || isForbiddenHost(host)) {
            throw IOException("安全拦截：不允许访问本地或内网地址")
        }
        if (host !in approvedHosts) {
            throw IOException("安全拦截：目标域名 $host 未在导入确认的白名单中")
        }
    }

    internal fun resolveCapabilities(doc: RuleDocument): RuleEffectiveCapabilities {
        val declared = doc.capabilities
        val nearby = (declared?.nearby ?: (doc.endpoints.nearby != null)) && doc.endpoints.nearby != null
        val geocode = (declared?.geocode ?: (doc.endpoints.geocode != null)) && doc.endpoints.geocode != null
        val timetable = (declared?.timetable ?: (doc.endpoints.timetable != null)) && doc.endpoints.timetable != null
        val approaching = doc.endpoints.stop.stops.lines?.approachingBuses
        val stopHasBuses = declared?.stopDetailIncludesBuses
            ?: (approaching != null && !approaching.keepWithoutOrder)
        val listAllLines = (declared?.listAllLines ?: (doc.endpoints.lines != null)) && doc.endpoints.lines != null
        val discovery = (declared?.discovery ?: (doc.endpoints.discovery != null)) && doc.endpoints.discovery != null
        val hasPolyline = doc.endpoints.line.polyline != null || doc.endpoints.line.polylineRequest != null
        val polyline = (declared?.polyline ?: hasPolyline) && hasPolyline
        val trafficSegments = (declared?.trafficSegments ?: (doc.endpoints.line.busesRequest?.trafficSegments != null)) &&
            doc.endpoints.line.busesRequest?.trafficSegments != null
        val transfer = (declared?.transfer ?: (doc.endpoints.transfer != null)) && doc.endpoints.transfer != null
        val batchRealtime = (declared?.batchRealtime ?: (doc.endpoints.batchRealtime != null)) &&
            doc.endpoints.batchRealtime != null
        return RuleEffectiveCapabilities(
            nearby = nearby,
            geocode = geocode,
            timetable = timetable,
            stopDetailIncludesBuses = stopHasBuses,
            listAllLines = listAllLines,
            discovery = discovery,
            polyline = polyline,
            trafficSegments = trafficSegments,
            transfer = transfer,
            batchRealtime = batchRealtime
        )
    }

    /** 内置变量名：计算变量不能和它们重名（带点的 `city.*` / `detail.*` / `line.*` 已由命名规则排除） */
    private val RESERVED_VAR_NAMES = setOf(
        "baseUrl", "token", "keyword", "userLat", "userLng", "lineId", "targetOrder", "stationId",
        "lineNameHint", "directionHint", "stopId", "stopName", "physicalStId", "namesakeStId",
        "stationLat", "stationLng", "lat", "lng", "limit", "at"
    )
    private val COMPUTED_VAR_NAME = Regex("^[A-Za-z_][A-Za-z0-9_]{0,63}$")

    private fun validateComputedVars(req: RuleRequest, where: String, errors: MutableList<String>) {
        for ((name, template) in req.vars) {
            if (!COMPUTED_VAR_NAME.matches(name)) {
                errors += "$where 的变量名「$name」只能用字母、数字、下划线，且不能以数字开头"
            } else if (name in RESERVED_VAR_NAMES) {
                errors += "$where 的变量名「$name」和内置变量重名"
            }
            RuleTemplate.validate(template)?.let { errors += "$where[$name]：$it" }
        }
    }

    /** query / form：名字不能为空，值是模板；引擎会自动编码，写了 |url 会被编码两次 */
    private fun validatePairs(pairs: Map<String, String>, where: String, errors: MutableList<String>) {
        for ((k, v) in pairs) {
            if (k.isBlank()) errors += "$where 的参数名不能为空"
            RuleTemplate.validate(v)?.let { errors += "$where[$k]：$it" }
            if (URL_FILTER.containsMatchIn(v)) {
                errors += "$where[$k]：值会自动做 URL 编码，不要再写 |url（否则会编码两次）"
            }
        }
    }

    private val URL_FILTER = Regex("""\|\s*url\s*\}\}""")

    private fun validateResponseSteps(req: RuleRequest, where: String, errors: MutableList<String>) {
        val response = req.response.orEmpty()
        if (response.size > RuleCodec.MAX_RESPONSE_STEPS) {
            errors += "$where 最多 ${RuleCodec.MAX_RESPONSE_STEPS} 步"
            return
        }
        var seenDecode = false
        response.forEachIndexed { i, step ->
            val at = "$where[$i]"
            if ((step.extract == null) == (step.decode == null)) {
                errors += "$at 必须且只能写 extract 或 decode 中的一个"
                return@forEachIndexed
            }
            step.extract?.let { ex ->
                if (seenDecode) errors += "$at：extract 必须写在所有 decode 前面"
                RuleCodec.validateExtract(ex)?.let { errors += "$at：$it" }
            }
            step.decode?.let { dec ->
                seenDecode = true
                RuleJsonPath.validate(dec.path)?.let { errors += "$at.decode.path：$it" }
                try {
                    RuleCodec.parseOps(dec.steps)
                } catch (e: IllegalArgumentException) {
                    errors += "$at：${e.message}"
                }
            }
        }
    }

    /** 把引用到的计算变量展开成它们模板里的变量（递归），供隐私审计判断是否会把定位发出去 */
    private fun expandComputedVars(req: RuleRequest, direct: Set<String>): Set<String> {
        if (req.vars.isEmpty()) return direct
        val result = HashSet(direct)
        val pending = ArrayDeque(direct.filter { it in req.vars })
        val visited = HashSet<String>()
        while (pending.isNotEmpty()) {
            val name = pending.removeFirst()
            if (!visited.add(name)) continue
            for (v in RuleTemplate.extractVariables(req.vars.getValue(name))) {
                result += v
                if (v in req.vars) pending.addLast(v)
            }
        }
        return result
    }

    private val BASE_URL_REGEX = Regex("""\{\{\s*baseUrl\s*\}\}""")

    private fun expandBaseUrlOnly(urlTemplate: String, normalizedBaseUrl: String): String =
        urlTemplate.replace(BASE_URL_REGEX, normalizedBaseUrl).trim()

    private fun validateStaticHttpsAuthority(
        urlWithBaseExpanded: String,
        fieldName: String,
        errors: MutableList<String>
    ): String? {
        if (!urlWithBaseExpanded.startsWith("https://", ignoreCase = true)) {
            errors += "$fieldName 必须使用 https:// 协议"
            return null
        }
        val afterScheme = urlWithBaseExpanded.substring("https://".length)
        val authorityEnd = afterScheme.indexOfAny(charArrayOf('/', '?', '#')).let {
            if (it < 0) afterScheme.length else it
        }
        val authority = afterScheme.substring(0, authorityEnd)
        if (authority.isEmpty()) {
            errors += "$fieldName 缺少域名"
            return null
        }
        if (authority.contains("{{") || authority.contains("}}")) {
            errors += "$fieldName 的域名部分不允许包含动态模板变量"
            return null
        }
        if (authority.contains('@')) {
            errors += "$fieldName 不允许包含 '@' 凭据语法"
            return null
        }
        if (authority.any { it.isWhitespace() || it.code < 0x20 }) {
            errors += "$fieldName 包含非法空白字符"
            return null
        }
        // 解析 host（兼容可选端口和 IPv6 字面量）
        val host = if (authority.startsWith("[")) {
            val endBracket = authority.indexOf(']')
            if (endBracket < 0) {
                errors += "$fieldName 的 IPv6 主机格式非法"
                return null
            }
            authority.substring(1, endBracket).lowercase()
        } else {
            val colon = authority.lastIndexOf(':')
            if (colon >= 0) {
                val portStr = authority.substring(colon + 1)
                val port = portStr.toIntOrNull()
                if (port == null || port !in 1..65535) {
                    errors += "$fieldName 端口号非法：$portStr"
                    return null
                }
                authority.substring(0, colon).lowercase()
            } else {
                authority.lowercase()
            }
        }
        if (host.isEmpty() || !isValidHostnameSyntax(host)) {
            errors += "$fieldName 域名格式非法：$host"
            return null
        }
        if (isForbiddenHost(host)) {
            errors += "$fieldName 不允许指向本地或私网地址：$host"
            return null
        }
        return host
    }

    private fun isValidHostnameSyntax(host: String): Boolean {
        if (host.contains(':')) return true // IPv6 已由方括号校验，下面由 isForbiddenHost 进一步拦截
        if (host.startsWith('.') || host.endsWith('.') || host.contains("..")) return false
        return host.all { it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '.' }
    }

    /**
     * 静态拦截：localhost、内网 / 回环 / 链路本地等 IP 字面量（IPv6 各种等价写法统一解析后判断）、
     * 不是严格点分十进制却像 IP 的主机名、无点单标签内网主机。
     *
     * 这里只看字面写法；域名解析到内网的情况由规则专用客户端在解析后拦截（见 [RuleAddressPolicy]）。
     */
    internal fun isForbiddenHost(rawHost: String): Boolean {
        val host = rawHost.trim().lowercase().removePrefix("[").removeSuffix("]")
        if (host.isEmpty()) return true
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") || host.endsWith(".internal")) {
            return true
        }
        // IPv6 字面量：解析成 16 字节再判断，解析不了一律拒绝
        if (host.contains(':')) {
            val addr = RuleAddressPolicy.parseIpv6(host) ?: return true
            return RuleAddressPolicy.isForbiddenAddress(addr)
        }
        // 严格点分十进制 IPv4
        RuleAddressPolicy.parseIpv4Strict(host)?.let { return RuleAddressPolicy.isForbiddenAddress(it) }
        // 2130706433、127.1、0x7f.0.0.1 这类系统可能当成 IP 的写法
        if (RuleAddressPolicy.looksLikeNumericHost(host)) return true
        // 无点主机名（如内网 Docker 服务名 `redis` / `backend`）
        if (!host.contains('.')) return true
        return false
    }

    private fun validateMappings(doc: RuleDocument, errors: MutableList<String>) {
        fun checkPath(path: String?, where: String) {
            if (path == null) return
            RuleJsonPath.validate(path)?.let { errors += "$where：$it" }
        }

        fun checkField(rule: FieldRule?, where: String) {
            if (rule == null) return
            rule.paths.forEach { p -> checkPath(p, where) }
            rule.template?.let { tpl ->
                RuleTemplate.validate(tpl)?.let { errors += "$where.template：$it" }
                val hidden = RuleTemplate.extractVariables(tpl)
                    .filter { it.startsWith("req.") && it.removePrefix("req.") in RuleMapScope.HIDDEN_REQUEST_VARS }
                if (hidden.isNotEmpty()) {
                    errors += "$where.template 不能引用 ${hidden.joinToString()}（令牌和定位不进映射结果，" +
                        "以免被写进线路 / 站点 ID 后带到别的请求或分享链接里）"
                }
            }
        }

        fun checkVars(vars: Map<String, FieldRule>, where: String) {
            for ((name, rule) in vars) {
                if (!COMPUTED_VAR_NAME.matches(name)) {
                    errors += "$where.vars 的变量名「$name」只能用字母、数字、下划线，且不能以数字开头"
                }
                checkField(rule, "$where.vars[$name]")
            }
        }

        fun checkJoins(joins: List<JoinRule>, where: String) {
            if (joins.size > MAX_JOINS) errors += "$where.join 最多 $MAX_JOINS 个"
            joins.forEachIndexed { i, j ->
                val at = "$where.join[$i]"
                checkPath(j.itemsPath, "$at.itemsPath")
                checkField(j.key, "$at.key")
                checkField(j.on, "$at.on")
                if (j.vars.isEmpty()) errors += "$at.vars 不能为空（关联上之后要取哪些值）"
                checkVars(j.vars, at)
            }
        }

        fun checkDirection(m: DirectionMapping?, where: String) {
            if (m == null) return
            checkVars(m.vars, where)
            checkField(m.lineId, "$where.lineId")
            checkField(m.name, "$where.name")
            checkField(m.lineNo, "$where.lineNo")
            checkField(m.direction, "$where.direction")
            checkField(m.startStop, "$where.startStop")
            checkField(m.endStop, "$where.endStop")
            checkField(m.firstTime, "$where.firstTime")
            checkField(m.lastTime, "$where.lastTime")
            checkField(m.price, "$where.price")
        }

        fun checkBuses(m: LiveBusMapping?, where: String) {
            if (m == null) return
            checkVars(m.vars, where)
            checkJoins(m.join, where)
            checkPath(m.itemsPath, "$where.itemsPath")
            checkField(m.busId, "$where.busId")
            checkField(m.plateOrFleetNo, "$where.plateOrFleetNo")
            checkField(m.order, "$where.order")
            checkField(m.currentStopId, "$where.currentStopId")
            checkField(m.isArrived, "$where.isArrived")
            checkField(m.segmentProgress, "$where.segmentProgress")
            checkField(m.lat, "$where.lat")
            checkField(m.lng, "$where.lng")
            checkField(m.etaSeconds, "$where.etaSeconds")
            checkField(m.distanceToTargetMeters, "$where.distanceToTargetMeters")
            checkField(m.expectedArrivalTimeText, "$where.expectedArrivalTimeText")
            checkField(m.capacityLevel, "$where.capacityLevel")
            checkField(m.nextStopName, "$where.nextStopName")
            checkField(m.angle, "$where.angle")
            checkField(m.polylineIndex, "$where.polylineIndex")
            checkField(m.nihePointIndex, "$where.nihePointIndex")
            if (m.keepWithoutOrder && !where.endsWith("approachingBuses")) {
                errors += "$where.keepWithoutOrder 只能用在站点的 approachingBuses 里"
            }
        }

        fun checkStops(m: StopsListMapping?, where: String) {
            if (m == null) return
            checkVars(m.vars, where)
            checkJoins(m.join, where)
            checkPath(m.itemsPath, "$where.itemsPath")
            checkField(m.stopId, "$where.stopId")
            checkField(m.name, "$where.name")
            checkField(m.distanceMeters, "$where.distanceMeters")
            checkField(m.lat, "$where.lat")
            checkField(m.lng, "$where.lng")
            checkField(m.physicalStId, "$where.physicalStId")
            checkField(m.namesakeStId, "$where.namesakeStId")
            checkField(m.isSubway, "$where.isSubway")
            m.lines?.let { lm ->
                checkVars(lm.vars, "$where.lines")
                checkPath(lm.itemsPath, "$where.lines.itemsPath")
                checkDirection(lm.line, "$where.lines.line")
                checkField(lm.targetOrder, "$where.lines.targetOrder")
                checkField(lm.targetStopId, "$where.lines.targetStopId")
                checkField(lm.targetStopName, "$where.lines.targetStopName")
                checkField(lm.statusText, "$where.lines.statusText")
                checkField(lm.statusDetail, "$where.lines.statusDetail")
                checkField(lm.preArrivalTime, "$where.lines.preArrivalTime")
                checkBuses(lm.approachingBuses, "$where.lines.approachingBuses")
            }
        }

        fun checkLinesList(m: LinesListMapping, where: String) {
            val mode = m.mode.trim().lowercase()
            if (mode != "flat" && mode != "grouped") {
                errors += "$where.mode 仅支持 flat 或 grouped（当前：${m.mode}）"
            }
            if (mode == "grouped" && m.directionsPath.isNullOrBlank()) {
                errors += "$where.mode 为 grouped 时必须提供 directionsPath"
            }
            checkVars(m.vars, where)
            checkPath(m.itemsPath, "$where.itemsPath")
            checkPath(m.directionsPath, "$where.directionsPath")
            checkField(m.name, "$where.name")
            checkField(m.lineNo, "$where.lineNo")
            checkField(m.isSubway, "$where.isSubway")
            checkField(m.lineId, "$where.lineId")
            checkField(m.direction, "$where.direction")
            checkField(m.startStop, "$where.startStop")
            checkField(m.endStop, "$where.endStop")
            checkField(m.firstTime, "$where.firstTime")
            checkField(m.lastTime, "$where.lastTime")
            checkField(m.price, "$where.price")
        }

        val eps = doc.endpoints
        if (eps.cities.request != null) {
            checkVars(eps.cities.vars, "endpoints.cities")
            checkPath(eps.cities.itemsPath, "endpoints.cities.itemsPath")
            checkField(eps.cities.adcode, "endpoints.cities.adcode")
            checkField(eps.cities.cityId, "endpoints.cities.cityId")
            checkField(eps.cities.cityName, "endpoints.cities.cityName")
            checkField(eps.cities.pinyin, "endpoints.cities.pinyin")
            checkField(eps.cities.province, "endpoints.cities.province")
            checkField(eps.cities.parentCity, "endpoints.cities.parentCity")
            checkField(eps.cities.isHot, "endpoints.cities.isHot")
            checkField(eps.cities.supportSubway, "endpoints.cities.supportSubway")
            checkField(eps.cities.logoUrl, "endpoints.cities.logoUrl")
        }

        checkLinesList(eps.search.lines, "endpoints.search.lines")
        val badFilterFields = eps.search.keywordFilter.filterNot { it in SearchEndpoint.KEYWORD_FILTER_FIELDS }
        if (badFilterFields.isNotEmpty()) {
            errors += "endpoints.search.keywordFilter 不支持的字段：${badFilterFields.joinToString()}" +
                "（可选 ${SearchEndpoint.KEYWORD_FILTER_FIELDS.joinToString(" / ")}）"
        }
        checkStops(eps.search.stops, "endpoints.search.stops")
        eps.search.stopsRequest?.let { sr ->
            if (eps.search.stops != null) {
                errors += "endpoints.search 里 stops 和 stopsRequest 只能写一个（站点来自另一个请求时写 stopsRequest.stops）"
            }
            checkStops(sr.stops, "endpoints.search.stopsRequest.stops")
        }

        eps.line.extractVars.forEach { (k, p) -> checkPath(p, "endpoints.line.extractVars[$k]") }
        checkVars(eps.line.vars, "endpoints.line")
        checkVars(eps.line.stops.vars, "endpoints.line.stops")
        checkJoins(eps.line.stops.join, "endpoints.line.stops")
        checkDirection(eps.line.line, "endpoints.line.line")
        checkDirection(eps.line.reverseDirection, "endpoints.line.reverseDirection")
        checkField(eps.line.operatingState, "endpoints.line.operatingState")
        checkField(eps.line.statusDescription, "endpoints.line.statusDescription")
        checkField(eps.line.nextDepartureFromStart, "endpoints.line.nextDepartureFromStart")
        checkField(eps.line.targetOrder, "endpoints.line.targetOrder")
        checkPath(eps.line.stops.itemsPath, "endpoints.line.stops.itemsPath")
        checkField(eps.line.stops.stopId, "endpoints.line.stops.stopId")
        checkField(eps.line.stops.name, "endpoints.line.stops.name")
        checkField(eps.line.stops.order, "endpoints.line.stops.order")
        checkField(eps.line.stops.lat, "endpoints.line.stops.lat")
        checkField(eps.line.stops.lng, "endpoints.line.stops.lng")
        checkField(eps.line.stops.physicalStId, "endpoints.line.stops.physicalStId")
        checkField(eps.line.stops.namesakeStId, "endpoints.line.stops.namesakeStId")
        checkField(eps.line.stops.statusNote, "endpoints.line.stops.statusNote")
        checkField(eps.line.stops.polylineIndex, "endpoints.line.stops.polylineIndex")
        checkField(eps.line.stops.niheIndex, "endpoints.line.stops.niheIndex")
        checkBuses(eps.line.buses, "endpoints.line.buses")
        eps.line.polyline?.let { pl ->
            checkVars(pl.vars, "endpoints.line.polyline")
            checkPath(pl.itemsPath, "endpoints.line.polyline.itemsPath")
            checkField(pl.lat, "endpoints.line.polyline.lat")
            checkField(pl.lng, "endpoints.line.polyline.lng")
        }
        eps.line.polylineRequest?.let { pr ->
            if (eps.line.polyline != null) {
                errors += "endpoints.line 的 polyline 和 polylineRequest 只能写一个" +
                    "（轨迹和主请求同一个响应时写 polyline，另一个请求时写 polylineRequest）"
            }
            val pl = pr.polyline
            checkVars(pl.vars, "endpoints.line.polylineRequest.polyline")
            checkPath(pl.itemsPath, "endpoints.line.polylineRequest.polyline.itemsPath")
            checkField(pl.lat, "endpoints.line.polylineRequest.polyline.lat")
            checkField(pl.lng, "endpoints.line.polylineRequest.polyline.lng")
        }
        val lineResolve = eps.line.busesOrderResolve.trim().lowercase()
        if (lineResolve !in setOf("direct", "bystopid", "bycoord")) {
            errors += "endpoints.line.busesOrderResolve 仅支持 direct / byStopId / byCoord"
        }
        eps.line.busesRequest?.let { br ->
            val r = br.orderResolve.trim().lowercase()
            if (r !in setOf("direct", "bystopid", "bycoord")) {
                errors += "endpoints.line.busesRequest.orderResolve 仅支持 direct / byStopId / byCoord"
            }
            checkBuses(br.buses, "endpoints.line.busesRequest.buses")
            checkVars(br.vars, "endpoints.line.busesRequest")
            checkField(br.operatingState, "endpoints.line.busesRequest.operatingState")
            checkField(br.statusDescription, "endpoints.line.busesRequest.statusDescription")
            checkField(br.nextDepartureFromStart, "endpoints.line.busesRequest.nextDepartureFromStart")
            br.trafficSegments?.let { ts ->
                checkVars(ts.vars, "endpoints.line.busesRequest.trafficSegments")
                checkPath(ts.itemsPath, "endpoints.line.busesRequest.trafficSegments.itemsPath")
                checkField(ts.congestionLevel, "endpoints.line.busesRequest.trafficSegments.congestionLevel")
                checkField(ts.congestionColor, "endpoints.line.busesRequest.trafficSegments.congestionColor")
                checkField(ts.speedMetersPerMin, "endpoints.line.busesRequest.trafficSegments.speedMetersPerMin")
            }
            br.fallbackEstimate?.let { fb ->
                val at = "endpoints.line.busesRequest.fallbackEstimate"
                checkPath(fb.segmentDistances.itemsPath, "$at.segmentDistances.itemsPath")
                checkField(fb.segmentDistances.value, "$at.segmentDistances.value")
                fb.segmentSpeeds?.let { speeds ->
                    checkPath(speeds.itemsPath, "$at.segmentSpeeds.itemsPath")
                    checkField(speeds.value, "$at.segmentSpeeds.value")
                }
                checkField(fb.distanceToNextStop, "$at.distanceToNextStop")
                if (fb.dwellSecondsPerStop < 0) errors += "$at.dwellSecondsPerStop 不能是负数"
                if (fb.segmentSpeeds == null) {
                    if (br.trafficSegments == null) {
                        errors += "$at 需要写 segmentSpeeds，或先配置 trafficSegments（复用其站间速度）"
                    } else if (br.trafficSegments.speedMetersPerMin == null) {
                        errors += "$at 复用 trafficSegments 速度时需要写 trafficSegments.speedMetersPerMin"
                    }
                }
            }
            br.stopDistances?.let { sd ->
                checkPath(sd.itemsPath, "endpoints.line.busesRequest.stopDistances.itemsPath")
                checkField(sd.value, "endpoints.line.busesRequest.stopDistances.value")
            }
        }

        checkStops(eps.stop.stops, "endpoints.stop.stops")
        if (eps.stop.stops.lines?.approachingBuses?.keepWithoutOrder == true &&
            doc.capabilities?.stopDetailIncludesBuses == true
        ) {
            errors += "endpoints.stop.stops.lines.approachingBuses.keepWithoutOrder 开着时，" +
                "capabilities.stopDetailIncludesBuses 不能是 true（没有站序的车不能用来追踪）"
        }
        eps.nearby?.let { checkStops(it.stops, "endpoints.nearby.stops") }
        eps.geocode?.let {
            checkVars(it.vars, "endpoints.geocode")
            checkField(it.city, "endpoints.geocode.city")
            checkField(it.district, "endpoints.geocode.district")
        }
        eps.timetable?.let { tt ->
            checkVars(tt.vars, "endpoints.timetable")
            checkField(tt.nextDeparture, "endpoints.timetable.nextDeparture")
            checkField(tt.nextDepartureSource, "endpoints.timetable.nextDepartureSource")
            checkPath(tt.todayDeparturesPath, "endpoints.timetable.todayDeparturesPath")
            checkPath(tt.yesterdayDeparturesPath, "endpoints.timetable.yesterdayDeparturesPath")
            checkField(tt.depDesc, "endpoints.timetable.depDesc")
            checkField(tt.nextDepartureTime, "endpoints.timetable.nextDepartureTime")
            checkField(tt.isPlannedSchedule, "endpoints.timetable.isPlannedSchedule")
            checkField(tt.isSpecialPlan, "endpoints.timetable.isSpecialPlan")
            tt.groups?.let { gr ->
                checkVars(gr.vars, "endpoints.timetable.groups")
                checkPath(gr.itemsPath, "endpoints.timetable.groups.itemsPath")
                checkField(gr.title, "endpoints.timetable.groups.title")
                checkField(gr.peakLabel, "endpoints.timetable.groups.peakLabel")
                checkField(gr.peakType, "endpoints.timetable.groups.peakType")
                checkField(gr.isCurrentGroup, "endpoints.timetable.groups.isCurrentGroup")
                fun checkDepartures(dm: TimetableDeparturesMapping?, at: String) {
                    if (dm == null) return
                    checkVars(dm.vars, at)
                    checkPath(dm.itemsPath, "$at.itemsPath")
                    checkField(dm.time, "$at.time")
                    checkField(dm.status, "$at.status")
                    checkField(dm.isCancelled, "$at.isCancelled")
                    checkField(dm.isDeleted, "$at.isDeleted")
                    checkField(dm.badgeText, "$at.badgeText")
                    checkField(dm.noteDetail, "$at.noteDetail")
                    checkField(dm.notes, "$at.notes")
                }
                checkDepartures(gr.departures, "endpoints.timetable.groups.departures")
                checkDepartures(gr.times, "endpoints.timetable.groups.times")
            }
            tt.segments?.let { seg ->
                checkVars(seg.vars, "endpoints.timetable.segments")
                checkPath(seg.itemsPath, "endpoints.timetable.segments.itemsPath")
                checkField(seg.fromTime, "endpoints.timetable.segments.fromTime")
                checkField(seg.toTime, "endpoints.timetable.segments.toTime")
                checkField(seg.intervalMinutes, "endpoints.timetable.segments.intervalMinutes")
                checkField(seg.intervalTips, "endpoints.timetable.segments.intervalTips")
                checkPath(seg.departuresPath, "endpoints.timetable.segments.departuresPath")
            }
            tt.summaries?.let { sm ->
                checkVars(sm.vars, "endpoints.timetable.summaries")
                checkPath(sm.itemsPath, "endpoints.timetable.summaries.itemsPath")
                checkField(sm.title, "endpoints.timetable.summaries.title")
                checkField(sm.content, "endpoints.timetable.summaries.content")
                sm.details?.let { dm ->
                    checkVars(dm.vars, "endpoints.timetable.summaries.details")
                    checkPath(dm.itemsPath, "endpoints.timetable.summaries.details.itemsPath")
                    checkField(dm.title, "endpoints.timetable.summaries.details.title")
                    checkField(dm.content, "endpoints.timetable.summaries.details.content")
                }
            }
        }
        eps.lines?.let { checkLinesList(it.lines, "endpoints.lines.lines") }
        eps.notice?.let { nt ->
            checkVars(nt.vars, "endpoints.notice")
            checkPath(nt.itemsPath, "endpoints.notice.itemsPath")
            checkField(nt.id, "endpoints.notice.id")
            checkField(nt.title, "endpoints.notice.title")
            checkField(nt.summary, "endpoints.notice.summary")
            checkField(nt.author, "endpoints.notice.author")
            checkField(nt.timeText, "endpoints.notice.timeText")
            checkField(nt.link, "endpoints.notice.link")
            checkField(nt.publishedAtMillis, "endpoints.notice.publishedAtMillis")
        }
        eps.weather?.let { wt ->
            checkVars(wt.vars, "endpoints.weather")
            checkField(wt.condition, "endpoints.weather.condition")
            checkField(wt.tempText, "endpoints.weather.tempText")
            checkField(wt.iconUrl, "endpoints.weather.iconUrl")
            checkField(wt.link, "endpoints.weather.link")
        }
        eps.discovery?.let { dc ->
            checkVars(dc.vars, "endpoints.discovery")
            checkField(dc.meta.title, "endpoints.discovery.meta.title")
            checkField(dc.meta.cityName, "endpoints.discovery.meta.cityName")
            checkField(dc.meta.dateText, "endpoints.discovery.meta.dateText")
            dc.weather?.let { w ->
                checkPath(w.rootPath, "endpoints.discovery.weather.rootPath")
                checkField(w.tempLow, "endpoints.discovery.weather.tempLow")
                checkField(w.tempHigh, "endpoints.discovery.weather.tempHigh")
                checkField(w.sunRise, "endpoints.discovery.weather.sunRise")
                checkField(w.sunSet, "endpoints.discovery.weather.sunSet")
                w.hourly?.let { h ->
                    checkPath(h.itemsPath, "endpoints.discovery.weather.hourly.itemsPath")
                    checkField(h.condition, "endpoints.discovery.weather.hourly.condition")
                    checkField(h.iconUrl, "endpoints.discovery.weather.hourly.iconUrl")
                    checkField(h.predictDate, "endpoints.discovery.weather.hourly.predictDate")
                    checkField(h.predictHour, "endpoints.discovery.weather.hourly.predictHour")
                    checkField(h.temp, "endpoints.discovery.weather.hourly.temp")
                }
            }
            dc.hots?.let { h ->
                checkPath(h.itemsPath, "endpoints.discovery.hots.itemsPath")
                checkField(h.id, "endpoints.discovery.hots.id")
                checkField(h.title, "endpoints.discovery.hots.title")
                checkField(h.desc, "endpoints.discovery.hots.desc")
                checkField(h.imageUrl, "endpoints.discovery.hots.imageUrl")
                checkField(h.link, "endpoints.discovery.hots.link")
                checkField(h.publishDate, "endpoints.discovery.hots.publishDate")
            }
            dc.hotSearch?.let { h ->
                checkPath(h.itemsPath, "endpoints.discovery.hotSearch.itemsPath")
                checkField(h.order, "endpoints.discovery.hotSearch.order")
                checkField(h.title, "endpoints.discovery.hotSearch.title")
                checkField(h.tag, "endpoints.discovery.hotSearch.tag")
                checkField(h.link, "endpoints.discovery.hotSearch.link")
                checkField(h.deepLink, "endpoints.discovery.hotSearch.deepLink")
                checkField(h.updateTime, "endpoints.discovery.hotSearch.updateTime")
            }
            dc.activities?.let { a ->
                checkPath(a.itemsPath, "endpoints.discovery.activities.itemsPath")
                checkField(a.id, "endpoints.discovery.activities.id")
                checkField(a.title, "endpoints.discovery.activities.title")
                checkField(a.tag, "endpoints.discovery.activities.tag")
                checkField(a.showDesc, "endpoints.discovery.activities.showDesc")
                checkField(a.price, "endpoints.discovery.activities.price")
                checkField(a.showDate, "endpoints.discovery.activities.showDate")
                checkField(a.poiName, "endpoints.discovery.activities.poiName")
                checkField(a.address, "endpoints.discovery.activities.address")
                checkField(a.routeDesc, "endpoints.discovery.activities.routeDesc")
                checkField(a.coordinate, "endpoints.discovery.activities.coordinate")
                checkField(a.imageUrl, "endpoints.discovery.activities.imageUrl")
                checkField(a.link, "endpoints.discovery.activities.link")
            }
            dc.flights?.let { f ->
                checkPath(f.itemsPath, "endpoints.discovery.flights.itemsPath")
                checkField(f.departure, "endpoints.discovery.flights.departure")
                checkField(f.destination, "endpoints.discovery.flights.destination")
                checkField(f.departureDate, "endpoints.discovery.flights.departureDate")
                checkField(f.price, "endpoints.discovery.flights.price")
                checkField(f.imageUrl, "endpoints.discovery.flights.imageUrl")
                checkField(f.link, "endpoints.discovery.flights.link")
            }
            dc.recruits?.let { r ->
                checkPath(r.itemsPath, "endpoints.discovery.recruits.itemsPath")
                checkField(r.job, "endpoints.discovery.recruits.job")
                checkField(r.unitName, "endpoints.discovery.recruits.unitName")
                checkField(r.address, "endpoints.discovery.recruits.address")
                checkField(r.deadline, "endpoints.discovery.recruits.deadline")
                checkField(r.count, "endpoints.discovery.recruits.count")
                checkField(r.link, "endpoints.discovery.recruits.link")
            }
            dc.memes?.let { m ->
                checkPath(m.itemsPath, "endpoints.discovery.memes.itemsPath")
                checkField(m.id, "endpoints.discovery.memes.id")
                checkField(m.title, "endpoints.discovery.memes.title")
                checkField(m.content, "endpoints.discovery.memes.content")
                checkField(m.imageUrl, "endpoints.discovery.memes.imageUrl")
                checkField(m.link, "endpoints.discovery.memes.link")
                checkField(m.publishDate, "endpoints.discovery.memes.publishDate")
            }
        }

        doc.endpoints.transfer?.let { t ->
            val where = "endpoints.transfer"
            checkPath(t.schemesPath, "$where.schemesPath")
            checkField(t.schemeId, "$where.schemeId")
            checkField(t.durationSeconds, "$where.durationSeconds")
            checkField(t.walkingMeters, "$where.walkingMeters")
            checkField(t.transferCount, "$where.transferCount")
            checkField(t.costText, "$where.costText")
            t.tagsPath?.let { checkPath(it, "$where.tagsPath") }
            t.segmentsPath?.let { checkPath(it, "$where.segmentsPath") }
            t.segment?.let { seg ->
                val sw = "$where.segment"
                checkVars(seg.vars, sw)
                checkField(seg.type, "$sw.type")
                checkField(seg.lineId, "$sw.lineId")
                checkField(seg.lineName, "$sw.lineName")
                checkField(seg.directionText, "$sw.directionText")
                checkField(seg.boardingStopId, "$sw.boardingStopId")
                checkField(seg.boardingStopName, "$sw.boardingStopName")
                checkField(seg.alightingStopId, "$sw.alightingStopId")
                checkField(seg.alightingStopName, "$sw.alightingStopName")
                checkField(seg.stopCount, "$sw.stopCount")
                checkField(seg.distanceMeters, "$sw.distanceMeters")
                checkField(seg.durationSeconds, "$sw.durationSeconds")
                seg.candidateLinesPath?.let { checkPath(it, "$sw.candidateLinesPath") }
            }
        }
        doc.endpoints.batchRealtime?.let { b ->
            val where = "endpoints.batchRealtime"
            checkPath(b.itemsPath, "$where.itemsPath")
            checkField(b.lineId, "$where.lineId")
            checkField(b.stopId, "$where.stopId")
            b.busesPath?.let { checkPath(it, "$where.busesPath") }
            checkField(b.etaSeconds, "$where.etaSeconds")
            checkField(b.distanceStops, "$where.distanceStops")
            checkField(b.isArrived, "$where.isArrived")
        }
    }

    private val SHA256_K = intArrayOf(
        0x428a2f98, 0x71374491, 0xb5c0fbcf.toInt(), 0xe9b5dba5.toInt(),
        0x3956c25b, 0x59f111f1, 0x923f82a4.toInt(), 0xab1c5ed5.toInt(),
        0xd807aa98.toInt(), 0x12835b01, 0x243185be, 0x550c7dc3,
        0x72be5d74, 0x80deb1fe.toInt(), 0x9bdc06a7.toInt(), 0xc19bf174.toInt(),
        0xe49b69c1.toInt(), 0xefbe4786.toInt(), 0x0fc19dc6, 0x240ca1cc,
        0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        0x983e5152.toInt(), 0xa831c66d.toInt(), 0xb00327c8.toInt(), 0xbf597fc7.toInt(),
        0xc6e00bf3.toInt(), 0xd5a79147.toInt(), 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13,
        0x650a7354, 0x766a0abb, 0x81c2c92e.toInt(), 0x92722c85.toInt(),
        0xa2bfe8a1.toInt(), 0xa81a664b.toInt(), 0xc24b8b70.toInt(), 0xc76c51a3.toInt(),
        0xd192e819.toInt(), 0xd6990624.toInt(), 0xf40e3585.toInt(), 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5,
        0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, 0x84c87814.toInt(), 0x8cc70208.toInt(),
        0x90befffa.toInt(), 0xa4506ceb.toInt(), 0xbef9a3f7.toInt(), 0xc67178f2.toInt()
    )

    /** 纯 Kotlin SHA-256（无 JVM/iOS 平台依赖），输出 64 位小写十六进制 */
    internal fun sha256Hex(input: ByteArray): String {
        val k = SHA256_K
        var h0 = 0x6a09e667
        var h1 = 0xbb67ae85.toInt()
        var h2 = 0x3c6ef372
        var h3 = 0xa54ff53a.toInt()
        var h4 = 0x510e527f
        var h5 = 0x9b05688c.toInt()
        var h6 = 0x1f83d9ab
        var h7 = 0x5be0cd19

        val bitLen = input.size.toLong() * 8L
        val padLen = ((56 - (input.size + 1) % 64) + 64) % 64
        val padded = ByteArray(input.size + 1 + padLen + 8)
        input.copyInto(padded)
        padded[input.size] = 0x80.toByte()
        for (i in 0 until 8) {
            padded[padded.size - 8 + i] = ((bitLen ushr ((7 - i) * 8)) and 0xFFL).toByte()
        }

        val w = IntArray(64)
        var offset = 0
        while (offset < padded.size) {
            for (i in 0 until 16) {
                val j = offset + i * 4
                w[i] = ((padded[j].toInt() and 0xFF) shl 24) or
                    ((padded[j + 1].toInt() and 0xFF) shl 16) or
                    ((padded[j + 2].toInt() and 0xFF) shl 8) or
                    (padded[j + 3].toInt() and 0xFF)
            }
            for (i in 16 until 64) {
                val s0 = w[i - 15].rotateRight(7) xor w[i - 15].rotateRight(18) xor (w[i - 15] ushr 3)
                val s1 = w[i - 2].rotateRight(17) xor w[i - 2].rotateRight(19) xor (w[i - 2] ushr 10)
                w[i] = w[i - 16] + s0 + w[i - 7] + s1
            }
            var a = h0; var b = h1; var c = h2; var d = h3
            var e = h4; var f = h5; var g = h6; var h = h7
            for (i in 0 until 64) {
                val s1 = e.rotateRight(6) xor e.rotateRight(11) xor e.rotateRight(25)
                val ch = (e and f) xor (e.inv() and g)
                val temp1 = h + s1 + ch + k[i] + w[i]
                val s0 = a.rotateRight(2) xor a.rotateRight(13) xor a.rotateRight(22)
                val maj = (a and b) xor (a and c) xor (b and c)
                val temp2 = s0 + maj
                h = g; g = f; f = e; e = d + temp1
                d = c; c = b; b = a; a = temp1 + temp2
            }
            h0 += a; h1 += b; h2 += c; h3 += d
            h4 += e; h5 += f; h6 += g; h7 += h
            offset += 64
        }

        val hex = "0123456789abcdef"
        val out = StringBuilder(64)
        for (word in intArrayOf(h0, h1, h2, h3, h4, h5, h6, h7)) {
            for (shift in 28 downTo 0 step 4) {
                out.append(hex[(word ushr shift) and 0xF])
            }
        }
        return out.toString()
    }
}
