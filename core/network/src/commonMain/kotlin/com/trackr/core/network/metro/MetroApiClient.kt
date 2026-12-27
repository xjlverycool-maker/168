package com.trackr.core.network.metro

import com.trackr.core.model.MetroBounds
import com.trackr.core.model.MetroCity
import com.trackr.core.model.MetroLegacyCity
import com.trackr.core.model.MetroLine
import com.trackr.core.model.MetroNetwork
import com.trackr.core.model.MetroPoint
import com.trackr.core.model.MetroStation
import com.trackr.core.model.MetroStationHint
import com.trackr.core.model.MetroStop
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.encodeURLParameter
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

class MetroApiException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/**
 * 地铁线网客户端。
 *
 * - 线网主体：高德地铁静态数据（`citylist.json` + `{adcode}_drw_{spell}.json`），坐标与渲染字段见官网 subway 组件。
 * - 掌上公交地铁页协议（`mybus.subway.js` 逆向）：`MetroCitys.json` 提供 `citycode ↔ adcode` 城市码映射，
 *   `GetStationServlet?citycode=` 提供站点全称与真实坐标提示，均为明文 HTTPS、无 Cookie/签名。
 *
 * 网络结果只做取数和规范化，缓存与提示失败容错由数据层 MetroRepository 负责。
 */
class MetroApiClient(
    private val http: HttpClient,
    private val amapBaseUrl: String = DEFAULT_AMAP_BASE_URL,
    private val legacyBaseUrl: String = DEFAULT_LEGACY_BASE_URL,
    private val userAgent: String = DEFAULT_USER_AGENT,
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** 高德地铁城市表：直接用 citylist 里的 adcode / cityname / spell 组装城市目录。 */
    suspend fun fetchCities(): List<MetroCity> {
        val root = requestJson("$amapBaseUrl/subway/data/citylist.json", referer = "$amapBaseUrl/") as? JsonObject
            ?: throw MetroApiException("高德地铁城市表格式异常")
        val list = root["citylist"] as? JsonArray ?: throw MetroApiException("高德地铁城市表缺少 citylist")
        return list.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val adcode = obj.string("adcode").trim()
            val name = obj.string("cityname").trim()
            val spell = obj.string("spell").trim()
            if (adcode.isBlank() || name.isBlank() || spell.isBlank()) return@mapNotNull null
            MetroCity(
                cityCode = adcode,
                cityName = name,
                adcode = adcode,
                spell = spell,
                iconUrl = "",
            )
        }.distinctBy { it.cityCode }
    }

    /**
     * 掌上公交地铁城市表（`MetroCitys.json`）：`citycode`（电话区号式城市码）与高德 `adcode` 的对照。
     * 同一 adcode 可能有多条区级记录（如 010 与 01001～01004 都是 1100），由数据层按城市名挑主记录。
     */
    suspend fun fetchLegacyCities(): List<MetroLegacyCity> {
        val root = requestJson("$legacyBaseUrl/MetroCitys.json", referer = "$legacyBaseUrl/")
        val list = root as? JsonArray ?: throw MetroApiException("掌上公交地铁城市表格式异常")
        return list.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val code = obj.string("citycode").trim()
            val adcode = obj.string("adcode").trim()
            if (code.isBlank() || adcode.isBlank()) return@mapNotNull null
            MetroLegacyCity(
                cityCode = code,
                cityName = obj.string("cityname").trim(),
                adcode = adcode,
                iconUrl = obj.string("cityicon").trim(),
            )
        }.distinctBy { it.cityCode }
    }

    /**
     * 掌上公交站点提示（`GetStationServlet?citycode=`）：`info` 的 key 是站名简名，值为站名全称 + GCJ-02 坐标。
     * 与 H5 一致：`status != 1` 视为「无提示」返回空表，不当作错误。
     */
    suspend fun fetchStationHints(cityCode: String): Map<String, MetroStationHint> {
        val code = cityCode.trim()
        if (code.isBlank()) return emptyMap()
        val url = "$legacyBaseUrl/GetStationServlet?citycode=${code.encodeURLParameter()}"
        val root = requestJson(url, referer = "$legacyBaseUrl/") as? JsonObject
            ?: throw MetroApiException("地铁站点提示数据格式异常")
        if (root.string("status").trim() != "1") return emptyMap()
        val info = root["info"] as? JsonObject ?: return emptyMap()
        return info.mapNotNull { (key, value) ->
            val name = key.trim()
            val obj = value as? JsonObject ?: return@mapNotNull null
            if (name.isEmpty()) return@mapNotNull null
            val lng = obj.string("x").trim().toDoubleOrNull() ?: return@mapNotNull null
            val lat = obj.string("y").trim().toDoubleOrNull() ?: return@mapNotNull null
            name to MetroStationHint(
                fullName = obj.string("name").trim().ifBlank { name },
                lng = lng,
                lat = lat,
            )
        }.toMap()
    }

    suspend fun fetchNetwork(city: MetroCity, spell: String): MetroNetwork {
        if (spell.isBlank()) throw MetroApiException("该城市暂不支持地铁线网")
        val url = "$amapBaseUrl/subway/data/${city.adcode}_drw_${spell}.json"
        val root = requestJson(url, referer = "$amapBaseUrl/") as? JsonObject
            ?: throw MetroApiException("地铁线网数据格式异常")
        val rawLines = root["l"] as? JsonArray ?: throw MetroApiException("地铁线网数据缺少线路")
        val lines = rawLines.mapNotNull { parseLine(it as? JsonObject ?: return@mapNotNull null) }
        if (lines.isEmpty()) throw MetroApiException("没有可用的地铁线路")
        val stations = aggregateStations(lines)
        val bounds = calculateBounds(lines, stations)
        return MetroNetwork(
            cityCode = city.cityCode,
            cityName = city.cityName,
            lines = lines,
            stations = stations,
            bounds = bounds,
        )
    }

    private fun parseLine(obj: JsonObject): MetroLine? {
        val name = obj.string("ln").trim().ifBlank { obj.string("kn").trim() }
        if (name.isBlank()) return null
        val stops = (obj["st"] as? JsonArray).orEmpty().mapNotNull { raw ->
            val st = raw as? JsonObject ?: return@mapNotNull null
            // 高德 subway 组件只渲染 su == "1" 的站，su=0 是隐藏/占位记录
            if (st.string("su").trim() == "0") return@mapNotNull null
            val stopName = st.string("n").trim()
            if (stopName.isBlank()) return@mapNotNull null
            val point = parseSpacePoint(st.string("p")) ?: parseSpacePoint(st.string("si")) ?: return@mapNotNull null
            val lngLat = parseCommaPair(st.string("sl"))
            val transferMark = st.string("t").trim()
            MetroStop(
                name = stopName,
                point = point,
                lng = lngLat?.first ?: 0.0,
                lat = lngLat?.second ?: 0.0,
                isTransfer = transferMark == "1",
                labelDirection = st.string("lg").trim().toIntOrNull()?.coerceIn(0, 7) ?: 4,
                showLabel = transferMark != "2",
            )
        }
        if (stops.isEmpty()) return null
        // 只画主折线 c；f 是分方向折线（每个方向一条平行线），全部绘制会重叠加粗
        val tracks = listOfNotNull(parseTrack(obj["c"]))
        return MetroLine(
            name = name,
            fullName = obj.string("kn").trim().ifBlank { name },
            colorHex = obj.string("cl").trim().removePrefix("#").uppercase().ifBlank { "6B7280" },
            order = obj.string("x").toIntOrNull() ?: 0,
            loop = obj.string("lo") == "1",
            stops = stops,
            tracks = tracks.ifEmpty { listOf(stops.map { it.point }) },
            labelPositions = parseLabelPositions(obj["lp"]),
        )
    }

    /**
     * 线路名色块位置 `lp`：部分城市是 JSON 数组（`["11 230"]`），部分城市是 JS 字面量字符串（`"['669 764']"`），
     * 两者都抽成示意坐标点。
     */
    private fun parseLabelPositions(element: JsonElement?): List<MetroPoint> {
        val rawTexts = mutableListOf<String>()
        when (element) {
            is JsonArray -> element.forEach { item ->
                (item as? JsonPrimitive)?.contentOrNull?.let { if (it.isNotBlank()) rawTexts += it }
            }
            is JsonPrimitive -> element.contentOrNull?.let { rawTexts += it }
            else -> return emptyList()
        }
        return rawTexts.flatMap { text ->
            SPACE_POINT_PATTERN.findAll(text).mapNotNull { match ->
                val x = match.groupValues[1].toFloatOrNull()
                val y = match.groupValues[2].toFloatOrNull()
                if (x != null && y != null) MetroPoint(x, y) else null
            }
        }.distinct()
    }

    private fun parseTrack(element: JsonElement?): List<MetroPoint>? {
        val array = element as? JsonArray ?: return null
        val points = array.mapNotNull { parseSpacePoint((it as? JsonPrimitive)?.contentOrNull.orEmpty()) }
        return points.takeIf { it.size >= 2 }
    }

    private fun parseSpacePoint(text: String): MetroPoint? {
        val parts = text.trim().split(Regex("\\s+"))
        if (parts.size < 2) return null
        val x = parts[0].toFloatOrNull() ?: return null
        val y = parts[1].toFloatOrNull() ?: return null
        return MetroPoint(x, y)
    }

    private fun parseCommaPair(text: String): Pair<Double, Double>? {
        val parts = text.trim().split(',')
        if (parts.size < 2) return null
        val lng = parts[0].toDoubleOrNull() ?: return null
        val lat = parts[1].toDoubleOrNull() ?: return null
        return lng to lat
    }

    private fun aggregateStations(lines: List<MetroLine>): List<MetroStation> {
        data class Acc(
            val points: MutableList<MetroPoint>,
            val lngs: MutableList<Double>,
            val lats: MutableList<Double>,
            val lines: MutableList<String>,
            val colors: MutableList<String>,
            var transfer: Boolean,
            var labelDirection: Int?,
            var showLabel: Boolean,
        )

        val map = linkedMapOf<String, Acc>()
        lines.forEach { line ->
            line.stops.forEach { stop ->
                val acc = map.getOrPut(stop.name) {
                    Acc(mutableListOf(), mutableListOf(), mutableListOf(), mutableListOf(), mutableListOf(), false, null, false)
                }
                acc.points += stop.point
                if (stop.lng != 0.0 || stop.lat != 0.0) {
                    acc.lngs += stop.lng
                    acc.lats += stop.lat
                }
                if (line.name !in acc.lines) {
                    acc.lines += line.name
                    acc.colors += line.colorHex
                }
                acc.transfer = acc.transfer || stop.isTransfer
                if (acc.labelDirection == null) acc.labelDirection = stop.labelDirection
                acc.showLabel = acc.showLabel || stop.showLabel
            }
        }
        return map.map { (name, acc) ->
            val point = if (acc.points.size == 1) acc.points.first() else MetroPoint(
                x = acc.points.map { it.x }.average().toFloat(),
                y = acc.points.map { it.y }.average().toFloat(),
            )
            MetroStation(
                name = name,
                point = point,
                lng = acc.lngs.takeIf { it.isNotEmpty() }?.average() ?: 0.0,
                lat = acc.lats.takeIf { it.isNotEmpty() }?.average() ?: 0.0,
                lines = acc.lines.toList(),
                colors = acc.colors.toList(),
                isTransfer = acc.transfer || acc.lines.size > 1,
                labelDirection = acc.labelDirection ?: 4,
                showLabel = acc.showLabel,
            )
        }
    }

    private fun calculateBounds(lines: List<MetroLine>, stations: List<MetroStation>): MetroBounds {
        val points = buildList {
            lines.forEach { line -> line.tracks.forEach { addAll(it) } }
            addAll(stations.map { it.point })
        }
        if (points.isEmpty()) throw MetroApiException("地铁线网没有坐标")
        return MetroBounds(
            minX = points.minOf { it.x },
            maxX = points.maxOf { it.x },
            minY = points.minOf { it.y },
            maxY = points.maxOf { it.y },
        )
    }

    private suspend fun requestJson(url: String, referer: String): JsonElement {
        try {
            val response = http.get(url) {
                timeout { requestTimeoutMillis = timeoutMs }
                header(HttpHeaders.UserAgent, userAgent)
                header(HttpHeaders.Referrer, referer)
                header("Accept", "application/json, text/javascript, */*; q=0.01")
                header("X-Requested-With", "XMLHttpRequest")
            }
            if (!response.status.isSuccess()) {
                throw MetroApiException("地铁服务请求失败（HTTP ${response.status.value}）")
            }
            val text = response.bodyAsText().trim()
            if (text.startsWith("<")) throw MetroApiException("地铁服务返回了网页而不是数据")
            return json.parseToJsonElement(text)
        } catch (e: MetroApiException) {
            throw e
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            throw MetroApiException("地铁服务暂时不可用", e)
        }
    }

    private fun JsonObject.string(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    companion object {
        const val DEFAULT_AMAP_BASE_URL = "https://webapi.amap.com"
        const val DEFAULT_LEGACY_BASE_URL = "https://metro.mygolbs.com"
        const val DEFAULT_USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/154.0 Mobile Safari/537.36"
        const val DEFAULT_TIMEOUT_MS = 15_000L
        private val SPACE_POINT_PATTERN = Regex("(-?\\d+(?:\\.\\d+)?)\\s+(-?\\d+(?:\\.\\d+)?)")
    }
}
