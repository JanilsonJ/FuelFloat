package com.tanquecerto.app

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.WindowCompat
import com.tanquecerto.app.databinding.ActivityMainBinding
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private lateinit var binding: ActivityMainBinding
    private val images = Executors.newSingleThreadExecutor()
    private val store by lazy { VehicleStore(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, true)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.overlayButton.setOnClickListener { if (!Settings.canDrawOverlays(this)) startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
        binding.accessibilityButton.setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        binding.selectAppsButton.setOnClickListener { startActivity(Intent(this, AppSelectionActivity::class.java)) }
        binding.manageCarsButton.setOnClickListener { openForm(null) }
        binding.firstVehicleButton.setOnClickListener { openForm(null) }
    }

    override fun onResume() { super.onResume(); updateStatuses(); renderGarage(); updateSelectedApps() }
    override fun onDestroy() { images.shutdownNow(); super.onDestroy() }

    private fun renderGarage() {
        val cars = store.getVehicles()
        val active = store.getSelectedVehicle()
        binding.garageList.removeAllViews()
        binding.firstVehicleButton.visibility = if (cars.isEmpty()) View.VISIBLE else View.GONE
        if (active == null) {
            binding.vehicleTitle.text = "Sua garagem começa aqui"
            binding.vehicleSubtitle.text = "Cadastre um veículo para comparar combustíveis"
            binding.cutoffBadge.text = "Corte etanol —"
            binding.inmetroReference.text = ""
            binding.vehicleImage.setImageResource(R.drawable.ic_directions_car)
        } else {
            binding.vehicleTitle.text = active.name
            binding.vehicleSubtitle.text = listOf(active.brand, active.model, active.version).filter(String::isNotBlank).distinct().joinToString(" • ").ifBlank { active.consumptionLabel() }
            val cutoff = if (active.gasolineKmPerLiter != null && active.ethanolKmPerLiter != null) active.ethanolKmPerLiter / active.gasolineKmPerLiter * 100 else null
            binding.cutoffBadge.text = cutoff?.let { "Corte etanol: ${String.format(Locale("pt", "BR"), "%.1f%%", it)}" } ?: "Corte etanol não informado"
            binding.inmetroReference.text = active.consumptionLabel()
            loadVehicleImage(active)
        }
        cars.forEach { car ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(8), dp(8), dp(8)); background = getDrawable(R.drawable.floating_button_background) }
            val label = TextView(this).apply { text = (if (car.id == active?.id) "✓  " else "") + car.name + "\n" + car.consumptionLabel(); setTextColor(getColor(R.color.textPrimary)); textSize = 14f; setPadding(0, dp(4), 0, dp(4)); layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
            val edit = TextView(this).apply { text = "Editar"; setTextColor(getColor(R.color.primary)); setPadding(dp(10), dp(12), dp(10), dp(12)); setOnClickListener { openForm(car) } }
            val more = TextView(this).apply { text = "⋮"; textSize = 22f; setTextColor(getColor(R.color.textSecondary)); setPadding(dp(10), dp(8), dp(10), dp(8)); setOnClickListener { androidx.appcompat.app.AlertDialog.Builder(this@MainActivity).setItems(arrayOf("Tornar ativo", "Editar", "Excluir")) { _, which -> when (which) { 0 -> { store.select(car); renderGarage() }; 1 -> openForm(car); 2 -> { store.deleteVehicle(car.id); renderGarage() } } }.show() } }
            label.setOnClickListener { store.select(car); renderGarage() }
            row.addView(label); row.addView(edit); row.addView(more)
            val params = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
            binding.garageList.addView(row, params)
        }
    }

    private fun loadVehicleImage(car: Vehicle) {
        binding.vehicleImage.setImageResource(R.drawable.ic_directions_car)
        images.execute {
            val imageUrl = car.imageUrl ?: WikimediaImages.search(car.brand.ifBlank { car.name }, car.model)
            val bitmap = imageUrl?.let(WikimediaImages::download)
            runOnUiThread {
                if (store.getSelectedVehicle()?.id == car.id) {
                    if (bitmap != null) binding.vehicleImage.setImageBitmap(bitmap)
                    if (car.imageUrl == null && imageUrl != null) store.save(car.copy(imageUrl = imageUrl))
                }
            }
        }
    }

    private fun openForm(car: Vehicle?) { startActivity(Intent(this, VehicleFormActivity::class.java).apply { car?.let { putExtra(VehicleFormActivity.EXTRA_ID, it.id) } }) }
    private fun updateSelectedApps() {
        val selected = getSharedPreferences(FuelCalculatorAccessibilityService.PREFERENCES, MODE_PRIVATE).getStringSet(FuelCalculatorAccessibilityService.TARGET_PACKAGES_KEY, emptySet()).orEmpty()
        binding.selectedAppsStatus.text = selected.joinToString().ifBlank { "Nenhum app selecionado • PostoAki é detectado automaticamente" }
    }
    private fun updateStatuses() {
        val overlay = Settings.canDrawOverlays(this)
        binding.overlayButton.text = if (overlay) "Sobreposição ativa" else "Ativar sobreposição"
        val manager = getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager
        val enabled = manager.getEnabledAccessibilityServiceList(-1).any { it.resolveInfo.serviceInfo.let { info -> ComponentName(info.packageName, info.name) == ComponentName(this, FuelCalculatorAccessibilityService::class.java) } }
        binding.accessibilityButton.text = if (enabled) "Acessibilidade ativa" else "Ativar acessibilidade"
        binding.serviceStatus.text = if (overlay && enabled) "Ativo" else "Permissões"
        binding.serviceStatus.setOnClickListener { if (!overlay) binding.overlayButton.performClick() else if (!enabled) binding.accessibilityButton.performClick() }
    }
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
}

object WikimediaImages {
    fun search(brand: String, model: String): String? = runCatching {
        val query = listOf(brand, model).filter(String::isNotBlank).joinToString(" ").trim()
        val encoded = java.net.URLEncoder.encode(query, "UTF-8")
        val url = URL("https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrsearch=filetype%3Abitmap%20$encoded&gsrnamespace=6&gsrlimit=1&prop=imageinfo&iiprop=url&iiurlwidth=900&format=json")
        val connection = (url.openConnection() as HttpURLConnection).apply { connectTimeout = 7000; readTimeout = 7000; setRequestProperty("User-Agent", "TanqueCertoAndroidApp/1.0 (https://github.com)") }
        connection.inputStream.bufferedReader().use { reader ->
            val root = org.json.JSONObject(reader.readText()).optJSONObject("query")?.optJSONObject("pages") ?: return null
            val page = root.keys().asSequence().mapNotNull(root::optJSONObject).firstOrNull() ?: return null
            page.optJSONArray("imageinfo")?.optJSONObject(0)?.optString("thumburl")?.takeIf(String::isNotBlank)
        }
    }.getOrNull()

    fun download(url: String): android.graphics.Bitmap? = runCatching {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 7000; readTimeout = 7000; setRequestProperty("User-Agent", "TanqueCertoAndroidApp/1.0 (https://github.com)") }
        connection.inputStream.use(android.graphics.BitmapFactory::decodeStream)
    }.getOrNull()
}
