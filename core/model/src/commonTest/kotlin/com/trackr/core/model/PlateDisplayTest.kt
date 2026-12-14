package com.trackr.core.model

import kotlin.test.Test
import kotlin.test.assertEquals

class PlateDisplayTest {

    @Test
    fun newEnergyPlate_getsSeparatorAfterProvinceAndLetter() {
        assertEquals("陕A·03088D", formatPlateDisplay("陕A03088D"))
    }

    @Test
    fun standardPlate_getsSeparator() {
        assertEquals("沪A·12345", formatPlateDisplay("沪A12345"))
    }

    @Test
    fun alreadyFormatted_unchanged() {
        assertEquals("沪A·D8866", formatPlateDisplay("沪A·D8866"))
    }

    @Test
    fun fleetNumberOrNonPlate_unchanged() {
        assertEquals("417", formatPlateDisplay("417"))
        assertEquals("K102", formatPlateDisplay("K102"))
        assertEquals("沪", formatPlateDisplay("沪"))
    }
}
