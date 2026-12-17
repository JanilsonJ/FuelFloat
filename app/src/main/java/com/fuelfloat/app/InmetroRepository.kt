package com.fuelfloat.app

import android.content.Context
import org.json.JSONArray

class InmetroRepository(context: Context) {
    private val vehicles: List<VehicleData> = context.assets.open(ASSET_NAME).bufferedReader(Charsets.UTF_8).use { reader ->
        val array = JSONArray(reader.readText())
        (0 until array.length()).mapNotNull { index ->
            runCatching {
                val item = array.getJSONObject(index)
                VehicleData(
                    marca = item.getString("marca"), modelo = item.getString("modelo"),
                    ano = item.getString("ano"), versao = item.getString("versao"),
                    etanol_cidade = item.getDouble("etanol_cidade"),
                    etanol_estrada = item.getDouble("etanol_estrada"),
                    gasolina_cidade = item.getDouble("gasolina_cidade"),
                    gasolina_estrada = item.getDouble("gasolina_estrada")
                )
            }.getOrNull()
        }
    }

    fun all(): List<VehicleData> = vehicles
    fun marcas(): List<String> = vehicles.map { it.marca }.distinct().sorted()
    fun modelos(marca: String): List<String> = vehicles.filter { it.marca == marca }.map { it.modelo }.distinct().sorted()
    fun anos(marca: String, modelo: String): List<String> = vehicles.filter { it.marca == marca && it.modelo == modelo }.map { it.ano }.distinct().sortedDescending()
    fun versoes(marca: String, modelo: String, ano: String): List<VehicleData> = vehicles.filter {
        it.marca == marca && it.modelo == modelo && it.ano == ano
    }.sortedBy { it.versao }

    companion object { private const val ASSET_NAME = "inmetro_veiculos.json" }
}
