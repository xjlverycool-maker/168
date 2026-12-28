package com.trackr.feature.weather

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 顶部头图 Lottie 资产映射：彩云全量 skycon → 内置 Meteocons（MIT）fill 风格 JSON。
 */
class WeatherIconsTest {

    @Test
    fun weatherLottieAssetName_mapsAllSkycons() {
        val expected = mapOf(
            "CLEAR_DAY" to "clear-day.json",
            "CLEAR_NIGHT" to "clear-night.json",
            "PARTLY_CLOUDY_DAY" to "partly-cloudy-day.json",
            "PARTLY_CLOUDY_NIGHT" to "partly-cloudy-night.json",
            "CLOUDY" to "overcast.json",
            "LIGHT_HAZE" to "haze-day.json",
            "MODERATE_HAZE" to "haze-day.json",
            "HEAVY_HAZE" to "haze-day.json",
            "LIGHT_RAIN" to "rain.json",
            "MODERATE_RAIN" to "rain.json",
            "HEAVY_RAIN" to "thunderstorms-rain.json",
            "STORM_RAIN" to "thunderstorms-rain.json",
            "FOG" to "fog.json",
            "LIGHT_SNOW" to "snow.json",
            "MODERATE_SNOW" to "snow.json",
            "HEAVY_SNOW" to "snow.json",
            "STORM_SNOW" to "snow.json",
            "DUST" to "wind.json",
            "SAND" to "wind.json",
            "WIND" to "wind.json",
        )
        expected.forEach { (skycon, asset) ->
            assertEquals(asset, weatherLottieAssetName(skycon), "skycon=$skycon")
        }
    }

    @Test
    fun weatherLottieAssetName_fallsBackToNotAvailableForUnknownOrBlank() {
        assertEquals("not-available.json", weatherLottieAssetName("UNKNOWN"))
        assertEquals("not-available.json", weatherLottieAssetName(""))
        assertEquals("not-available.json", weatherLottieAssetName("SOMETHING_NEW"))
    }

    @Test
    fun weatherLottieAssetName_coversExactlyTheTwelveBundledFiles() {
        val skycons = listOf(
            "CLEAR_DAY", "CLEAR_NIGHT", "PARTLY_CLOUDY_DAY", "PARTLY_CLOUDY_NIGHT",
            "CLOUDY", "LIGHT_HAZE", "LIGHT_RAIN", "HEAVY_RAIN", "FOG",
            "LIGHT_SNOW", "WIND", "UNKNOWN",
        )
        val assets = skycons.map(::weatherLottieAssetName).toSet()
        assertEquals(12, assets.size)
    }
}
