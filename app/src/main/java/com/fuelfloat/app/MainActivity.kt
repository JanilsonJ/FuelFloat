package com.fuelfloat.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import android.widget.CheckBox
import android.text.InputFilter
import com.fuelfloat.app.databinding.ActivityMainBinding

class MainActivity : Activity() {
    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.overlayButton.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        }
        binding.accessibilityButton.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        binding.selectAppsButton.setOnClickListener { showAppPicker() }
        binding.manageCarsButton.setOnClickListener { showCarsDialog() }
        initializeEtanoisSelectionIfNeeded()
        updateSelectedApps()
    }

    override fun onResume() {
        super.onResume()
        updateStatuses()
    }

    private fun showAppPicker() {
        val apps = queryLaunchableApps()
        if (apps.isEmpty()) return

        val preferences = getSharedPreferences(FuelCalculatorAccessibilityService.PREFERENCES, MODE_PRIVATE)
        val selected = preferences.getStringSet(FuelCalculatorAccessibilityService.TARGET_PACKAGES_KEY, emptySet())
            .orEmpty().toMutableSet()
        val labels = apps.map { "${it.label} (${it.packageName})" }.toTypedArray()
        val checked = apps.map { it.packageName in selected }.toBooleanArray()

        AlertDialog.Builder(this)
            .setTitle("Escolha os apps monitorados")
            .setMultiChoiceItems(labels, checked) { _, index, isChecked ->
                if (isChecked) selected.add(apps[index].packageName) else selected.remove(apps[index].packageName)
            }
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Salvar") { _, _ ->
                preferences.edit()
                    .putStringSet(FuelCalculatorAccessibilityService.TARGET_PACKAGES_KEY, selected.toSet())
                    .remove(FuelCalculatorAccessibilityService.TARGET_PACKAGE_KEY)
                    .apply()
                updateSelectedApps()
            }
            .show()
    }

    private fun queryLaunchableApps(): List<InstalledApp> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val matches: List<ResolveInfo> = if (Build.VERSION.SDK_INT >= 33) {
            packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(intent, 0)
        }
        return matches.mapNotNull { info ->
            val appPackage = info.activityInfo?.packageName ?: return@mapNotNull null
            InstalledApp(appPackage, info.loadLabel(packageManager).toString())
        }.distinctBy { it.packageName }
            .filterNot { it.packageName == packageName }
            .sortedBy { it.label.lowercase() }
    }

    private fun initializeEtanoisSelectionIfNeeded() {
        val preferences = getSharedPreferences(FuelCalculatorAccessibilityService.PREFERENCES, MODE_PRIVATE)
        val selected = preferences.getStringSet(FuelCalculatorAccessibilityService.TARGET_PACKAGES_KEY, emptySet())
            .orEmpty().toMutableSet()
        val legacyPackage = preferences.getString(FuelCalculatorAccessibilityService.TARGET_PACKAGE_KEY, null)
        val postoAkiApps = queryLaunchableApps()
            .filter { it.packageName.startsWith(FuelCalculatorAccessibilityService.POSTOAKI_PACKAGE_PREFIX) }
            .map { it.packageName }

        // Always include installed PostoAki white-label apps, while preserving manual selections.
        selected.addAll(postoAkiApps)
        if (selected.isEmpty() && legacyPackage != null) selected.add(legacyPackage)
        if (selected.isEmpty()) return

        preferences.edit()
            .putStringSet(FuelCalculatorAccessibilityService.TARGET_PACKAGES_KEY, selected)
            .remove(FuelCalculatorAccessibilityService.TARGET_PACKAGE_KEY)
            .apply()
    }

    private fun updateSelectedApps() {
        val selected = getSharedPreferences(FuelCalculatorAccessibilityService.PREFERENCES, MODE_PRIVATE)
            .getStringSet(FuelCalculatorAccessibilityService.TARGET_PACKAGES_KEY, emptySet()).orEmpty()
        if (selected.isEmpty()) {
            binding.selectedAppsStatus.text = "Apps selecionados: nenhum"
            return
        }
        val labels = queryLaunchableApps().filter { it.packageName in selected }.map { it.label }
        binding.selectedAppsStatus.text = "Apps selecionados: ${labels.joinToString().ifBlank { selected.joinToString() }}"
    }

    private fun showCarsDialog() {
        val cars = VehicleStore(this).getVehicles().toMutableList()
        val labels = cars.map { "${it.name} (${it.consumptionLabel()})" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Veículos cadastrados")
            .setItems(labels) { _, index -> showCarActions(cars[index]) }
            .setPositiveButton("Adicionar veículo") { _, _ -> showCarForm(null) }
            .setNegativeButton("Fechar", null).show()
    }

    private fun showCarActions(car: Vehicle) {
        AlertDialog.Builder(this).setTitle(car.name)
            .setItems(arrayOf("Editar", "Excluir")) { _, which ->
                if (which == 0) showCarForm(car) else {
                    VehicleStore(this).deleteVehicle(car.id)
                    Toast.makeText(this, "Veículo removido", Toast.LENGTH_SHORT).show()
                }
            }.show()
    }

    private fun showCarForm(existing: Vehicle?) {
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 8, 48, 0) }
        fun field(hint: String, value: String = "", numeric: Boolean = false) = EditText(this).apply {
            this.hint = hint; setText(value)
            if (numeric) inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            form.addView(this)
        }
        val name = field("Nome do veículo", existing?.name.orEmpty())
        name.filters = arrayOf(InputFilter.LengthFilter(VEHICLE_NAME_MAX_LENGTH))
        val gasolineCheck = CheckBox(this).apply { text = "Gasolina (comum e aditivada)"; isChecked = existing?.gasolineKmPerLiter != null }
        val ethanolCheck = CheckBox(this).apply { text = "Etanol"; isChecked = existing?.acceptsEthanol ?: true }
        val dieselCheck = CheckBox(this).apply { text = "Diesel"; isChecked = existing?.dieselKmPerLiter != null }
        form.addView(ethanolCheck)
        form.addView(gasolineCheck)
        form.addView(dieselCheck)
        val gasoline = field("Consumo gasolina (km/L)", existing?.gasolineKmPerLiter?.toString().orEmpty(), true)
        val ethanol = field("Consumo etanol (km/L)", existing?.ethanolKmPerLiter?.toString().orEmpty(), true)
        gasoline.visibility = if (gasolineCheck.isChecked) android.view.View.VISIBLE else android.view.View.GONE
        gasolineCheck.setOnCheckedChangeListener { _, checked -> gasoline.visibility = if (checked) android.view.View.VISIBLE else android.view.View.GONE }
        val diesel = field("Consumo diesel (km/L)", existing?.dieselKmPerLiter?.toString().orEmpty(), true)
        diesel.visibility = if (dieselCheck.isChecked) android.view.View.VISIBLE else android.view.View.GONE
        dieselCheck.setOnCheckedChangeListener { _, checked -> diesel.visibility = if (checked) android.view.View.VISIBLE else android.view.View.GONE }
        ethanol.visibility = if (ethanolCheck.isChecked) android.view.View.VISIBLE else android.view.View.GONE
        ethanolCheck.setOnCheckedChangeListener { _, checked -> ethanol.visibility = if (checked) android.view.View.VISIBLE else android.view.View.GONE }
        AlertDialog.Builder(this).setTitle(if (existing == null) "Cadastrar veículo" else "Editar veículo")
            .setView(form).setNegativeButton("Cancelar", null).setPositiveButton("Salvar", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val carName = name.text.toString().trim()
                        val gas = gasoline.text.toString().replace(',', '.').toDoubleOrNull()
                        val eth = ethanol.text.toString().replace(',', '.').toDoubleOrNull()
                        val die = diesel.text.toString().replace(',', '.').toDoubleOrNull()
                        val noFuelSelected = !gasolineCheck.isChecked && !ethanolCheck.isChecked && !dieselCheck.isChecked
                        if (carName.isBlank() || noFuelSelected ||
                            (gasolineCheck.isChecked && (gas == null || gas <= 0)) ||
                            (ethanolCheck.isChecked && (eth == null || eth <= 0)) ||
                            (dieselCheck.isChecked && (die == null || die <= 0))) {
                            Toast.makeText(this, "Informe nome e consumos válidos para os combustíveis aceitos", Toast.LENGTH_LONG).show(); return@setOnClickListener
                        }
                        val car = Vehicle(existing?.id ?: java.util.UUID.randomUUID().toString(), carName, gas?.takeIf { gasolineCheck.isChecked },
                            eth.takeIf { ethanolCheck.isChecked }, die.takeIf { dieselCheck.isChecked }, ethanolCheck.isChecked)
                        VehicleStore(this).save(car)
                        dialog.dismiss()
                    }
                }
            }.show()
    }

    private fun updateStatuses() {
        val overlayEnabled = Settings.canDrawOverlays(this)
        binding.overlayStatus.text = "Sobreposição: ${if (overlayEnabled) "ativa" else "inativa"}"
        binding.overlayButton.isEnabled = !overlayEnabled

        val accessibilityEnabled = isAccessibilityServiceEnabled()
        binding.accessibilityStatus.text = "Acessibilidade: ${if (accessibilityEnabled) "ativa" else "inativa"}"
        binding.accessibilityButton.isEnabled = !accessibilityEnabled
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val manager = getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager
        return manager.getEnabledAccessibilityServiceList(-1).any { info ->
            info.resolveInfo.serviceInfo.let { serviceInfo ->
                ComponentName(serviceInfo.packageName, serviceInfo.name) ==
                    ComponentName(this, FuelCalculatorAccessibilityService::class.java)
            }
        }
    }

    private data class InstalledApp(val packageName: String, val label: String)

    companion object { private const val VEHICLE_NAME_MAX_LENGTH = 30 }
}
