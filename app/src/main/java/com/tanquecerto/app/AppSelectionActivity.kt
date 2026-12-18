package com.tanquecerto.app

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.WindowCompat
import com.tanquecerto.app.databinding.ActivityAppSelectionBinding
import com.tanquecerto.app.databinding.ItemAppSelectionBinding
import java.util.concurrent.Executors

class AppSelectionActivity : Activity() {
    private lateinit var binding: ActivityAppSelectionBinding
    private val executor = Executors.newSingleThreadExecutor()
    private var apps: List<AppItem> = emptyList()
    private val selected = linkedSetOf<String>()
    private var filter = Filter.ALL

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityAppSelectionBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemBarInsets(binding.root)

        binding.backButton.setOnClickListener { finish() }
        binding.helpButton.setOnClickListener { showHelpDialog() }

        val prefs = getSharedPreferences(FuelCalculatorAccessibilityService.PREFERENCES, MODE_PRIVATE)
        selected.addAll(prefs.getStringSet(FuelCalculatorAccessibilityService.TARGET_PACKAGES_KEY, emptySet()).orEmpty())

        binding.searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = render()
            override fun afterTextChanged(s: Editable?) = Unit
        })

        binding.filterChips.setOnCheckedStateChangeListener { _, checkedIds ->
            filter = when (checkedIds.firstOrNull()) {
                binding.chipSelected.id -> Filter.SELECTED
                binding.chipSuggested.id -> Filter.SUGGESTED
                else -> Filter.ALL
            }
            render()
        }

        updateCountsAndSummary()
        loadInstalledApps()
    }

    private fun loadInstalledApps() {
        executor.execute {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val matches: List<ResolveInfo> = if (Build.VERSION.SDK_INT >= 33) {
                packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.queryIntentActivities(intent, 0)
            }
            val loaded = matches.mapNotNull { info ->
                info.activityInfo?.packageName?.takeIf { it != packageName }?.let { pkg ->
                    AppItem(pkg, info.loadLabel(packageManager).toString(), info.loadIcon(packageManager))
                }
            }
                .distinctBy { it.packageName }
                .sortedWith(compareByDescending<AppItem> { it.suggested }.thenBy { it.label.lowercase() })

            runOnUiThread {
                if (!isFinishing) {
                    apps = loaded
                    binding.loadingIndicator.visibility = android.view.View.GONE
                    binding.appListScroll.visibility = android.view.View.VISIBLE
                    updateCountsAndSummary()
                    render()
                }
            }
        }
    }

    private fun render() {
        if (!::binding.isInitialized) return
        binding.appListContainer.removeAllViews()
        val query = binding.searchInput.text?.toString()?.trim()?.lowercase().orEmpty()

        val filtered = apps.filter { item ->
            val matchesSearch = item.label.lowercase().contains(query) || item.packageName.lowercase().contains(query)
            matchesSearch && when (filter) {
                Filter.ALL -> true
                Filter.SELECTED -> item.packageName in selected
                Filter.SUGGESTED -> item.suggested
            }
        }

        filtered.forEach { item ->
            val rowBinding = ItemAppSelectionBinding.inflate(layoutInflater, binding.appListContainer, false)
            rowBinding.appIcon.setImageDrawable(item.icon)
            rowBinding.appIcon.contentDescription = item.label
            rowBinding.appLabel.text = item.label
            rowBinding.appPackage.text = item.packageName
            rowBinding.appSwitch.setOnCheckedChangeListener(null)
            rowBinding.appSwitch.isChecked = item.packageName in selected

            val toggleListener = { checked: Boolean ->
                if (checked) selected.add(item.packageName) else selected.remove(item.packageName)
                persist()
                updateCountsAndSummary()
                if (filter == Filter.SELECTED && !checked) render()
            }
            rowBinding.appSwitch.setOnCheckedChangeListener { _, isChecked -> toggleListener(isChecked) }
            rowBinding.root.setOnClickListener { rowBinding.appSwitch.toggle() }

            binding.appListContainer.addView(rowBinding.root)
        }

        if (filtered.isEmpty()) {
            val empty = TextView(this).apply {
                text = "Nenhum aplicativo encontrado"
                setTextColor(getColor(R.color.textSecondary))
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(32), dp(16), dp(32))
            }
            binding.appListContainer.addView(empty)
        }
    }

    private fun updateCountsAndSummary() {
        val activeCount = selected.size
        binding.chipAll.text = if (apps.isEmpty()) "Todos" else "Todos (${apps.size})"
        binding.chipSelected.text = "Ativos ($activeCount)"
        val suggestedCount = apps.count { it.suggested }
        binding.chipSuggested.text = if (suggestedCount > 0) "Sugeridos ($suggestedCount)" else "Sugeridos (Postos)"

        binding.summaryText.text = if (activeCount == 0) {
            "Nenhum app selecionado • O PostoAki é detectado automaticamente"
        } else {
            val plural = if (activeCount == 1) "aplicativo monitorado" else "aplicativos monitorados"
            "$activeCount $plural • O widget aparecerá automaticamente ao abrir estes apps"
        }
    }

    private fun showHelpDialog() {
        AlertDialog.Builder(this)
            .setTitle("Como funciona o monitoramento")
            .setMessage("Ative os aplicativos de postos ou abastecimento que você usa. Sempre que abrir um deles, o widget flutuante do TanqueCerto ficará disponível para ler os preços na tela e calcular se compensa abastecer com etanol ou gasolina.")
            .setPositiveButton("Entendi", null)
            .show()
    }

    private fun persist() {
        getSharedPreferences(FuelCalculatorAccessibilityService.PREFERENCES, MODE_PRIVATE)
            .edit()
            .putStringSet(FuelCalculatorAccessibilityService.TARGET_PACKAGES_KEY, selected.toSet())
            .remove(FuelCalculatorAccessibilityService.TARGET_PACKAGE_KEY)
            .apply()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private data class AppItem(
        val packageName: String,
        val label: String,
        val icon: Drawable
    ) {
        val suggested: Boolean
            get() = packageName.startsWith(FuelCalculatorAccessibilityService.POSTOAKI_PACKAGE_PREFIX) ||
                listOf("posto", "fuel", "combust", "etanol", "gasolina", "abastece", "shell", "petrobras")
                    .any { label.contains(it, ignoreCase = true) }
    }

    private enum class Filter { ALL, SELECTED, SUGGESTED }
}
