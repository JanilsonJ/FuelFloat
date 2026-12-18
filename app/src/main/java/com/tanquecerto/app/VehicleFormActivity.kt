package com.tanquecerto.app

import android.app.Activity
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.Toast
import androidx.core.view.WindowCompat
import com.tanquecerto.app.databinding.ActivityVehicleFormBinding
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import java.io.File
import java.io.FileOutputStream

class VehicleFormActivity : Activity() {
    private lateinit var binding: ActivityVehicleFormBinding
    private lateinit var repository: InmetroRepository
    private val store by lazy { VehicleStore(this) }
    private val executor = Executors.newSingleThreadExecutor()
    private var existing: Vehicle? = null
    private var selectedPbev: VehicleData? = null
    private var currentImageUrl: String? = null
    private var currentLocalImagePath: String? = null
    private var imageSelectionVersion = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityVehicleFormBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBarInsets(binding.root)
        repository = InmetroRepository(this)
        setupCategoryDropdown()

        existing = intent.getStringExtra(EXTRA_ID)?.let { id ->
            store.getVehicles().firstOrNull { it.id == id }
        }
        if (existing != null) {
            binding.formTitle.text = "Editar Veículo"
            populate(existing!!)
            binding.modeToggle.check(binding.manualMode.id)
            updateModeVisibility(isCatalog = false)
        } else {
            binding.formTitle.text = "Novo Veículo"
            updateModeVisibility(isCatalog = true)
        }

        binding.modeToggle.addOnButtonCheckedListener { _, checkedId, checked ->
            if (checked) updateModeVisibility(isCatalog = checkedId == binding.catalogMode.id)
        }
        setupCatalog()
        binding.cycleToggle.addOnButtonCheckedListener { _, _, checked ->
            if (checked) selectedPbev?.let(::applyCatalog)
        }

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = updateFactor()
            override fun afterTextChanged(s: Editable?) = Unit
        }
        binding.gasolineInput.addTextChangedListener(watcher)
        binding.ethanolInput.addTextChangedListener(watcher)
        binding.saveVehicleButton.setOnClickListener { save() }
        binding.backButton.setOnClickListener { finish() }
        binding.resetButton.setOnClickListener { resetForm() }
        binding.searchImageButton.setOnClickListener { chooseImage() }
        binding.defaultImageButton.setOnClickListener { useDefaultImage() }
        updateFactor()
    }

    private fun updateModeVisibility(isCatalog: Boolean) {
        binding.catalogPanel.visibility = if (isCatalog) View.VISIBLE else View.GONE
        binding.manualFieldsPanel.visibility = if (isCatalog) View.GONE else View.VISIBLE
    }

    private fun setupCategoryDropdown() {
        val categories = listOf("Carro", "Hatch", "Sedan", "SUV", "Picape", "Utilitário")
        binding.categoryInput.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, categories))
        binding.categoryInput.setOnClickListener { binding.categoryInput.showDropDown() }
    }

    private fun populate(car: Vehicle) {
        binding.brandField.setText(car.brand)
        binding.modelField.setText(car.model)
        binding.nameField.setText(car.name)
        binding.versionField.setText(car.version)
        binding.gasolineInput.setText(car.gasolineKmPerLiter?.let(::formatConsumption).orEmpty())
        binding.ethanolInput.setText(car.ethanolKmPerLiter?.let(::formatConsumption).orEmpty())
        binding.categoryInput.setText(car.category, false)
        currentImageUrl = car.imageUrl
        currentLocalImagePath = car.localImagePath
        updatePhotoLabel()
        displayVehicleImage(car)
    }

    private fun resetForm() {
        selectedPbev = null
        currentImageUrl = null
        currentLocalImagePath = null
        imageSelectionVersion++
        binding.catalogBrand.setText("", false)
        binding.catalogModel.setText("", false)
        binding.catalogYear.setText("", false)
        binding.catalogVersion.setText("", false)
        binding.catalogModel.isEnabled = false
        binding.catalogYear.isEnabled = false
        binding.catalogVersion.isEnabled = false
        binding.brandField.setText("")
        binding.modelField.setText("")
        binding.nameField.setText("")
        binding.versionField.setText("")
        binding.gasolineInput.setText("")
        binding.ethanolInput.setText("")
        binding.vehicleImage.setImageResource(R.drawable.ic_directions_car)
        binding.photoModelLabel.text = "Imagem padrão"
        updateFactor()
    }

    private fun setupCatalog() {
        fun prepare(view: AutoCompleteTextView) {
            view.inputType = android.text.InputType.TYPE_NULL
            view.isFocusable = false
            view.isClickable = true
            view.setOnClickListener { (it as AutoCompleteTextView).showDropDown() }
        }
        fun fill(view: AutoCompleteTextView, options: List<String>, selected: (String) -> Unit) {
            view.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, options))
            view.isEnabled = options.isNotEmpty()
            view.setOnItemClickListener { _, _, position, _ -> options.getOrNull(position)?.let(selected) }
        }
        listOf(binding.catalogBrand, binding.catalogModel, binding.catalogYear, binding.catalogVersion).forEach(::prepare)
        binding.catalogModel.isEnabled = false
        binding.catalogYear.isEnabled = false
        binding.catalogVersion.isEnabled = false

        fill(binding.catalogBrand, repository.marcas()) { brand ->
            binding.catalogModel.setText("", false)
            binding.catalogYear.setText("", false)
            binding.catalogVersion.setText("", false)
            selectedPbev = null
            binding.catalogYear.isEnabled = false
            binding.catalogVersion.isEnabled = false
            fill(binding.catalogModel, repository.modelos(brand)) { model ->
                binding.catalogYear.setText("", false)
                binding.catalogVersion.setText("", false)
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
        binding.brandField.setText(data.marca)
        binding.modelField.setText(data.modelo)
        binding.versionField.setText("${data.versao} • ${data.ano}")
        val values = when (binding.cycleToggle.checkedButtonId) {
            binding.roadCycle.id -> data.gasolina_estrada to data.etanol_estrada
            binding.mixedCycle.id -> ((data.gasolina_cidade + data.gasolina_estrada) / 2) to ((data.etanol_cidade + data.etanol_estrada) / 2)
            else -> data.gasolina_cidade to data.etanol_cidade
        }
        binding.gasolineInput.setText(formatConsumption(values.first))
        binding.ethanolInput.setText(formatConsumption(values.second))
        binding.nameField.setText("${data.modelo} ${data.versao}".take(30))
        if (currentLocalImagePath == null && currentImageUrl == null) updatePhotoLabel()
        updateFactor()
        searchImage()
    }

    private fun updatePhotoLabel() {
        val label = listOf(
            binding.brandField.text?.toString()?.trim().orEmpty(),
            binding.modelField.text?.toString()?.trim().orEmpty()
        ).filter(String::isNotBlank).joinToString(" ")
        binding.photoModelLabel.text = label.ifBlank { "Imagem padrão" }
    }

    private fun updateFactor() {
        val gas = parseConsumption(binding.gasolineInput.text?.toString().orEmpty())
        val ethanol = parseConsumption(binding.ethanolInput.text?.toString().orEmpty())
        if (gas != null && ethanol != null && gas > 0) {
            val ratio = ethanol / gas
            val pct = String.format(Locale("pt", "BR"), "%.1f%%", ratio * 100)
            val priceRef = String.format(Locale("pt", "BR"), "R$ %.3f", ratio)
            binding.factorPreview.text = "Fator de corte calculado: $pct • Etanol compensa até $priceRef por R$ 1,00 de gasolina"
            binding.factorPreview.setTextColor(getColor(R.color.primary))
        } else {
            binding.factorPreview.text = "Informe os dois consumos para calcular o fator de corte"
            binding.factorPreview.setTextColor(getColor(R.color.textSecondary))
        }
    }

    private fun searchImage() {
        chooseImage()
    }

    private fun chooseImage() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
        }, REQUEST_IMAGE)
    }

    @Deprecated("Uses the platform document picker for broad Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_IMAGE && resultCode == RESULT_OK) data?.data?.let(::saveSelectedImage)
    }

    private fun saveSelectedImage(uri: Uri) {
        val version = ++imageSelectionVersion
        binding.photoModelLabel.text = "Salvando imagem…"
        executor.execute {
            val saved = runCatching {
                val directory = File(filesDir, "vehicle_images").apply { mkdirs() }
                val destination = File(directory, "${UUID.randomUUID()}.jpg")
                contentResolver.openInputStream(uri).use { input ->
                    requireNotNull(input) { "Não foi possível abrir a imagem" }
                    BitmapFactory.decodeStream(input)
                }?.let { bitmap ->
                    FileOutputStream(destination).use { output -> bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, output) }
                    bitmap.recycle()
                    destination.absolutePath
                }
            }.getOrNull()
            runOnUiThread {
                if (isFinishing || version != imageSelectionVersion) return@runOnUiThread
                if (saved != null) {
                    currentLocalImagePath = saved
                    currentImageUrl = null
                    binding.vehicleImage.setImageURI(Uri.fromFile(File(saved)))
                    binding.photoModelLabel.text = "Imagem do dispositivo"
                } else {
                    binding.photoModelLabel.text = "Não foi possível carregar a imagem"
                    Toast.makeText(this, "Não foi possível salvar essa imagem", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun useDefaultImage() {
        imageSelectionVersion++
        currentLocalImagePath = null
        currentImageUrl = null
        binding.vehicleImage.setImageResource(R.drawable.ic_directions_car)
        binding.photoModelLabel.text = "Imagem padrão"
    }

    private fun displayVehicleImage(car: Vehicle) {
        val path = car.localImagePath
        if (path != null) {
            val bitmap = BitmapFactory.decodeFile(path)
            if (bitmap != null) {
                binding.vehicleImage.setImageBitmap(bitmap)
                binding.photoModelLabel.text = "Imagem do dispositivo"
                return
            }
        }
        binding.vehicleImage.setImageResource(R.drawable.ic_directions_car)
        if (car.imageUrl != null) {
            val version = ++imageSelectionVersion
            executor.execute {
                val bitmap = WikimediaImages.download(car.imageUrl)
                runOnUiThread {
                    if (!isFinishing && version == imageSelectionVersion && bitmap != null) {
                        binding.vehicleImage.setImageBitmap(bitmap)
                        binding.photoModelLabel.text = "Imagem de exemplo"
                    }
                }
            }
        } else {
            binding.photoModelLabel.text = "Imagem padrão"
        }
    }

    private fun save() {
        val name = binding.nameField.text?.toString()?.trim().orEmpty()
        val gas = parseConsumption(binding.gasolineInput.text?.toString().orEmpty())
        val ethanol = parseConsumption(binding.ethanolInput.text?.toString().orEmpty())
        if (name.isBlank() || gas == null || ethanol == null) {
            Toast.makeText(this, "Informe um nome e consumos válidos", Toast.LENGTH_LONG).show()
            return
        }
        val vehicle = Vehicle(
            id = existing?.id ?: UUID.randomUUID().toString(),
            name = name,
            gasolineKmPerLiter = gas,
            ethanolKmPerLiter = ethanol,
            dieselKmPerLiter = null,
            acceptsEthanol = true,
            brand = binding.brandField.text?.toString()?.trim().orEmpty().ifBlank { existing?.brand.orEmpty() },
            model = binding.modelField.text?.toString()?.trim().orEmpty().ifBlank { existing?.model.orEmpty() },
            version = binding.versionField.text?.toString()?.trim().orEmpty().ifBlank { existing?.version.orEmpty() },
            imageUrl = currentImageUrl ?: existing?.imageUrl,
            category = binding.categoryInput.text?.toString()?.trim().orEmpty().ifBlank { existing?.category ?: "Carro" },
            localImagePath = currentLocalImagePath
        )
        store.save(vehicle)
        finish()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_ID = "vehicle_id"
        private const val REQUEST_IMAGE = 1001
    }
}
