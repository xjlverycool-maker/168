package com.trackr.core.network.weather

/**
 * 天气功能运行时配置（对应参考项目 weather-api 的环境变量）。
 *
 * - [amapKey]：高德 Web 服务 key（环境变量 / `local.properties` 的 `AMAP_KEY`）。留空时
 *   `location-name` 直接走彩云 `coord2text`，不发起任何高德请求。
 * - [amapJscode]：高德安全密钥 `jscode`（`AMAP_JSCODE`，可选）。
 *
 * 抓包里的高德 key 已确认失效（`INVALID_USER_SCODE`），不要写进源码或当作默认值。
 */
data class WeatherConfig(
    val amapKey: String = "",
    val amapJscode: String = "",
) {
    val amapConfigured: Boolean get() = amapKey.isNotBlank()

    companion object {
        val NONE = WeatherConfig()
    }
}
