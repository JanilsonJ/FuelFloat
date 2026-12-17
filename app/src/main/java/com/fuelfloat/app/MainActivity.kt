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
        val selected = preferences.getStringSet(FuelCalculatorAccessibilityService.TARGET_PACKAGES_KEY, emptySet()).orEmpty()
        if (selected.isNotEmpty()) return

        val legacyPackage = preferences.getString(FuelCalculatorAccessibilityService.TARGET_PACKAGE_KEY, null)
        val etanois = queryLaunchableApps().firstOrNull { app ->
            app.packageName == legacyPackage ||
                app.packageName.contains("postoaki", ignoreCase = true) ||
                app.label.contains("etan", ignoreCase = true)
        } ?: return

        preferences.edit()
            .putStringSet(FuelCalculatorAccessibilityService.TARGET_PACKAGES_KEY, setOf(etanois.packageName))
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
}
