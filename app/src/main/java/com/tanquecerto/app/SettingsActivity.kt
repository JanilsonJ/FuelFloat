package com.tanquecerto.app

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.WindowCompat
import com.google.android.material.materialswitch.MaterialSwitch
import com.tanquecerto.app.databinding.ActivitySettingsBinding
import java.util.Locale

class SettingsActivity : Activity() {
    private lateinit var binding: ActivitySettingsBinding
    private lateinit var store: SettingsStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        store = SettingsStore(this)
        applyInsets()

        binding.backButton.setOnClickListener { finish() }
        binding.accessibilityRow.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        binding.overlayRow.setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        binding.toleranceRow.setOnClickListener { editTolerance() }
        binding.tankCapacityRow.setOnClickListener { editTankCapacity() }
        binding.positionRow.setOnClickListener { choosePosition() }
        binding.autoCollapseSwitch.isChecked = store.autoCollapse
        binding.autoCollapseSwitch.setOnCheckedChangeListener { _, checked -> store.autoCollapse = checked }
        binding.diagnosticsSwitch.isChecked = store.detailedLogging
        binding.diagnosticsSwitch.setOnCheckedChangeListener { _, checked -> store.detailedLogging = checked }
        binding.appVersion.text = "TanqueCerto • versão ${packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0"}"
        renderValues()
    }

    override fun onResume() {
        super.onResume()
        if (::binding.isInitialized) updatePermissionBadges()
    }

    private fun applyInsets() {
        val root = binding.root
        val initialLeft = root.paddingLeft
        val initialRight = root.paddingRight
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            view.setPadding(initialLeft + bars.left, bars.top, initialRight + bars.right, bars.bottom)
            insets
        }
        androidx.core.view.ViewCompat.requestApplyInsets(root)
    }

    private fun updatePermissionBadges() {
        val manager = getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager
        val target = ComponentName(this, FuelCalculatorAccessibilityService::class.java)
        val accessibilityEnabled = manager.getEnabledAccessibilityServiceList(-1).any {
            it.resolveInfo.serviceInfo.let { info -> ComponentName(info.packageName, info.name) == target }
        }
        renderBadge(binding.accessibilityBadge, accessibilityEnabled)
        renderBadge(binding.overlayBadge, Settings.canDrawOverlays(this))
    }

    private fun renderBadge(badge: TextView, active: Boolean) {
        badge.text = if (active) "Ativo" else "Inativo"
        badge.setTextColor(getColor(if (active) R.color.primary else R.color.error))
        badge.setBackgroundResource(if (active) R.drawable.bg_status_pill_active else R.drawable.bg_status_pill_warning)
    }

    private fun renderValues() {
        binding.toleranceValue.text = String.format(Locale("pt", "BR"), "+ R$ %.2f/L", store.premiumGasolineTolerance)
        binding.tankCapacityValue.text = "${store.defaultTankCapacity} Litros"
        binding.positionValue.text = if (store.initialPosition == InitialWidgetPosition.RIGHT) "Lateral Direita" else "Lateral Esquerda"
    }

    private fun editTolerance() {
        val input = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(String.format(Locale.US, "%.2f", store.premiumGasolineTolerance))
            setSelection(text.length)
            hint = "0,15"
        }
        AlertDialog.Builder(this)
            .setTitle("Tolerância da aditivada (R$/L)")
            .setView(input)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Salvar") { _, _ ->
                val parsed = input.text.toString().trim().replace(',', '.').toDoubleOrNull()
                if (parsed != null && parsed in 0.0..5.0) {
                    store.premiumGasolineTolerance = parsed
                    renderValues()
                } else {
                    android.widget.Toast.makeText(this, "Informe um valor entre 0 e 5 R$/L.", android.widget.Toast.LENGTH_SHORT).show()
                }
            }.show()
    }

    private fun editTankCapacity() {
        val input = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(store.defaultTankCapacity.toString())
            setSelection(text.length)
            hint = "50"
        }
        AlertDialog.Builder(this)
            .setTitle("Capacidade do tanque (litros)")
            .setView(input)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Salvar") { _, _ ->
                val parsed = input.text.toString().toIntOrNull()
                if (parsed != null && parsed in 5..250) {
                    store.defaultTankCapacity = parsed
                    renderValues()
                } else {
                    android.widget.Toast.makeText(this, "Informe uma capacidade entre 5 e 250 litros.", android.widget.Toast.LENGTH_SHORT).show()
                }
            }.show()
    }

    private fun choosePosition() {
        val options = arrayOf("Lateral Direita", "Lateral Esquerda")
        val selected = if (store.initialPosition == InitialWidgetPosition.RIGHT) 0 else 1
        AlertDialog.Builder(this)
            .setTitle("Posição inicial do widget")
            .setSingleChoiceItems(options, selected) { dialog, which ->
                store.initialPosition = if (which == 0) InitialWidgetPosition.RIGHT else InitialWidgetPosition.LEFT
                renderValues()
                dialog.dismiss()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}
