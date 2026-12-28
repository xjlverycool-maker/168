package com.trackr.core.network.discover

import com.trackr.core.model.DiscoverAirItem
import com.trackr.core.model.DiscoverContentItem
import com.trackr.core.model.DiscoverFeed
import com.trackr.core.model.DiscoverHotItem
import com.trackr.core.model.DiscoverMemeItem
import com.trackr.core.model.DiscoverRecruitItem
import com.trackr.core.model.DiscoverWeather
import com.trackr.core.model.DiscoverWeatherHour
import com.trackr.core.model.DiscoverWeiboItem
import com.trackr.core.network.provider.rule.DiscoveryActivityMapping
import com.trackr.core.network.provider.rule.DiscoveryEndpoint
import com.trackr.core.network.provider.rule.DiscoveryFlightMapping
import com.trackr.core.network.provider.rule.DiscoveryHotListMapping
import com.trackr.core.network.provider.rule.DiscoveryHotSearchMapping
import com.trackr.core.network.provider.rule.DiscoveryHourlyMapping
import com.trackr.core.network.provider.rule.DiscoveryMemeMapping
import com.trackr.core.network.provider.rule.DiscoveryMetaMapping
import com.trackr.core.network.provider.rule.DiscoveryRecruitMapping
import com.trackr.core.network.provider.rule.DiscoveryWeatherMapping
import com.trackr.core.network.provider.rule.ExtractStep
import com.trackr.core.network.provider.rule.FieldRule
import com.trackr.core.network.provider.rule.RuleFieldMapper
import com.trackr.core.network.provider.rule.RuleJsonPath
import com.trackr.core.network.provider.rule.RuleMapScope
import com.trackr.core.network.provider.rule.RuleRequest
import com.trackr.core.network.provider.rule.RuleTemplate
import com.trackr.core.network.provider.rule.RuleValidator
import com.trackr.core.network.provider.rule.SuccessCheck
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 发现页信息流解析器（纯 Kotlin 跨平台，Android / iOS 共用），只由本地规则的 `endpoints.discovery` 驱动。
 *
 * - 包壳剥离、业务状态校验与字段映射全部走规则里的声明（[DiscoveryEndpoint] 的 JSONPath，
 *   与 [RuleFieldMapper] 同一套规则引擎）；
 * - 缺模块（`weather == null`、`wbs == []`、段子型城市没有 hots/weather）时返回空模块或 null，
 *   由 UI 按「有数据才显示」自动折叠，零占位。
 *
 * 解析结果仍复用 `:core:model` 的 [DiscoverFeed]：发现页和「城市数据 / 离线缓存」都依赖这份稳定模型。
 */
class DiscoveryFeedParser(
    private val json: Json = DefaultDiscoveryJson
) {

    /** 解析原始响应文本为 [DiscoverFeed]，[endpoint] 为当前激活规则的 `endpoints.discovery`。 */
    fun parse(
        rawPayload: String,
        cityId: String,
        cityNameFallback: String = "",
        endpoint: DiscoveryEndpoint,
    ): Result<DiscoverFeed> = runCatching {
        val steps = endpoint.request.response?.mapNotNull { it.extract }.orEmpty()
        val text = unwrapEnvelope(rawPayload, steps)
        val root = try {
            json.parseToJsonElement(text)
        } catch (e: Exception) {
            throw DiscoverException.InvalidResponse("发现页数据格式不正确")
        }
        verifyStatus(root, endpoint.request)
        if (endpoint.request.successCheck == null &&
            (RuleJsonPath.selectFirst(root, "$.jsonr") as? JsonObject)?.get("data") !is JsonObject
        ) {
            throw DiscoverException.InvalidResponse("发现页响应缺少 data")
        }
        mapRoot(root, endpoint, cityId = cityId, cityNameFallback = cityNameFallback.trim())
    }

    /**
     * 已通过规则引擎完成包壳剥离 / 业务状态校验 / 解码后的根节点直接映射。
     * 供规则请求通道调用，避免二次校验状态码（`decode` 之后根节点可能已不是 `$.jsonr`）。
     */
    fun mapDecodedRoot(
        root: JsonElement,
        cityId: String,
        cityNameFallback: String = "",
        endpoint: DiscoveryEndpoint,
    ): DiscoverFeed =
        mapRoot(root, endpoint, cityId = cityId, cityNameFallback = cityNameFallback.trim())

    /** 容忍式剥壳：`after` / `beforeLast` 等标记找不到时不报错（部分镜像或测试夹具不带包壳） */
    internal fun unwrapEnvelope(rawPayload: String, steps: List<ExtractStep>): String {
        var text = rawPayload.trim()
        for (step in steps) {
            step.after?.let { marker ->
                val i = text.indexOf(marker)
                if (i >= 0) text = text.substring(i + marker.length)
            }
            step.afterLast?.let { marker ->
                val i = text.lastIndexOf(marker)
                if (i >= 0) text = text.substring(i + marker.length)
            }
            step.before?.let { marker ->
                val i = text.indexOf(marker)
                if (i >= 0) text = text.substring(0, i)
            }
            step.beforeLast?.let { marker ->
                val i = text.lastIndexOf(marker)
                if (i >= 0) text = text.substring(0, i)
            }
        }
        return text.trim()
    }

    private fun verifyStatus(root: JsonElement, request: RuleRequest) {
        val check = request.successCheck ?: DEFAULT_SUCCESS_CHECK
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
    }

    private fun mapRoot(
        root: JsonElement,
        rule: DiscoveryEndpoint,
        cityId: String,
        cityNameFallback: String,
    ): DiscoverFeed {
        val scope = RuleMapScope.EMPTY
        val meta = rule.meta
        val title = root.readRule(meta.title ?: DefaultMeta.title, scope).clean(300)
        val cityName = root.readRule(meta.cityName ?: DefaultMeta.cityName, scope).clean(80)
        val dt = root.readRule(meta.dateText ?: DefaultMeta.dateText, scope).clean(40)

        return DiscoverFeed(
            title = title,
            cityName = cityName,
            dt = dt,
            weather = rule.weather?.let { mapWeather(root, it, scope) } ?: DiscoverWeather(),
            hots = rule.hots?.let { mapHots(root, it, scope) }.orEmpty(),
            wbs = rule.hotSearch?.let { mapHotSearch(root, it, scope) }.orEmpty(),
            contents = rule.activities?.let { mapActivities(root, it, scope) }.orEmpty(),
            recruits = rule.recruits?.let { mapRecruits(root, it, scope) }.orEmpty(),
            airs = rule.flights?.let { mapFlights(root, it, scope, cityNameFallback) }.orEmpty(),
            memes = rule.memes?.let { mapMemes(root, it, scope) }.orEmpty(),
        )
    }

    private fun mapWeather(root: JsonElement, rule: DiscoveryWeatherMapping, scope: RuleMapScope): DiscoverWeather {
        val weather = RuleJsonPath.selectFirst(root, rule.rootPath) as? JsonObject ?: return DiscoverWeather()
        val hourlyRule: DiscoveryHourlyMapping = rule.hourly ?: DiscoveryHourlyMapping()
        val hourly = RuleJsonPath
            .selectAll(weather, hourlyRule.itemsPath, RuleValidator.MAX_ITEMS)
            .map { item ->
                val reader = scope.on(item)
                DiscoverWeatherHour(
                    condition = reader.readString(hourlyRule.condition ?: DefaultHourly.condition).clean(80),
                    conditionIcon = safeHttpUrl(reader.readString(hourlyRule.iconUrl ?: DefaultHourly.iconUrl)),
                    predictDate = reader.readString(hourlyRule.predictDate ?: DefaultHourly.predictDate).clean(40),
                    predictHour = reader.readString(hourlyRule.predictHour ?: DefaultHourly.predictHour).clean(12),
                    temp = reader.readString(hourlyRule.temp ?: DefaultHourly.temp).clean(20),
                )
            }
        return DiscoverWeather(
            hourlyList = hourly,
            sunRise = weather.readRule(rule.sunRise ?: DefaultWeather.sunRise!!, scope).clean(40),
            sunSet = weather.readRule(rule.sunSet ?: DefaultWeather.sunSet!!, scope).clean(40),
            tempHigh = weather.readRule(rule.tempHigh ?: DefaultWeather.tempHigh!!, scope).clean(20),
            tempLow = weather.readRule(rule.tempLow ?: DefaultWeather.tempLow!!, scope).clean(20),
        )
    }

    private fun mapHots(root: JsonElement, rule: DiscoveryHotListMapping, scope: RuleMapScope): List<DiscoverHotItem> =
        RuleJsonPath.selectAll(root, rule.itemsPath, RuleValidator.MAX_ITEMS).mapNotNull { item ->
            val reader = scope.on(item)
            val title = reader.readString(rule.title).clean(300)
            val desc = reader.readString(rule.desc).clean(1200)
            if (title.isEmpty() && desc.isEmpty()) return@mapNotNull null
            DiscoverHotItem(
                title = title,
                desc = desc,
                img = safeHttpUrl(reader.readString(rule.imageUrl)),
                link = safeHttpUrl(reader.readString(rule.link)),
                publishDate = reader.readString(rule.publishDate).clean(40),
            )
        }

    private fun mapHotSearch(root: JsonElement, rule: DiscoveryHotSearchMapping, scope: RuleMapScope): List<DiscoverWeiboItem> =
        RuleJsonPath.selectAll(root, rule.itemsPath, RuleValidator.MAX_ITEMS).mapIndexedNotNull { index, item ->
            val reader = scope.on(item)
            val title = reader.readString(rule.title).clean(300)
            if (title.isEmpty()) return@mapIndexedNotNull null
            DiscoverWeiboItem(
                title = title,
                link = safeHttpUrl(reader.readString(rule.link)),
                dpLink = reader.readString(rule.deepLink).clean(2048),
                tag = reader.readString(rule.tag).clean(20),
                order = reader.readInt(rule.order, fallback = index + 1).let { if (it > 0) it else index + 1 },
                updateTime = reader.readString(rule.updateTime).clean(40),
            )
        }

    private fun mapActivities(root: JsonElement, rule: DiscoveryActivityMapping, scope: RuleMapScope): List<DiscoverContentItem> =
        RuleJsonPath.selectAll(root, rule.itemsPath, RuleValidator.MAX_ITEMS).mapNotNull { item ->
            val reader = scope.on(item)
            val title = reader.readString(rule.title).clean(300)
            if (title.isEmpty()) return@mapNotNull null
            DiscoverContentItem(
                title = title,
                tag = reader.readString(rule.tag).clean(40),
                showDesc = reader.readString(rule.showDesc).clean(1200),
                showDate = reader.readString(rule.showDate).clean(80),
                address = reader.readString(rule.address).clean(300),
                price = normalizePrice(reader.readString(rule.price)).clean(40),
                img = safeHttpUrl(reader.readString(rule.imageUrl)),
                link = safeHttpUrl(reader.readString(rule.link)),
                poiName = reader.readString(rule.poiName).clean(120),
                coordinate = safeCoordinate(reader.readString(rule.coordinate)),
                routeDesc = reader.readString(rule.routeDesc).clean(300),
            )
        }

    private fun mapFlights(
        root: JsonElement,
        rule: DiscoveryFlightMapping,
        scope: RuleMapScope,
        cityNameFallback: String,
    ): List<DiscoverAirItem> =
        RuleJsonPath.selectAll(root, rule.itemsPath, RuleValidator.MAX_ITEMS).mapNotNull { item ->
            val reader = scope.on(item)
            val destination = reader.readString(rule.destination).clean(60)
            if (destination.isEmpty()) return@mapNotNull null
            DiscoverAirItem(
                departure = reader.readString(rule.departure).clean(60).ifEmpty { cityNameFallback.take(60) },
                destination = destination,
                price = normalizePrice(reader.readString(rule.price)).clean(40),
                departureDate = reader.readString(rule.departureDate).clean(40),
                img = safeHttpUrl(reader.readString(rule.imageUrl)),
                link = safeHttpUrl(reader.readString(rule.link)),
            )
        }

    private fun mapRecruits(root: JsonElement, rule: DiscoveryRecruitMapping, scope: RuleMapScope): List<DiscoverRecruitItem> =
        RuleJsonPath.selectAll(root, rule.itemsPath, RuleValidator.MAX_ITEMS).mapNotNull { item ->
            val reader = scope.on(item)
            val job = reader.readString(rule.job).clean(160)
            val unit = reader.readString(rule.unitName).clean(160)
            if (job.isEmpty() && unit.isEmpty()) return@mapNotNull null
            DiscoverRecruitItem(
                unitName = unit,
                job = job,
                num = reader.readString(rule.count).clean(40),
                address = reader.readString(rule.address).clean(120),
                dealLine = reader.readString(rule.deadline).clean(40),
                link = safeHttpUrl(reader.readString(rule.link)),
            )
        }

    private fun mapMemes(root: JsonElement, rule: DiscoveryMemeMapping, scope: RuleMapScope): List<DiscoverMemeItem> =
        RuleJsonPath.selectAll(root, rule.itemsPath, RuleValidator.MAX_ITEMS).mapNotNull { item ->
            val reader = scope.on(item)
            val content = reader.readString(rule.content).clean(1200)
            val title = reader.readString(rule.title).clean(300)
            if (content.isEmpty() && title.isEmpty()) return@mapNotNull null
            DiscoverMemeItem(
                title = title,
                memeContent = content,
                img = safeHttpUrl(reader.readString(rule.imageUrl)),
                link = safeHttpUrl(reader.readString(rule.link)),
            )
        }

    // ---- 小工具：映射、清洗与安全检查 ----

    private fun JsonElement.readRule(rule: FieldRule?, scope: RuleMapScope): String =
        if (rule == null) "" else scope.on(this).readStringOrNull(rule).orEmpty()

    private fun String.clean(max: Int): String = trim().take(max)

    private fun normalizePrice(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return ""
        return if (PRICE_WHOLE.matches(text)) text.substringBefore('.') else text
    }

    /** 官方 `coordinate` 是 "lng,lat"（经度在前）；不合法时置空，避免脏数据交给地图 / 换乘 */
    private fun safeCoordinate(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty() || text.length > 64) return ""
        val parts = text.split(',')
        if (parts.size != 2) return ""
        val lng = parts[0].trim().toDoubleOrNull() ?: return ""
        val lat = parts[1].trim().toDoubleOrNull() ?: return ""
        if (!lng.isFinite() || !lat.isFinite()) return ""
        if (lng < -180.0 || lng > 180.0 || lat < -90.0 || lat > 90.0) return ""
        return "$lng,$lat"
    }

    private fun safeHttpUrl(raw: String): String {
        val value = raw.trim()
        if (value.isEmpty() || value.length > MAX_URL_LENGTH) return ""
        val lower = value.lowercase()
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) return ""
        if (value.any { it.isWhitespace() || it.isISOControl() }) return ""
        val host = value.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
        return if (host.isNotBlank()) value else ""
    }

    companion object {
        private const val MAX_URL_LENGTH = 2048
        private val PRICE_WHOLE = Regex("""^-?\d+\.0+$""")

        val DEFAULT_SUCCESS_CHECK = SuccessCheck(
            path = "$.jsonr.status",
            equals = "00",
            messagePath = "$.jsonr.errmsg",
        )

        val DefaultDiscoveryJson: Json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
            explicitNulls = false
        }

        private val DefaultMeta = DiscoveryMetaMapping(
            title = FieldRule(paths = listOf("$.jsonr.data.title")),
            cityName = FieldRule(paths = listOf("$.jsonr.data.cityName")),
            dateText = FieldRule(paths = listOf("$.jsonr.data.dt")),
        )

        private val DefaultWeather = DiscoveryWeatherMapping(
            rootPath = "$.jsonr.data.weather",
            tempLow = FieldRule(paths = listOf("$.tempLow")),
            tempHigh = FieldRule(paths = listOf("$.tempHigh")),
            sunRise = FieldRule(paths = listOf("$.sunRise")),
            sunSet = FieldRule(paths = listOf("$.sunSet")),
        )

        private val DefaultHourly = DiscoveryHourlyMapping(
            itemsPath = "$.hourlyList[*]",
            condition = FieldRule(paths = listOf("$.condition")),
            iconUrl = FieldRule(paths = listOf("$.conditionIcon")),
            predictDate = FieldRule(paths = listOf("$.predictDate")),
            predictHour = FieldRule(paths = listOf("$.predictHour")),
            temp = FieldRule(paths = listOf("$.temp")),
        )
    }
}
