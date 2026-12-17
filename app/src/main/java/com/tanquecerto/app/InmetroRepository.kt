package com.tanquecerto.app

import android.content.Context
import org.json.JSONArray

class InmetroRepository(context: Context) {
    private val vehicles: List<VehicleData> = loadVehicles(context)

    fun all(): List<VehicleData> = vehicles
    fun marcas(): List<String> = vehicles.groupBy { it.marca.trim().uppercase(java.util.Locale.ROOT) }
        .values.map { group -> group.first().marca.trim() }.sorted()
    fun modelos(marca: String): List<String> = vehicles.filter { it.marca.matchesCatalog(marca) }.map { it.modelo.trim() }.distinctBy { it.uppercase(java.util.Locale.ROOT) }.sorted()
    fun anos(marca: String, modelo: String): List<String> = vehicles.filter { it.marca.matchesCatalog(marca) && it.modelo.matchesCatalog(modelo) }.map { it.ano.trim() }.distinct().sortedDescending()
    fun versoes(marca: String, modelo: String, ano: String): List<VehicleData> = vehicles.filter {
        it.marca.matchesCatalog(marca) && it.modelo.matchesCatalog(modelo) && it.ano.matchesCatalog(ano)
    }.sortedBy { it.versao }

    private fun loadVehicles(context: Context): List<VehicleData> = try {
        context.assets.open(ASSET_NAME).bufferedReader(Charsets.UTF_8).use { reader ->
            val array = JSONArray(reader.readText())
            (0 until array.length()).mapNotNull { index ->
                runCatching {
                    val item = array.getJSONObject(index)
                    VehicleData(
                        marca = item.getString("marca").requireNotBlank("marca").normalizedName(),
                        modelo = item.getString("modelo").requireNotBlank("modelo").normalizedName(),
                        ano = item.getString("ano").requireNotBlank("ano").trim(),
                        versao = item.getString("versao").requireNotBlank("versao").normalizedName(),
                        etanol_cidade = item.getDouble("etanol_cidade").requirePositive("etanol_cidade"),
                        etanol_estrada = item.getDouble("etanol_estrada").requirePositive("etanol_estrada"),
                        gasolina_cidade = item.getDouble("gasolina_cidade").requirePositive("gasolina_cidade"),
                        gasolina_estrada = item.getDouble("gasolina_estrada").requirePositive("gasolina_estrada")
                    )
                }.getOrNull()
            }.distinctBy { it.displayName() }
        }
    } catch (error: Exception) {
        throw IllegalStateException("Não foi possível carregar o catálogo local do PBEV.", error)
    }

    private fun String.requireNotBlank(field: String): String =
        trim().takeIf(String::isNotEmpty) ?: error("Campo '$field' vazio")

    private fun String.matchesCatalog(param: String): Boolean = trim().equals(param.trim(), ignoreCase = true)

    private fun String.normalizedName(): String = trim().lowercase(java.util.Locale.ROOT)
        .split(Regex("\\s+")).joinToString(" ") { it.replaceFirstChar { c -> c.titlecase(java.util.Locale("pt", "BR")) } }

    private fun Double.requirePositive(field: String): Double =
        takeIf { it.isFinite() && it > 0 } ?: error("Campo '$field' inválido")

    private companion object { const val ASSET_NAME = "inmetro_veiculos.json" }
}
