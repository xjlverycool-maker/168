package com.trackr.core.network.weather

import io.ktor.client.HttpClient

/**
 * 天气能力的等价接口层：与参考项目 weather-api 的 HTTP 接口一一对应，但以 Kotlin 方法形式
 * 提供给 App 内页面使用（移动端不需要再起本地 HTTP 服务）。
 *
 * | 参考接口 | 这里的方法 |
 * |---|---|
 * | `GET /api/report?lng=&lat=` | [report] |
 * | `GET /api/vehicle-limit?lng=&lat=` | [vehicleLimit] |
 * | `GET /api/location-name?lng=&lat=` | [locationName] |
 * | `GET /api/coord2text?lng=&lat=` | [coord2text] |
 * | `GET /api/amap/regeo?lng=&lat=&extensions=` | [amapRegeo] |
 * | `GET /api/amap/convert?lng=&lat=&from=` | [amapConvert] |
 * | `GET /data/cities.json` | [cities] |
 *
 * 失败统一抛 [WeatherException]（HTTP / 上游 status / 非 JSON / 网络 / 未配置高德 key）。
 */
interface WeatherApi {
    /** `/api/report`：天气 v2.5（16 天日预报、120 小时小时预报、预警）与 8 类生活指数并行请求。 */
    suspend fun report(longitude: Double, latitude: Double): WeatherReport

    /** 仅天气 v2.5（主天气 30 分钟缓存）；默认从 [report] 结果拆出，便于测试替身只实现 [report]。 */
    suspend fun weather(longitude: Double, latitude: Double): CaiyunWeatherResponse = report(longitude, latitude).weather

    /** 仅 15 天生活指数 v1（独立 2 小时缓存）；默认从 [report] 结果拆出。 */
    suspend fun lifeIndices(longitude: Double, latitude: Double): CaiyunLifeIndexResponse =
        report(longitude, latitude).lifeIndices

    /** Starplucker 正向地理编码：关键词 → 候选区县（最多 [limit] 条）；默认无远程结果。 */
    suspend fun searchGeo(keyword: String, limit: Int = 5): List<GeoPlace> = emptyList()

    /** Starplucker 逆向地理编码：坐标 → 区县级地名；默认无结果（由调用方回退既有解析）。 */
    suspend fun reverseGeo(longitude: Double, latitude: Double): GeoPlace? = null

    /** `/api/vehicle-limit`：按日期排列的限行规则，调用方按天气接口时区取「今天」。 */
    suspend fun vehicleLimit(longitude: Double, latitude: Double): CaiyunVehicleLimitResponse

    /** `/api/location-name`：高德已配置时先转坐标再逆地理，失败回退彩云 coord2text；返回短名称。 */
    suspend fun locationName(longitude: Double, latitude: Double): ResolvedLocation

    /** `/api/coord2text`：直接调彩云坐标转区县名（内部参数顺序为 `lat,lng`）。 */
    suspend fun coord2text(longitude: Double, latitude: Double): String

    /** `/api/amap/regeo`：高德逆地理编码直连；未配置 `AMAP_KEY` 时抛 [WeatherException.Configuration]。 */
    suspend fun amapRegeo(
        longitude: Double,
        latitude: Double,
        extensions: String = "base",
        radius: Int? = null,
    ): AmapRegeoResult

    /** `/api/amap/convert`：坐标转高德坐标；`coordsys` 为 `gps` / `mapbar` / `baidu`。 */
    suspend fun amapConvert(
        longitude: Double,
        latitude: Double,
        coordsys: String = "gps",
    ): List<AmapCoordinate>

    /** `/data/cities.json`：随 App 打包的 494 城目录（离线，不发起网络请求）。 */
    suspend fun cities(): List<WeatherCity>
}

/** [WeatherApi] 的默认实现，组合 [CaiyunWeatherClient]、[AmapWeatherClient] 与 [CityCatalog]。 */
class DefaultWeatherApi(
    private val caiyun: CaiyunWeatherClient,
    private val amap: AmapWeatherClient,
    private val geo: StarpluckerGeoClient,
    private val cityCatalogProvider: suspend () -> CityCatalog = { CityCatalog.EMPTY },
    private val onAmapFallback: (Throwable) -> Unit = {},
) : WeatherApi {

    /** 已有城市目录（测试 / 内存目录）时用。 */
    constructor(
        http: HttpClient,
        config: WeatherConfig,
        cityCatalog: CityCatalog,
        onAmapFallback: (Throwable) -> Unit = {},
    ) : this(
        caiyun = CaiyunWeatherClient(http),
        amap = AmapWeatherClient(
            http = http,
            keyProvider = { config.amapKey },
            jscodeProvider = { config.amapJscode },
        ),
        geo = StarpluckerGeoClient(http),
        cityCatalogProvider = { cityCatalog },
        onAmapFallback = onAmapFallback,
    )

    /** 生产装配用：城市目录按需从打包资源读取（`CityCatalogRepository`）。 */
    constructor(
        http: HttpClient,
        config: WeatherConfig,
        cityCatalogProvider: suspend () -> CityCatalog,
        onAmapFallback: (Throwable) -> Unit = {},
    ) : this(
        caiyun = CaiyunWeatherClient(http),
        amap = AmapWeatherClient(
            http = http,
            keyProvider = { config.amapKey },
            jscodeProvider = { config.amapJscode },
        ),
        geo = StarpluckerGeoClient(http),
        cityCatalogProvider = cityCatalogProvider,
        onAmapFallback = onAmapFallback,
    )

    private val resolver = WeatherLocationResolver(
        caiyun = caiyun,
        amap = amap,
        onAmapFallback = onAmapFallback,
    )

    override suspend fun report(longitude: Double, latitude: Double): WeatherReport =
        caiyun.getWeatherReport(longitude, latitude)

    override suspend fun weather(longitude: Double, latitude: Double): CaiyunWeatherResponse =
        caiyun.getWeather(longitude, latitude)

    override suspend fun lifeIndices(longitude: Double, latitude: Double): CaiyunLifeIndexResponse =
        caiyun.getLifeIndices(longitude, latitude)

    override suspend fun searchGeo(keyword: String, limit: Int): List<GeoPlace> =
        geo.geocode(keyword, limit = limit)

    override suspend fun reverseGeo(longitude: Double, latitude: Double): GeoPlace? =
        geo.reverse(longitude, latitude)

    override suspend fun vehicleLimit(longitude: Double, latitude: Double): CaiyunVehicleLimitResponse =
        caiyun.getVehicleLimit(longitude, latitude)

    override suspend fun locationName(longitude: Double, latitude: Double): ResolvedLocation =
        resolver.resolve(longitude, latitude)

    override suspend fun coord2text(longitude: Double, latitude: Double): String =
        caiyun.reverseGeocode(longitude, latitude)

    override suspend fun amapRegeo(
        longitude: Double,
        latitude: Double,
        extensions: String,
        radius: Int?,
    ): AmapRegeoResult = amap.regeo(longitude, latitude, extensions = extensions, radius = radius)

    override suspend fun amapConvert(
        longitude: Double,
        latitude: Double,
        coordsys: String,
    ): List<AmapCoordinate> = amap.convertCoordinates(longitude, latitude, coordsys = coordsys)

    override suspend fun cities(): List<WeatherCity> = cityCatalogProvider().cities

    val isAmapConfigured: Boolean get() = amap.isConfigured
}
