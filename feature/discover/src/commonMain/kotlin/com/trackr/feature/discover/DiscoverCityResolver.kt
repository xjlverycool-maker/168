package com.trackr.feature.discover

import com.trackr.core.data.repository.WeatherPlace
import com.trackr.core.data.repository.WeatherPlaceKind
import com.trackr.core.domain.math.RouteProjectionMath
import com.trackr.core.model.ProvinceCityCatalog
import com.trackr.core.model.TransitCity
import com.trackr.core.network.weather.CityCatalog
import com.trackr.core.network.weather.WeatherCity

/**
 * 把各种位置来源归一到 494 城目录里的真实 WeatherCity。
 * 发现接口只接受规则配置的真实城市 ID；"current"/"custom" 等界面占位符永不直接出网。
 */
object DiscoverCityResolver {
    private val SUFFIXES = listOf("特别行政区", "土家族苗族自治州", "苗族自治州", "自治州", "自治县", "地区", "盟", "市")

    fun normalizeName(raw: String): String {
        var name = raw.trim().filterNot { it.isWhitespace() }
        for (suffix in SUFFIXES) {
            if (name.length > suffix.length && name.endsWith(suffix)) {
                name = name.removeSuffix(suffix)
                break
            }
        }
        return name
    }

    /** 普通选中城市：公交城市名（可能带「市」或为县级市）→ 离线目录条目；匹配不上返回 null。 */
    fun fromTransitCity(catalog: CityCatalog, city: TransitCity): WeatherCity? {
        val raw = city.cityName.trim()
        if (raw.isEmpty()) return null
        return matchCityName(catalog, raw)
            ?: matchCityName(catalog, ProvinceCityCatalog.cleanCityName(raw))
    }

    /**
     * GPS/自定义坐标：优先用逆地理返回的「城市名」精确回查目录；
     * iOS 无高德 Key 时彩云 coord2text 只返回区县名，此时才用坐标就近回查（150km 内），
     * 两者都得不到就返回 null，由发现页展示专属空状态而不是伪造城市 ID。
     */
    fun fromReverseGeocode(
        catalog: CityCatalog,
        cityName: String?,
        address: String?,
        longitude: Double,
        latitude: Double,
    ): WeatherCity? {
        val city = cityName?.trim().orEmpty()
        if (city.isNotEmpty()) return matchCityName(catalog, city)
        // 彩云 coord2text 走这里：没有城市名时用地址所属坐标在 494 城中心里就近匹配。
        if (address.isNullOrBlank() && city.isEmpty()) return null
        if (!longitude.isFinite() || !latitude.isFinite() || longitude !in 73.0..136.0 || latitude !in 3.0..54.0) {
            return null
        }
        return catalog.cities.mapNotNull { candidate ->
            RouteProjectionMath.calculateDistanceMeters(latitude, longitude, candidate.lat, candidate.lng)
                ?.let { candidate to it }
        }.minByOrNull { it.second }?.takeIf { it.second <= 150_000 }?.first
    }

    private fun matchCityName(catalog: CityCatalog, raw: String): WeatherCity? {
        val wanted = normalizeName(raw)
        if (wanted.isEmpty()) return null
        catalog.cities.firstOrNull { normalizeName(it.name) == wanted }?.let { return it }
        // 个别逆地理返回「西安市…」拼接串；只在唯一命中时接受，避免拿县区名误配邻市。
        val contained = catalog.cities.filter { city ->
            val n = normalizeName(city.name)
            n.length >= 2 && (wanted.startsWith(n) || n.startsWith(wanted))
        }
        return contained.singleOrNull()
    }

}

/** 把目录中的 WeatherCity 转成共享位置选择的普通城市形态。 */
fun WeatherCity.asCatalogPlace(): WeatherPlace = WeatherPlace(
    kind = WeatherPlaceKind.CATALOG_CITY,
    name = name,
    longitude = lng,
    latitude = lat,
    cityId = id,
)
