package com.trackr.core.network.weather

import kotlinx.coroutines.CancellationException

/**
 * 定位名称解析：高德已配置时先 GPS → 高德坐标转换，再逆地理编码；
 * 任一步失败（含未配置）回退彩云 coord2text，返回区县 / 城区短名。
 */
class WeatherLocationResolver(
    private val caiyun: CaiyunWeatherClient,
    private val amap: AmapWeatherClient,
    private val onAmapFallback: (Throwable) -> Unit = {},
) {
    suspend fun resolve(longitude: Double, latitude: Double): ResolvedLocation {
        if (amap.isConfigured) {
            try {
                val converted = amap.convertCoordinates(longitude, latitude, coordsys = "gps").firstOrNull()
                val target = converted ?: AmapCoordinate(longitude, latitude)
                val regeo = amap.regeo(target.longitude, target.latitude, extensions = "base")
                if (regeo.address.isNotBlank()) {
                    return ResolvedLocation(
                        address = regeo.address,
                        source = "amap",
                        fullAddress = regeo.formattedAddress,
                        cityName = regeo.cityName,
                        adcode = regeo.adcode,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                onAmapFallback(error)
            }
        }
        val address = caiyun.reverseGeocode(longitude, latitude)
        return ResolvedLocation(address = address, source = "caiyun")
    }
}
