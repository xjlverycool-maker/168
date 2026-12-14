package com.trackr.feature.bus.citypicker

import com.trackr.core.model.TransitCity
import kotlin.test.Test
import kotlin.test.assertEquals

class CityPickerHotCitiesTest {

    private fun city(name: String, hot: Boolean) = TransitCity(cityId = name, cityName = name, isHot = hot)

    @Test
    fun keepsAllHotCitiesInSourceOrder() {
        val cities = listOf(city("北京", true)) +
            (1..20).map { city("普通$it", false) } +
            listOf(city("西安", true))
        assertEquals(listOf("北京", "西安"), hotCitiesOf(cities, null).map { it.cityName })
    }

    @Test
    fun fallsBackToFirstEightWhenNothingIsHot() {
        val cities = (1..12).map { city("城市$it", false) }
        assertEquals(cities.take(8), hotCitiesOf(cities, null))
    }

    @Test
    fun explicitOverrideWins() {
        val override = listOf(city("指定", false))
        assertEquals(override, hotCitiesOf(listOf(city("北京", true)), override))
    }
}
