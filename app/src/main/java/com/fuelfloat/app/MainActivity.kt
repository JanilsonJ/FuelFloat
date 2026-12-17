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
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import com.fuelfloat.app.databinding.ActivityMainBinding
import java.util.Locale
import java.util.UUID

class MainActivity : Activity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: InmetroRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        repository = InmetroRepository(this)
        binding.overlayButton.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        binding.accessibilityButton.setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        binding.selectAppsButton.setOnClickListener { showAppPicker() }
        binding.manageCarsButton.setOnClickListener { showCarsDialog() }
        updateSelectedApps()
    }

    override fun onResume() { super.onResume(); updateStatuses(); updateSelectedApps() }

    private fun showAppPicker() {
        val apps = queryLaunchableApps(); if (apps.isEmpty()) return
        val preferences = getSharedPreferences(FuelCalculatorAccessibilityService.PREFERENCES, MODE_PRIVATE)
        val selected = preferences.getStringSet(FuelCalculatorAccessibilityService.TARGET_PACKAGES_KEY, emptySet()).orEmpty().toMutableSet()
        AlertDialog.Builder(this).setTitle("Escolha os apps monitorados")
            .setMultiChoiceItems(apps.map { "${it.label} (${it.packageName})" }.toTypedArray(), apps.map { it.packageName in selected }.toBooleanArray()) { _, index, checked ->
                if (checked) selected.add(apps[index].packageName) else selected.remove(apps[index].packageName)
            }.setNegativeButton("Cancelar", null).setPositiveButton("Salvar") { _, _ ->
                preferences.edit().putStringSet(FuelCalculatorAccessibilityService.TARGET_PACKAGES_KEY, selected.toSet()).remove(FuelCalculatorAccessibilityService.TARGET_PACKAGE_KEY).apply()
                updateSelectedApps()
            }.show()
    }

    private fun queryLaunchableApps(): List<InstalledApp> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val matches: List<ResolveInfo> = if (Build.VERSION.SDK_INT >= 33) packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0)) else {
            @Suppress("DEPRECATION") packageManager.queryIntentActivities(intent, 0)
        }
        return matches.mapNotNull { info -> info.activityInfo?.packageName?.let { InstalledApp(it, info.loadLabel(packageManager).toString()) } }
            .distinctBy { it.packageName }.filterNot { it.packageName == packageName }.sortedBy { it.label.lowercase() }
    }

    private fun updateSelectedApps() {
        val selected = getSharedPreferences(FuelCalculatorAccessibilityService.PREFERENCES, MODE_PRIVATE)
            .getStringSet(FuelCalculatorAccessibilityService.TARGET_PACKAGES_KEY, emptySet()).orEmpty()
        val labels = queryLaunchableApps().filter { it.packageName in selected }.map { it.label }
        binding.selectedAppsStatus.text = "Apps selecionados: ${labels.joinToString().ifBlank { if (selected.isEmpty()) "nenhum" else selected.joinToString() }}"
    }

    private fun showCarsDialog() {
        val cars = VehicleStore(this).getVehicles()
        val labels = cars.map { "${it.name} (${it.consumptionLabel()})" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Veículos cadastrados")
            .setItems(labels) { _, index -> showCarActions(cars[index]) }
            .setPositiveButton("Adicionar veículo") { _, _ -> showCarForm(null) }
            .setNegativeButton("Fechar", null).show()
    }

    private fun showCarActions(car: Vehicle) {
        AlertDialog.Builder(this).setTitle(car.name).setItems(arrayOf("Editar", "Excluir")) { _, which ->
            if (which == 0) showCarForm(car) else VehicleStore(this).deleteVehicle(car.id)
        }.show()
    }

    /** O PBEV é opcional e fica dentro do cadastro; o usuário ainda pode preencher tudo manualmente. */
    private fun showCarForm(existing: Vehicle?) {
        val density = resources.displayMetrics.density
        val padding = (20 * density).toInt()
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(padding, 0, padding, 0) }
        fun field(hint: String, value: String = "", numeric: Boolean = false): EditText = EditText(this).apply {
            this.hint = hint
            setText(value)
            if (numeric) inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            form.addView(this)
        }
        val name = field("Nome do veículo", existing?.name.orEmpty()).also { it.filters = arrayOf(InputFilter.LengthFilter(VEHICLE_NAME_MAX_LENGTH)) }
        val pbevToggle = android.widget.Button(this).apply { text = "Selecionar veículo do Inmetro (PBEV)" }
        form.addView(pbevToggle)
        val selectionSummary = TextView(this).apply { textSize = 13f; visibility = View.GONE }
        form.addView(selectionSummary)
        val cycleLabel = TextView(this).apply { text = "Perfil de uso"; setPadding(0, (8 * density).toInt(), 0, 0) }
        form.addView(cycleLabel)
        val cycle = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val city = RadioButton(this).apply { id = View.generateViewId(); text = "Cidade" }
        val road = RadioButton(this).apply { id = View.generateViewId(); text = "Estrada" }
        val mixed = RadioButton(this).apply { id = View.generateViewId(); text = "Misto" }
        cycle.addView(city); cycle.addView(road); cycle.addView(mixed); city.isChecked = true
        form.addView(cycle)
        val gasoline = field("Consumo Médio Gasolina (km/l)", existing?.gasolineKmPerLiter?.let(::formatNumber).orEmpty(), true)
        val ethanol = field("Consumo Médio Etanol (km/l)", existing?.ethanolKmPerLiter?.let(::formatNumber).orEmpty(), true)
        val factor = TextView(this).apply { textSize = 14f; setPadding(0, (4 * density).toInt(), 0, 0) }
        form.addView(factor)
        val gasolineCheck = CheckBox(this).apply { text = "Gasolina (comum e aditivada)"; isChecked = existing?.gasolineKmPerLiter != null }
        val ethanolCheck = CheckBox(this).apply { text = "Etanol"; isChecked = existing?.acceptsEthanol ?: true }
        val dieselCheck = CheckBox(this).apply { text = "Diesel"; isChecked = existing?.dieselKmPerLiter != null }
        form.addView(gasolineCheck); form.addView(ethanolCheck); form.addView(dieselCheck)
        val diesel = field("Consumo Diesel (km/l)", existing?.dieselKmPerLiter?.let(::formatNumber).orEmpty(), true)
        gasoline.visibility = if (gasolineCheck.isChecked) View.VISIBLE else View.GONE
        ethanol.visibility = if (ethanolCheck.isChecked) View.VISIBLE else View.GONE
        diesel.visibility = if (dieselCheck.isChecked) View.VISIBLE else View.GONE
        gasolineCheck.setOnCheckedChangeListener { _, checked -> gasoline.visibility = if (checked) View.VISIBLE else View.GONE }
        ethanolCheck.setOnCheckedChangeListener { _, checked -> ethanol.visibility = if (checked) View.VISIBLE else View.GONE }
        dieselCheck.setOnCheckedChangeListener { _, checked -> diesel.visibility = if (checked) View.VISIBLE else View.GONE }
        var selectedPbev: VehicleData? = null
        var applyingPbev = false
        fun updateFactor() {
            val gas = parseConsumption(gasoline.text.toString()); val eth = parseConsumption(ethanol.text.toString())
            factor.text = if (gas != null && gas > 0 && eth != null) "Fator de Compensação do Veículo: ${String.format(Locale("pt", "BR"), "%.1f%%", eth / gas * 100)}" else "Fator de Compensação do Veículo: —"
        }
        fun fillFromPbev(vehicle: VehicleData) {
            val pair = when (cycle.checkedRadioButtonId) {
                road.id -> vehicle.gasolina_estrada to vehicle.etanol_estrada
                mixed.id -> ((vehicle.gasolina_cidade + vehicle.gasolina_estrada) / 2.0) to ((vehicle.etanol_cidade + vehicle.etanol_estrada) / 2.0)
                else -> vehicle.gasolina_cidade to vehicle.etanol_cidade
            }
            applyingPbev = true
            gasoline.setText(formatNumber(pair.first)); ethanol.setText(formatNumber(pair.second))
            applyingPbev = false
            updateFactor()
        }
        listOf(gasoline, ethanol).forEach { edit -> edit.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = updateFactor()
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        }) }
        cycle.setOnCheckedChangeListener { _, _ -> selectedPbev?.let(::fillFromPbev) }
        pbevToggle.setOnClickListener {
            showPbevPicker { vehicle ->
                selectedPbev = vehicle
                name.setText(vehicle.displayName())
                selectionSummary.text = "${vehicle.marca} • ${vehicle.modelo} • ${vehicle.ano} • ${vehicle.versao}"
                selectionSummary.visibility = View.VISIBLE
                gasolineCheck.isChecked = true; ethanolCheck.isChecked = true
                fillFromPbev(vehicle)
            }
        }
        updateFactor()
        AlertDialog.Builder(this).setTitle(if (existing == null) "Cadastrar veículo" else "Editar veículo")
            .setView(form).setNegativeButton("Cancelar", null).setPositiveButton("Salvar", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val carName = name.text.toString().trim()
                        val gas = parseConsumption(gasoline.text.toString()).takeIf { gasolineCheck.isChecked }
                        val eth = parseConsumption(ethanol.text.toString()).takeIf { ethanolCheck.isChecked }
                        val die = parseConsumption(diesel.text.toString()).takeIf { dieselCheck.isChecked }
                        val invalid = carName.isBlank() || (!gasolineCheck.isChecked && !ethanolCheck.isChecked && !dieselCheck.isChecked) ||
                            (gasolineCheck.isChecked && gas == null) || (ethanolCheck.isChecked && eth == null) || (dieselCheck.isChecked && die == null)
                        if (invalid) {
                            Toast.makeText(this, "Informe nome, combustíveis e consumos válidos", Toast.LENGTH_LONG).show()
                            return@setOnClickListener
                        }
                        val car = Vehicle(existing?.id ?: UUID.randomUUID().toString(), carName, gas, eth, die, ethanolCheck.isChecked)
                        VehicleStore(this).save(car)
                        if (selectedPbev != null) savePbevMetadata(car.id, selectedPbev!!, when (cycle.checkedRadioButtonId) { road.id -> "estrada"; mixed.id -> "misto"; else -> "cidade" })
                        dialog.dismiss()
                    }
                }
            }.show()
    }

    private fun showPbevPicker(onSelected: (VehicleData) -> Unit) {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; val p = (16 * resources.displayMetrics.density).toInt(); setPadding(p, 0, p, 0) }
        fun spinner(hint: String): Spinner = Spinner(this).also { it.prompt = hint; layout.addView(it) }
        val brand = spinner("Marca"); val model = spinner("Modelo"); val year = spinner("Ano"); val version = spinner("Versão / motorização")
        fun <T> fill(spinner: Spinner, values: List<T>, label: (T) -> String = { it.toString() }, selected: (T?) -> Unit) {
            spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, values.map(label)).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
            spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: AdapterView<*>?) = selected(null)
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = selected(values.getOrNull(position))
            }
        }
        fun clear(spinner: Spinner) { spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, emptyList<String>()); spinner.isEnabled = false }
        clear(model); clear(year); clear(version)
        fill(brand, repository.marcas()) { make ->
            clear(model); clear(year); clear(version)
            if (make != null) {
                model.isEnabled = true
                fill(model, repository.modelos(make)) { modelName ->
                    clear(year); clear(version)
                    if (modelName != null) {
                        year.isEnabled = true
                        fill(year, repository.anos(make, modelName)) { modelYear ->
                            clear(version)
                            if (modelYear != null) {
                                version.isEnabled = true
                                fill(version, repository.versoes(make, modelName, modelYear), { it.versao }) { }
                            }
                        }
                    }
                }
            }
        }
        AlertDialog.Builder(this).setTitle("Selecionar veículo do Inmetro")
            .setView(layout).setNegativeButton("Cancelar", null)
            .setPositiveButton("Usar versão", null).create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val make = brand.selectedItem?.toString()
                        val modelName = model.selectedItem?.toString()
                        val modelYear = year.selectedItem?.toString()
                        val versionName = version.selectedItem?.toString()
                        val match = if (make != null && modelName != null && modelYear != null && versionName != null)
                            repository.versoes(make, modelName, modelYear).firstOrNull { it.versao == versionName } else null
                        if (match == null) Toast.makeText(this, "Selecione marca, modelo, ano e versão", Toast.LENGTH_SHORT).show()
                        else { dialog.dismiss(); onSelected(match) }
                    }
                }
            }.show()
    }

    private fun savePbevMetadata(id: String, data: VehicleData, cycle: String) {
        getSharedPreferences(FuelCalculatorAccessibilityService.PREFERENCES, MODE_PRIVATE).edit()
            .putString("pbev_$id", listOf(data.marca, data.modelo, data.ano, data.versao, cycle).joinToString("|"))
            .putString("consumoGasolina", getVehicleById(id)?.gasolineKmPerLiter?.toString())
            .putString("consumoEtanol", getVehicleById(id)?.ethanolKmPerLiter?.toString()).apply()
    }

    private fun getVehicleById(id: String) = VehicleStore(this).getVehicles().firstOrNull { it.id == id }
    private fun parseConsumption(value: String) = value.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
    private fun formatNumber(value: Double) = String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')

    private fun updateStatuses() {
        val overlayEnabled = Settings.canDrawOverlays(this)
        binding.overlayStatus.text = "Sobreposição: ${if (overlayEnabled) "ativa" else "inativa"}"
        binding.overlayButton.isEnabled = !overlayEnabled
        val manager = getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager
        val enabled = manager.getEnabledAccessibilityServiceList(-1).any { info -> info.resolveInfo.serviceInfo.let {
            ComponentName(it.packageName, it.name) == ComponentName(this, FuelCalculatorAccessibilityService::class.java)
        } }
        binding.accessibilityStatus.text = "Acessibilidade: ${if (enabled) "ativa" else "inativa"}"
        binding.accessibilityButton.isEnabled = !enabled
    }

    private data class InstalledApp(val packageName: String, val label: String)
    companion object { private const val VEHICLE_NAME_MAX_LENGTH = 30 }
}
