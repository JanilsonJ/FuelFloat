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
import android.widget.AutoCompleteTextView
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.util.Log
import coil.load
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.concurrent.thread
import com.fuelfloat.app.databinding.ActivityMainBinding
import androidx.core.view.WindowCompat
import java.util.Locale
import java.util.UUID

class MainActivity : Activity() {
    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: InmetroRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, true)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        repository = InmetroRepository(this)
        binding.overlayButton.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        binding.accessibilityButton.setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        binding.selectAppsButton.setOnClickListener { showAppPicker() }
        binding.manageCarsButton.setOnClickListener { showCarsDialog() }
        setupVehicleSelectors()
        binding.root.setOnTouchListener { _, event ->
            if (event.action == android.view.MotionEvent.ACTION_DOWN) {
                val focused = currentFocus
                if (focused === binding.gasolineConsumption || focused === binding.ethanolConsumption) {
                    val location = IntArray(2)
                    focused.getLocationOnScreen(location)
                    if (event.rawX < location[0] || event.rawX > location[0] + focused.width || event.rawY < location[1] || event.rawY > location[1] + focused.height) {
                        focused.clearFocus()
                        (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(focused.windowToken, 0)
                    }
                }
            }
            false
        }
    }

    override fun onResume() { super.onResume(); updateStatuses(); updateSelectedApps() }

    private fun setupVehicleSelectors() {
        val prefs = getSharedPreferences(FuelCalculatorAccessibilityService.PREFERENCES, MODE_PRIVATE)
        val brand = binding.brandInput; val model = binding.modelInput; val year = binding.yearInput; val version = binding.versionInput
        fun setOptions(view: AutoCompleteTextView, values: List<String>, onSelect: (String) -> Unit) {
            view.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, values))
            view.setOnItemClickListener { _, _, position, _ -> values.getOrNull(position)?.let(onSelect) }
        }
        fun fillVersions(make: String, modelName: String, modelYear: String) {
            val versions = repository.versoes(make, modelName, modelYear)
            setOptions(version, versions.map { it.versao }) { selected ->
                val car = versions.firstOrNull { it.versao == selected } ?: return@setOptions
                applyVehicle(car)
            }
        }
        fun fillYears(make: String, modelName: String) {
            val years = repository.anos(make, modelName)
            setOptions(year, years) { fillVersions(make, modelName, it) }
        }
        setOptions(brand, repository.marcas()) { make ->
            setOptions(model, repository.modelos(make)) { modelName -> fillYears(make, modelName) }
        }
        val savedName = prefs.getString("selected_pbev_vehicle", null)
        val initial = repository.all().firstOrNull { it.displayName() == savedName }
            ?: repository.all().firstOrNull { it.marca.equals("Hyundai", true) && it.modelo.contains("HB20X", true) && it.ano == "2021" }
            ?: repository.all().firstOrNull()
        if (initial != null) {
            brand.setText(initial.marca, false); setOptions(model, repository.modelos(initial.marca)) { fillYears(initial.marca, it) }
            model.setText(initial.modelo, false); setOptions(year, repository.anos(initial.marca, initial.modelo)) { fillVersions(initial.marca, initial.modelo, it) }
            year.setText(initial.ano, false); fillVersions(initial.marca, initial.modelo, initial.ano); version.setText(initial.versao, false)
            applyVehicle(initial)
        }
        binding.cycleToggle.addOnButtonCheckedListener { _, checkedId, checked ->
            if (checked) {
                val vehicle = selectedPbevVehicle ?: return@addOnButtonCheckedListener
                val consumption = when (checkedId) {
                    R.id.cycleRoad -> vehicle.gasolina_estrada to vehicle.etanol_estrada
                    R.id.cycleMixed -> ((vehicle.gasolina_cidade + vehicle.gasolina_estrada) / 2) to ((vehicle.etanol_cidade + vehicle.etanol_estrada) / 2)
                    else -> vehicle.gasolina_cidade to vehicle.etanol_cidade
                }
                binding.gasolineConsumption.setText(formatNumber(consumption.first)); binding.ethanolConsumption.setText(formatNumber(consumption.second))
                persistConsumption()
            }
        }
        val watcher = object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { persistConsumption(); renderVehicleSummary() }
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        }
        binding.gasolineConsumption.addTextChangedListener(watcher); binding.ethanolConsumption.addTextChangedListener(watcher)
    }

    private var selectedPbevVehicle: VehicleData? = null
    private var imageRequestId = 0
    private var lastImageQuery: String? = null
    private fun applyVehicle(data: VehicleData) {
        selectedPbevVehicle = data
        getSharedPreferences(FuelCalculatorAccessibilityService.PREFERENCES, MODE_PRIVATE).edit()
            .putString("selected_pbev_vehicle", data.displayName()).apply()
        val car = Vehicle("pbev-${data.marca}-${data.modelo}-${data.ano}-${data.versao}".hashCode().toString(), data.displayName(), data.gasolina_cidade, data.etanol_cidade, null, true)
        VehicleStore(this).save(car)
        val cycle = when (binding.cycleToggle.checkedButtonId) { R.id.cycleRoad -> data.gasolina_estrada to data.etanol_estrada; R.id.cycleMixed -> ((data.gasolina_cidade+data.gasolina_estrada)/2) to ((data.etanol_cidade+data.etanol_estrada)/2); else -> data.gasolina_cidade to data.etanol_cidade }
        binding.gasolineConsumption.setText(formatNumber(cycle.first)); binding.ethanolConsumption.setText(formatNumber(cycle.second))
        persistConsumption(); renderVehicleSummary()
    }
    private fun persistConsumption() {
        val gas = parseConsumption(binding.gasolineConsumption.text?.toString().orEmpty())
        val ethanol = parseConsumption(binding.ethanolConsumption.text?.toString().orEmpty())
        getSharedPreferences(FuelCalculatorAccessibilityService.PREFERENCES, MODE_PRIVATE).edit().apply {
            if (gas != null) putString("consumoGasolina", gas.toString())
            if (ethanol != null) putString("consumoEtanol", ethanol.toString())
            if (gas != null && ethanol != null && gas > 0) putString("fatorVeiculo", (ethanol / gas).toString())
        }.apply()
        VehicleStore(this).getSelectedVehicle()?.let { old ->
            if (gas != null || ethanol != null) VehicleStore(this).save(old.copy(gasolineKmPerLiter=gas ?: old.gasolineKmPerLiter, ethanolKmPerLiter=ethanol ?: old.ethanolKmPerLiter))
        }
    }
    private fun renderVehicleSummary() {
        val selected = selectedPbevVehicle ?: return
        val gas = parseConsumption(binding.gasolineConsumption.text?.toString().orEmpty()) ?: selected.gasolina_cidade
        val ethanol = parseConsumption(binding.ethanolConsumption.text?.toString().orEmpty()) ?: selected.etanol_cidade
        binding.vehicleTitle.text = "${selected.marca} ${selected.modelo}"
        binding.vehicleSubtitle.text = "${selected.versao} • ${selected.ano}"
        binding.cutoffBadge.text = "Corte Etanol: ${String.format(Locale("pt", "BR"), "%.1f%%", ethanol / gas * 100)}"
        binding.inmetroReference.text = "Inmetro: ${formatNumber(selected.etanol_cidade)} km/l (E) • ${formatNumber(selected.gasolina_cidade)} km/l (G)"
        val imageQuery = "${selected.marca} ${selected.modelo}"
        if (lastImageQuery != imageQuery) {
            lastImageQuery = imageQuery
            loadVehicleImage(imageQuery)
        }
    }

    private fun loadVehicleImage(query: String) {
        val requestId = ++imageRequestId
        val prefs = getSharedPreferences("vehicle_image_cache", MODE_PRIVATE)
        val key = query.lowercase(Locale.ROOT).hashCode().toString()
        val cached = prefs.getString(key, null)
        if (cached != null) {
            binding.vehicleImage.load(cached) { placeholder(ColorDrawable(Color.TRANSPARENT)); error(ColorDrawable(Color.TRANSPARENT)) }
            return
        }
        thread(name = "wikimedia-image-search") {
            val imageUrl = runCatching {
                val search = URLEncoder.encode(query, "UTF-8")
                val connection = (URL("https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrsearch=$search&gsrnamespace=6&gsrlimit=1&prop=imageinfo&iiprop=url&iiurlwidth=440&format=json").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000; readTimeout = 5000; setRequestProperty("User-Agent", "TanqueCerto/1.0 (personal Android app)")
                }
                val json = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
                connection.disconnect()
                val pages = json.optJSONObject("query")?.optJSONObject("pages") ?: return@runCatching null
                val page = pages.keys().asSequence().mapNotNull(pages::optJSONObject).firstOrNull() ?: return@runCatching null
                page.optJSONArray("imageinfo")?.optJSONObject(0)?.optString("thumburl")?.takeIf(String::isNotBlank)
            }.onFailure { Log.w("TANQUE_CERTO_IMAGE", "Busca Wikimedia indisponível", it) }.getOrNull()
            runOnUiThread {
                if (requestId != imageRequestId || imageUrl == null) return@runOnUiThread
                prefs.edit().putString(key, imageUrl).apply()
                binding.vehicleImage.load(imageUrl) { placeholder(ColorDrawable(Color.TRANSPARENT)); error(ColorDrawable(Color.TRANSPARENT)) }
            }
        }
    }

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
        binding.overlayButton.text = if (overlayEnabled) "Sobreposição ativa" else "Ativar sobreposição"
        val manager = getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager
        val enabled = manager.getEnabledAccessibilityServiceList(-1).any { info -> info.resolveInfo.serviceInfo.let {
            ComponentName(it.packageName, it.name) == ComponentName(this, FuelCalculatorAccessibilityService::class.java)
        } }
        binding.accessibilityButton.text = if (enabled) "Acessibilidade ativa" else "Ativar acessibilidade"
        binding.serviceStatus.text = if (enabled && overlayEnabled) "Serviço Ativo" else "Ativar Permissões"
        binding.serviceStatus.setTextColor(getColor(if (enabled && overlayEnabled) R.color.primary else R.color.error))
        binding.serviceStatus.setOnClickListener { if (!overlayEnabled) binding.overlayButton.performClick() else if (!enabled) binding.accessibilityButton.performClick() }
    }

    private data class InstalledApp(val packageName: String, val label: String)
    companion object { private const val VEHICLE_NAME_MAX_LENGTH = 30 }
}
