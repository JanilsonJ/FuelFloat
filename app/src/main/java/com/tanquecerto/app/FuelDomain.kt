package com.tanquecerto.app

import java.util.Locale

data class FuelOption(val name: String, val price: Double, val kind: FuelKind = FuelKind.OTHER)

enum class FuelKind { ETHANOL, GASOLINE, DIESEL, OTHER }

data class FuelPrices(
    val ethanol: Double? = null,
    val regular: Double? = null,
    val premium: Double? = null,
    val diesel: Double? = null,
    val other: List<FuelOption> = emptyList()
) {
    fun allOptions(): List<FuelOption> = buildList {
        ethanol?.let { add(FuelOption("Etanol", it, FuelKind.ETHANOL)) }
        regular?.let { add(FuelOption("Gasolina comum", it, FuelKind.GASOLINE)) }
        premium?.let { add(FuelOption("Gasolina aditivada", it, FuelKind.GASOLINE)) }
        diesel?.let { add(FuelOption("Diesel", it, FuelKind.DIESEL)) }
        addAll(other)
    }

    fun isEmpty() = allOptions().isEmpty()
}

data class FuelRecommendation(val fuel: String, val message: String)

data class Vehicle(
    val id: String,
    val name: String,
    val gasolineKmPerLiter: Double?,
    val ethanolKmPerLiter: Double?,
    val dieselKmPerLiter: Double?,
    val acceptsEthanol: Boolean,
    val brand: String = "",
    val model: String = "",
    val version: String = "",
    val imageUrl: String? = null,
    val localImagePath: String? = null,
    val category: String = "car"
) {
    fun consumptionLabel() = buildList {
        gasolineKmPerLiter?.let { add("gasolina $it km/L") }
        ethanolKmPerLiter?.let { add("etanol $it km/L") }
        dieselKmPerLiter?.let { add("diesel $it km/L") }
    }.joinToString(" • ")
}

object FuelCalculator {
    fun recommend(
        prices: FuelPrices,
        vehicle: Vehicle,
        premiumGasolineTolerance: Double = SettingsStore.DEFAULT_PREMIUM_GASOLINE_TOLERANCE
    ): FuelRecommendation {
        val gasolineConsumption = vehicle.gasolineKmPerLiter?.takeIf { it > 0 }
        val ethanolConsumption = vehicle.ethanolKmPerLiter?.takeIf { it > 0 && vehicle.acceptsEthanol }
        if (gasolineConsumption == null && ethanolConsumption == null) {
            return FuelRecommendation("", "Sem consumo válido cadastrado para ${vehicle.name}.")
        }

        val gasolinePrice = prices.regular ?: prices.premium
        val ethanolPrice = prices.ethanol
        if (gasolineConsumption != null && ethanolConsumption != null && gasolinePrice != null && ethanolPrice != null) {
            val ethanolCutoff = gasolinePrice * ethanolConsumption / gasolineConsumption
            if (ethanolPrice < ethanolCutoff) {
                val saving = ethanolCutoff - ethanolPrice
                return FuelRecommendation(
                    "ETANOL COMPENSA",
                    String.format(Locale("pt", "BR"), "Etanol a %.1f%% da gasolina • Economia de R$ %.2f/L", ethanolPrice / gasolinePrice * 100, saving)
                )
            }
        }

        val regular = prices.regular
        val premium = prices.premium
        if (regular != null) {
            val usePremium = premium != null && premium <= regular + premiumGasolineTolerance + 1e-9
            return FuelRecommendation(
                if (usePremium) "GASOLINA ADITIVADA" else "GASOLINA COMUM",
                if (usePremium) "Aditivada por até ${String.format(Locale("pt", "BR"), "R$ %.2f/L", premiumGasolineTolerance)} a mais" else "Melhor custo por quilômetro para o consumo informado"
            )
        }
        if (ethanolPrice != null && ethanolConsumption != null) {
            return FuelRecommendation("ETANOL", "Preço de gasolina não identificado; revise os valores capturados.")
        }
        if (premium != null) return FuelRecommendation("GASOLINA ADITIVADA", "Preço da gasolina comum não identificado; revise os valores capturados.")
        return FuelRecommendation("", "Preços insuficientes para comparar com segurança.")
    }
}

object ScreenParser {
    private val money = Regex("R\\$\\s*(\\d{1,3}(?:\\.\\d{3})*(?:[,.]\\d{2})|\\d+(?:[,.]\\d{2}))")
    private val standalone = Regex("(?<![\\d.,])(\\d+(?:[,.]\\d{2}))(?![\\d.,])")

    fun parse(lines: List<String>): FuelPrices {
        var ethanol: Double? = null
        var regular: Double? = null
        var premium: Double? = null
        var diesel: Double? = null
        val other = mutableListOf<FuelOption>()
        var current = ""

        lines.forEach { line ->
            val normalized = line.lowercase(Locale.ROOT)
            when {
                "etanol" in normalized || "álcool" in normalized || "alcool" in normalized -> current = "ethanol"
                "diesel" in normalized -> current = "diesel"
                "gasolina" in normalized || "comum" in normalized || "regular" in normalized ->
                    current = if ("aditiv" in normalized || "premium" in normalized) "premium" else "regular"
            }
            val raw = money.find(line)?.groupValues?.get(1) ?: standalone.find(line)?.groupValues?.get(1)
            val value = raw?.let(::parseBrazilianPrice) ?: return@forEach
            val fuelOnSameLine = when {
                "etanol" in normalized || "álcool" in normalized || "alcool" in normalized -> "ethanol"
                "diesel" in normalized -> "diesel"
                "gasolina" in normalized || "comum" in normalized || "regular" in normalized ->
                    if ("aditiv" in normalized || "premium" in normalized) "premium" else "regular"
                else -> current
            }
            when (fuelOnSameLine) {
                "ethanol" -> ethanol = value
                "diesel" -> diesel = value
                "regular" -> regular = value
                "premium" -> premium = value
                else -> other += FuelOption(line.take(48), value)
            }
        }
        return FuelPrices(ethanol, regular, premium, diesel, other.distinctBy { it.name to it.price })
    }

    private fun parseBrazilianPrice(raw: String): Double? =
        (if (',' in raw) raw.replace(".", "").replace(',', '.') else raw).toDoubleOrNull()
}

fun parseConsumption(value: String): Double? =
    value.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }

fun formatConsumption(value: Double): String =
    String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
