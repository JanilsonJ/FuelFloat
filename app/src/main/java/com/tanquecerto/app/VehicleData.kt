package com.tanquecerto.app

/** Consumos PBEV em km/l para cada combustível e ciclo. */
data class VehicleData(
    val marca: String,
    val modelo: String,
    val ano: String,
    val versao: String,
    val etanol_cidade: Double,
    val etanol_estrada: Double,
    val gasolina_cidade: Double,
    val gasolina_estrada: Double
) {
    fun displayName() = "$marca $modelo $ano $versao"
}
