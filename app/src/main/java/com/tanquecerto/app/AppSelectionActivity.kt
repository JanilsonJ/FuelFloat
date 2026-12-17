package com.tanquecerto.app

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.WindowCompat
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.switchmaterial.SwitchMaterial
import java.util.concurrent.Executors

class AppSelectionActivity : Activity() {
    private lateinit var root: LinearLayout
    private lateinit var list: LinearLayout
    private lateinit var search: EditText
    private lateinit var filters: ChipGroup
    private val executor = Executors.newSingleThreadExecutor()
    private var apps: List<AppItem> = emptyList()
    private val selected = linkedSetOf<String>()
    private var filter = Filter.ALL

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, true)
        val pad = dp(18)
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad); setBackgroundColor(getColor(R.color.background)) }
        setContentView(root)
        val header = TextView(this).apply { text = "‹  Gerenciar Apps"; textSize = 22f; setTextColor(getColor(R.color.textPrimary)); setPadding(0, 0, 0, dp(12)); setOnClickListener { finish() } }
        root.addView(header)
        search = EditText(this).apply { hint = "Buscar por nome ou pacote"; setSingleLine(true) }
        root.addView(search)
        filters = ChipGroup(this).apply { isSingleSelection = true; isSelectionRequired = true; chipSpacingHorizontal = dp(6) }
        listOf("Todos" to Filter.ALL, "Selecionados" to Filter.SELECTED, "Sugeridos (Postos)" to Filter.SUGGESTED).forEach { (label, value) ->
            val chip = Chip(this).apply { text = label; isCheckable = true; tag = value; isChecked = value == Filter.ALL }
            filters.addView(chip)
        }
        root.addView(filters)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(android.widget.ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
        val prefs = getSharedPreferences(FuelCalculatorAccessibilityService.PREFERENCES, MODE_PRIVATE)
        selected.addAll(prefs.getStringSet(FuelCalculatorAccessibilityService.TARGET_PACKAGES_KEY, emptySet()).orEmpty())
        search.addTextChangedListener(simpleWatcher { render() })
        filters.setOnCheckedStateChangeListener { group, ids -> filter = group.findViewById<Chip>(ids.firstOrNull() ?: 0)?.tag as? Filter ?: Filter.ALL; render() }
        executor.execute {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val matches: List<ResolveInfo> = if (Build.VERSION.SDK_INT >= 33) packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0)) else {
                @Suppress("DEPRECATION") packageManager.queryIntentActivities(intent, 0)
            }
            val loaded = matches.mapNotNull { info -> info.activityInfo?.packageName?.takeIf { it != packageName }?.let { AppItem(it, info.loadLabel(packageManager).toString(), info.loadIcon(packageManager)) } }
                .distinctBy { it.packageName }.sortedWith(compareByDescending<AppItem> { it.suggested }.thenBy { it.label.lowercase() })
            runOnUiThread { apps = loaded; render() }
        }
    }

    private fun render() {
        if (!::list.isInitialized) return
        list.removeAllViews()
        val q = search.text.toString().trim().lowercase()
        apps.filter { item ->
            val matchesSearch = item.label.lowercase().contains(q) || item.packageName.lowercase().contains(q)
            matchesSearch && when (filter) { Filter.ALL -> true; Filter.SELECTED -> item.packageName in selected; Filter.SUGGESTED -> item.suggested }
        }.forEach { item ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(10), dp(4), dp(10)) }
            row.addView(ImageView(this).apply { setImageDrawable(item.icon); contentDescription = item.label; scaleType = ImageView.ScaleType.FIT_CENTER }, LinearLayout.LayoutParams(dp(42), dp(42)))
            val labels = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(4), 0) }
            labels.addView(TextView(this).apply { text = item.label; textSize = 15f; setTextColor(getColor(R.color.textPrimary)) })
            labels.addView(TextView(this).apply { text = item.packageName; textSize = 11f; setTextColor(getColor(R.color.textSecondary)) })
            row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(SwitchMaterial(this).apply { isChecked = item.packageName in selected; setOnCheckedChangeListener { _, checked -> if (checked) selected.add(item.packageName) else selected.remove(item.packageName); persist() } })
            list.addView(row)
        }
        if (list.childCount == 0) list.addView(TextView(this).apply { text = "Nenhum aplicativo encontrado"; setTextColor(getColor(R.color.textSecondary)); setPadding(dp(12), dp(20), dp(12), dp(20)) })
    }

    private fun persist() = getSharedPreferences(FuelCalculatorAccessibilityService.PREFERENCES, MODE_PRIVATE).edit()
        .putStringSet(FuelCalculatorAccessibilityService.TARGET_PACKAGES_KEY, selected.toSet()).remove(FuelCalculatorAccessibilityService.TARGET_PACKAGE_KEY).apply()
    private fun simpleWatcher(onChange: () -> Unit) = object : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = onChange()
        override fun afterTextChanged(s: android.text.Editable?) = Unit
    }
    override fun onDestroy() { executor.shutdownNow(); super.onDestroy() }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private data class AppItem(val packageName: String, val label: String, val icon: android.graphics.drawable.Drawable) { val suggested get() = packageName.startsWith(FuelCalculatorAccessibilityService.POSTOAKI_PACKAGE_PREFIX) || listOf("posto", "fuel", "combust", "etanol", "gasolina").any { label.contains(it, true) } }
    private enum class Filter { ALL, SELECTED, SUGGESTED }
}
