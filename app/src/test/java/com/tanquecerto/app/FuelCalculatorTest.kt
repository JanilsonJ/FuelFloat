package com.tanquecerto.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FuelCalculatorTest {
    private val flexVehicle = Vehicle("car-1", "Flex", 10.0, 7.0, null, true)

    @Test
    fun ethanolIsRecommendedBelowVehicleCutoff() {
        val recommendation = FuelCalculator.recommend(FuelPrices(ethanol = 4.19, regular = 6.0), flexVehicle)

        assertEquals("ETANOL COMPENSA", recommendation.fuel)
        assertTrue(recommendation.message.contains("Economia"))
    }

    @Test
    fun gasolineIsRecommendedWhenEthanolExceedsCutoff() {
        val recommendation = FuelCalculator.recommend(FuelPrices(ethanol = 4.21, regular = 6.0), flexVehicle)

        assertEquals("GASOLINA COMUM", recommendation.fuel)
    }

    @Test
    fun premiumGasolineIsSelectedWithinConfiguredTolerance() {
        val recommendation = FuelCalculator.recommend(FuelPrices(regular = 6.0, premium = 6.15), flexVehicle)

        assertEquals("GASOLINA ADITIVADA", recommendation.fuel)
    }

    @Test
    fun rejectsVehicleWithoutValidConsumption() {
        val vehicle = flexVehicle.copy(gasolineKmPerLiter = 0.0, ethanolKmPerLiter = -1.0)

        assertTrue(FuelCalculator.recommend(FuelPrices(regular = 6.0), vehicle).fuel.isEmpty())
    }
}
