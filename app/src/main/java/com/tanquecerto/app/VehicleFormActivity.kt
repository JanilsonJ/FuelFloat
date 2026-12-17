package com.tanquecerto.app

import android.app.Activity
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.core.view.WindowCompat
import com.google.android.material.button.MaterialButtonToggleGroup
import com.tanquecerto.app.databinding.ActivityVehicleFormBinding
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

class VehicleFormActivity : Activity() {
    private lateinit var binding: ActivityVehicleFormBinding
    private lateinit var repository: InmetroRepository
    private val store by lazy { VehicleStore(this) }
    private val executor = Executors.newSingleThreadExecutor()
    private var existing: Vehicle? = null
    private var selectedPbev: VehicleData? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, true)
        binding = ActivityVehicleFormBinding.inflate(layoutInflater)
        setContentView(binding.root)
        repository = InmetroRepository(this)
        existing = intent.getStringExtra(EXTRA_ID)?.let { id -> store.getVehicles().firstOrNull { it.id == id } }
        existing?.let(::populate)
        if (existing != null) {
            binding.modeToggle.check(binding.manualMode.id)
            binding.catalogPanel.visibility = View.GONE
        }
        binding.modeToggle.addOnButtonCheckedListener { _, checkedId, checked -> if (checked) binding.catalogPanel.visibility = if (checkedId == binding.catalogMode.id) View.VISIBLE else View.GONE }
        setupCatalog()
        binding.cycleToggle.addOnButtonCheckedListener { _, _, checked -> if (checked) selectedPbev?.let(::applyCatalog) }
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = updateFactor()
            override fun afterTextChanged(s: Editable?) = Unit
        }
        binding.gasolineInput.addTextChangedListener(watcher); binding.ethanolInput.addTextChangedListener(watcher)
        binding.saveVehicleButton.setOnClickListener { save() }
        binding.backButton.setOnClickListener { finish() }
        binding.searchImageButton.setOnClickListener { searchImage() }
        updateFactor()
    }

    private fun populate(car: Vehicle) {
        binding.brandField.setText(car.brand); binding.modelField.setText(car.model); binding.nameField.setText(car.name)
        binding.versionField.setText(car.version); binding.gasolineInput.setText(car.gasolineKmPerLiter?.let(::formatConsumption).orEmpty())
        binding.ethanolInput.setText(car.ethanolKmPerLiter?.let(::formatConsumption).orEmpty())
        binding.categoryInput.setText(car.category)
        car.imageUrl?.let { executor.execute { val bmp = WikimediaImages.download(it); runOnUiThread { bmp?.let(binding.vehicleImage::setImageBitmap) } } }
    }

    private fun setupCatalog() {
        fun prepare(view: android.widget.AutoCompleteTextView) {
            view.inputType = android.text.InputType.TYPE_NULL
            view.isFocusable = false
            view.isClickable = true
            view.setOnClickListener { (it as android.widget.AutoCompleteTextView).showDropDown() }
        }
        fun fill(view: android.widget.AutoCompleteTextView, options: List<String>, selected: (String) -> Unit) {
            view.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, options))
            view.isEnabled = options.isNotEmpty()
            view.setOnItemClickListener { _, _, position, _ -> options.getOrNull(position)?.let(selected) }
        }
        listOf(binding.catalogBrand, binding.catalogModel, binding.catalogYear, binding.catalogVersion).forEach(::prepare)
        binding.catalogModel.isEnabled = false
        binding.catalogYear.isEnabled = false
        binding.catalogVersion.isEnabled = false
        fill(binding.catalogBrand, repository.marcas()) { brand ->
            binding.catalogModel.setText("", false); binding.catalogYear.setText("", false); binding.catalogVersion.setText("", false)
            selectedPbev = null
            binding.catalogYear.isEnabled = false; binding.catalogVersion.isEnabled = false
            fill(binding.catalogModel, repository.modelos(brand)) { model ->
                binding.catalogYear.setText("", false); binding.catalogVersion.setText("", false)
                selectedPbev = null
                binding.catalogVersion.isEnabled = false
                fill(binding.catalogYear, repository.anos(brand, model)) { year ->
                    binding.catalogVersion.setText("", false)
                    selectedPbev = null
                    val versions = repository.versoes(brand, model, year)
                    fill(binding.catalogVersion, versions.map { it.versao }.distinct()) { version ->
                        selectedPbev = versions.firstOrNull { it.versao.equals(version, ignoreCase = true) }
                        selectedPbev?.let(::applyCatalog)
                    }
                }
            }
        }
    }
    private fun applyCatalog(data: VehicleData) {
        binding.brandField.setText(data.marca); binding.modelField.setText(data.modelo); binding.versionField.setText("${data.versao} â€¢ ${data.ano}")
        val values = when (binding.cycleToggle.checkedButtonId) {
            binding.roadCycle.id -> data.gasolina_estrada to data.etanol_estrada
            binding.mixedCycle.id -> ((data.gasolina_cidade + data.gasolina_estrada) / 2) to ((data.etanol_cidade + data.etanol_estrada) / 2)
            else -> data.gasolina_cidade to data.etanol_cidade
        }
        binding.gasolineInput.setText(formatConsumption(values.first)); binding.ethanolInput.setText(formatConsumption(values.second))
        if (binding.nameField.text.isNullOrBlank()) binding.nameField.setText("${data.modelo} ${data.versao}".take(30))
        updateFactor(); searchImage()
    }

    private fun updateFactor() {
        val gas = parseConsumption(binding.gasolineInput.text?.toString().orEmpty())
        val ethanol = parseConsumption(binding.ethanolInput.text?.toString().orEmpty())
        binding.factorPreview.text = if (gas != null && ethanol != null) "Fator de corte do etanol: ${String.format(Locale("pt", "BR"), "%.1f%%", ethanol / gas * 100)}" else "Informe os dois consumos para calcular o fator de corte"
    }

    private fun searchImage() {
        binding.vehicleImage.setImageResource(R.drawable.ic_directions_car)
        executor.execute {
            val brand = binding.brandField.text?.toString().orEmpty()
            val model = binding.modelField.text?.toString().orEmpty()
            val url = WikimediaImages.search(brand, model)
            val bitmap = url?.let(WikimediaImages::download)
            runOnUiThread { if (!isFinishing) { bitmap?.let(binding.vehicleImage::setImageBitmap); binding.imageUrl.tag = url } }
        }
    }

    private fun save() {
        val name = binding.nameField.text?.toString()?.trim().orEmpty()
        val gas = parseConsumption(binding.gasolineInput.text?.toString().orEmpty())
        val ethanol = parseConsumption(binding.ethanolInput.text?.toString().orEmpty())
        if (name.isBlank() || gas == null || ethanol == null) { Toast.makeText(this, "Informe um nome e consumos válidos", Toast.LENGTH_LONG).show(); return }
        val vehicle = Vehicle(existing?.id ?: UUID.randomUUID().toString(), name, gas, ethanol, null, true,
            binding.brandField.text?.toString()?.trim().orEmpty().ifBlank { existing?.brand.orEmpty() }, binding.modelField.text?.toString()?.trim().orEmpty().ifBlank { existing?.model.orEmpty() },
            binding.versionField.text?.toString()?.trim().orEmpty().ifBlank { existing?.version.orEmpty() }, (binding.imageUrl.tag as? String) ?: existing?.imageUrl, binding.categoryInput.text?.toString()?.trim().orEmpty().ifBlank { existing?.category ?: "Carro" })
        store.save(vehicle)
        finish()
    }

    override fun onDestroy() { executor.shutdownNow(); super.onDestroy() }
    companion object { const val EXTRA_ID = "vehicle_id" }
}
