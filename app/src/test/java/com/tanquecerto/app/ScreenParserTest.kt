package com.tanquecerto.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenParserTest {
    @Test
    fun parsesBrazilianCurrencyAndFuelLabels() {
        val prices = ScreenParser.parse(
            listOf("Etanol", "R$ 4,19", "Gasolina comum R$ 6,09", "Gasolina aditivada 6,29")
        )

        assertEquals(4.19, prices.ethanol!!, 0.001)
        assertEquals(6.09, prices.regular!!, 0.001)
        assertEquals(6.29, prices.premium!!, 0.001)
    }

    @Test
    fun ignoresNumbersWithoutTwoDecimalPlaces() {
        val prices = ScreenParser.parse(listOf("Etanol", "4,1", "R$ 4"))

        assertNull(prices.ethanol)
    }

    @Test
    fun parsesConsumptionWithBrazilianDecimalSeparator() {
        assertEquals(7.25, parseConsumption(" 7,25 ")!!, 0.001)
        assertNull(parseConsumption("0"))
        assertNull(parseConsumption("NaN"))
    }
}
