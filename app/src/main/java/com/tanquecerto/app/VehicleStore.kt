package com.tanquecerto.app

import android.content.Context
import android.content.SharedPreferences
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** Persistent adapter for the user's vehicle collection. */
class VehicleStore(context: Context) {
    private val preferences: SharedPreferences =
        context.getSharedPreferences(FuelCalculatorAccessibilityService.PREFERENCES, Context.MODE_PRIVATE)

    fun getVehicles(): List<Vehicle> = preferences.getString(KEY, "").orEmpty()
        .lineSequence()
        .filter(String::isNotBlank)
        .mapNotNull(::decode)
        .toList()

    fun save(vehicle: Vehicle) {
        persist(getVehicles().filterNot { it.id == vehicle.id } + vehicle)
        select(vehicle)
    }

    fun deleteVehicle(id: String) {
        persist(getVehicles().filterNot { it.id == id })
        if (preferences.getString(SELECTED, null) == id) {
            preferences.edit().remove(SELECTED).apply()
        }
    }

    fun select(vehicle: Vehicle) {
        preferences.edit().putString(SELECTED, vehicle.id).apply()
    }

    fun getSelectedVehicle(): Vehicle? {
        val vehicles = getVehicles()
        return vehicles.firstOrNull { it.id == preferences.getString(SELECTED, null) }
            ?: vehicles.firstOrNull()?.also(::select)
    }

    private fun persist(vehicles: List<Vehicle>) {
        preferences.edit().putString(KEY, vehicles.joinToString("\n", transform = ::encode)).apply()
    }

    private fun encode(vehicle: Vehicle): String = listOf(
        vehicle.id,
        URLEncoder.encode(vehicle.name, StandardCharsets.UTF_8.name()),
        vehicle.gasolineKmPerLiter?.toString().orEmpty(),
        vehicle.ethanolKmPerLiter?.toString().orEmpty(),
        vehicle.dieselKmPerLiter?.toString().orEmpty(),
        vehicle.acceptsEthanol.toString()
    ).joinToString("|")

    private fun decode(row: String): Vehicle? {
        val parts = row.split('|')
        if (parts.size != 6) return null
        return runCatching {
            Vehicle(
                id = parts[0],
                name = URLDecoder.decode(parts[1], StandardCharsets.UTF_8.name()),
                gasolineKmPerLiter = parts[2].toDoubleOrNull(),
                ethanolKmPerLiter = parts[3].toDoubleOrNull(),
                dieselKmPerLiter = parts[4].toDoubleOrNull(),
                acceptsEthanol = parts[5].toBooleanStrict()
            )
        }.getOrNull()
    }

    private companion object {
        const val KEY = "vehicles"
        const val SELECTED = "selected_vehicle"
    }
}
