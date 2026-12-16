package com.trackr.core.network.weather

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.abs

/**
 * 离线城市条目（对应参考项目 `/data/cities.json` 的一项）。
 *
 * 数据由抓包中车来了 `goocity/city/moreCities` 的真实响应离线导入，随 App 打包，不依赖网络。
 */
@Serializable
data class WeatherCity(
    val id: String,
    val name: String,
    val pinyin: String,
    val province: String,
    val lat: Double,
    val lng: Double,
    val hot: Boolean = false,
) {
    /** 小写全拼，用于搜索。 */
    val pinyinLower: String get() = pinyin.lowercase()

    /** 拼音首字母（只取大写字母，与参考项目 `pinyinInitials` 一致，如 `BeiJing` → `bj`）。 */
    val initials: String get() = pinyin.filter { it in 'A'..'Z' }.lowercase()
}

/**
 * 城市目录与搜索（对应参考项目 `/data/cities.json` 的客户端使用逻辑）。
 *
 * 搜索规则与 `public/app.js` 的 `renderCityResults` 一致：
 * 城市名 / 省份按原始输入做子串匹配，拼音全拼与首字母按去掉空白并转小写的输入匹配。
 */
class CityCatalog(val cities: List<WeatherCity>) {

    fun byId(id: String): WeatherCity? = cities.firstOrNull { it.id == id }

    fun search(query: String): List<WeatherCity> {
        val raw = query.trim()
        val compact = normalizeQuery(raw)
        if (compact.isEmpty()) return cities
        return cities.filter { city ->
            city.name.contains(raw) ||
                city.province.contains(raw) ||
                city.pinyinLower.contains(compact) ||
                city.initials.contains(compact)
        }
    }

    /** 坐标附近（经纬度各差 < 0.05°）的城市，与参考项目 `findMatchingCity` 一致。 */
    fun nearest(longitude: Double, latitude: Double, tolerance: Double = 0.05): WeatherCity? =
        cities.firstOrNull { city ->
            abs(city.lng - longitude) < tolerance && abs(city.lat - latitude) < tolerance
        }

    companion object {
        val EMPTY = CityCatalog(emptyList())

        private val parseJson = Json { ignoreUnknownKeys = true }

        private fun normalizeQuery(value: String): String =
            value.trim().lowercase().filterNot { it.isWhitespace() }

        /** 解析 `cities.json`：过滤缺字段 / 坐标非法的条目，其余按原顺序保留。 */
        fun parse(jsonText: String): CityCatalog {
            val root = parseJson.parseToJsonElement(jsonText)
            val array = root as? JsonArray
                ?: throw IllegalArgumentException("城市数据不是数组")
            val cities = array.mapNotNull { element -> parseCity(element) }
            return CityCatalog(cities)
        }

        private fun parseCity(element: JsonElement): WeatherCity? {
            val obj = element as? JsonObject ?: return null
            val id = obj.string("id") ?: return null
            val name = obj.string("name") ?: return null
            val pinyin = obj.string("pinyin") ?: return null
            val province = obj.string("province") ?: return null
            val lat = obj.double("lat") ?: return null
            val lng = obj.double("lng") ?: return null
            if (!lat.isFinite() || !lng.isFinite()) return null
            val hot = (obj["hot"] as? JsonPrimitive)?.booleanOrNull ?: false
            return WeatherCity(
                id = id,
                name = name,
                pinyin = pinyin,
                province = province,
                lat = lat,
                lng = lng,
                hot = hot,
            )
        }

        private fun JsonObject.string(key: String): String? =
            (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

        private fun JsonObject.double(key: String): Double? {
            val primitive = this[key] as? JsonPrimitive ?: return null
            if (primitive.isString) return null
            return primitive.doubleOrNull
        }
    }
}
