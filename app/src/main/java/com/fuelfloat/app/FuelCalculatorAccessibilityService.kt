package com.fuelfloat.app

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import kotlin.math.abs

class FuelCalculatorAccessibilityService : AccessibilityService() {
    private lateinit var windowManager: WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var floatingButton: View? = null
    private var resultCard: View? = null
    private var resultTimeout: Runnable? = null
    private var temporarilyHidden = false
    private var targetPackages: Set<String> = emptySet()
    private var activePrices = FuelPrices()

    override fun onServiceConnected() {
        super.onServiceConnected()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        targetPackages = selectedTargetPackages()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val prefs = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        targetPackages = selectedTargetPackages()
        val packageName = event.packageName?.toString()
        when {
            packageName != null && packageName in targetPackages -> {
                Log.d(TAG, "App monitorado em primeiro plano: $packageName")
                if (!temporarilyHidden && SettingsAccess.canDrawOverlays(this)) showFloatingButton()
            }
            packageName == packageNameForSelf() -> Unit
            event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                temporarilyHidden = false
                hideFloatingButton()
            }
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        hideResultCard()
        hideFloatingButton()
        super.onDestroy()
    }

    private fun showFloatingButton() {
        if (floatingButton != null) return
        val view = LayoutInflater.from(this).inflate(R.layout.layout_floating_widget, null)
        val params = WindowManager.LayoutParams(
            dp(56), dp(56), overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.END; x = dp(12); y = dp(180) }

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragged = false
        var longPressed = false
        var longPressRunnable: Runnable? = null
        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    startX = params.x; startY = params.y; dragged = false; longPressed = false
                    longPressRunnable = Runnable {
                        longPressed = true
                        temporarilyHidden = true
                        hideFloatingButton()
                        Toast.makeText(this, "FuelFloat ocultado temporariamente", Toast.LENGTH_SHORT).show()
                    }.also { mainHandler.postDelayed(it, 650) }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt(); val dy = (event.rawY - downY).toInt()
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) {
                        dragged = true
                        longPressRunnable?.let(mainHandler::removeCallbacks)
                        params.x = (startX - dx).coerceAtLeast(0)
                        params.y = (startY + dy).coerceAtLeast(0)
                        runCatching { windowManager.updateViewLayout(view, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    longPressRunnable?.let(mainHandler::removeCallbacks)
                    if (!dragged && !longPressed) readScreenAndCalculate()
                    true
                }
                MotionEvent.ACTION_CANCEL -> { longPressRunnable?.let(mainHandler::removeCallbacks); true }
                else -> true
            }
        }
        floatingButton = view
        runCatching { windowManager.addView(view, params) }.onFailure { floatingButton = null; Log.e(TAG, "Não foi possível exibir o botão flutuante", it) }
    }

    private fun hideFloatingButton() {
        floatingButton?.let { view -> runCatching { windowManager.removeView(view) } }
        floatingButton = null
    }

    private fun readScreenAndCalculate() {
        val root = rootInActiveWindow
        if (root == null) {
            activePrices = FuelPrices()
            showResultCard("Não foi possível ler a tela. Digite os preços manualmente.")
            return
        }
        val texts = mutableListOf<String>()
        collectTexts(root, 0, texts)
        root.recycle()
        val parsed = ScreenParser.parse(texts)
        activePrices = parsed
        Log.i(TAG, "Preços identificados: etanol=${parsed.ethanol}, comum=${parsed.regular}, aditivada=${parsed.premium}")
        showResultCard(if (parsed.isEmpty()) "Não encontrei preços. Confira e edite manualmente." else null)
    }

    private fun collectTexts(node: AccessibilityNodeInfo, depth: Int, output: MutableList<String>) {
        val text = node.text?.toString()?.trim().orEmpty()
        val description = node.contentDescription?.toString()?.trim().orEmpty()
        if (text.isNotBlank()) {
            output += text
            Log.d(TAG, "${"  ".repeat(depth)}${node.className}: $text")
        }
        if (description.isNotBlank() && description != text) {
            output += description
            Log.d(TAG, "${"  ".repeat(depth)}${node.className} [contentDescription]: $description")
        }
        for (index in 0 until node.childCount) node.getChild(index)?.let { child ->
            collectTexts(child, depth + 1, output)
            child.recycle()
        }
    }

    private fun showResultCard(message: String?) {
        hideResultCard()
        val view = LayoutInflater.from(this).inflate(R.layout.layout_fuel_result, null)
        val title = view.findViewById<TextView>(R.id.resultTitle)
        val prices = view.findViewById<TextView>(R.id.capturedPrices)
        val recommendation = view.findViewById<TextView>(R.id.recommendation)
        val manualInputs = view.findViewById<LinearLayout>(R.id.manualInputs)
        val result = FuelCalculator.recommend(activePrices)

        title.text = "Comparação de combustível"
        prices.text = buildString {
            appendLine("Etanol: ${formatPrice(activePrices.ethanol)}")
            appendLine("Gasolina comum: ${formatPrice(activePrices.regular)}")
            append("Gasolina aditivada: ${formatPrice(activePrices.premium)}")
        }
        recommendation.text = message ?: result.message

        view.findViewById<Button>(R.id.manualButton).setOnClickListener {
            manualInputs.visibility = if (manualInputs.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            resultTimeout?.let(mainHandler::removeCallbacks)
        }
        view.findViewById<Button>(R.id.closeResultButton).setOnClickListener { hideResultCard() }
        view.findViewById<Button>(R.id.calculateManualButton).setOnClickListener {
            activePrices = FuelPrices(
                parseManual(view.findViewById<EditText>(R.id.ethanolInput)),
                parseManual(view.findViewById<EditText>(R.id.regularInput)),
                parseManual(view.findViewById<EditText>(R.id.premiumInput))
            )
            hideResultCard()
            showResultCard(null)
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.CENTER }
        resultCard = view
        runCatching { windowManager.addView(view, params) }.onFailure { resultCard = null; Log.e(TAG, "Não foi possível exibir o resultado", it) }
        resultTimeout = Runnable { hideResultCard() }.also { mainHandler.postDelayed(it, RESULT_TIMEOUT_MS) }
    }

    private fun hideResultCard() {
        resultTimeout?.let(mainHandler::removeCallbacks)
        resultTimeout = null
        resultCard?.let { view -> runCatching { windowManager.removeView(view) } }
        resultCard = null
    }

    private fun parseManual(input: EditText): Double? = input.text.toString().trim().replace(',', '.').toDoubleOrNull()
    private fun formatPrice(price: Double?): String = price?.let { String.format(Locale("pt", "BR"), "R$ %.2f", it) } ?: "não encontrado"
    private fun packageNameForSelf() = applicationContext.packageName
    private fun selectedTargetPackages(): Set<String> = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        .getStringSet(TARGET_PACKAGES_KEY, emptySet()).orEmpty().toSet()
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun overlayType() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE

    companion object {
        const val PREFERENCES = "fuel_float_preferences"
        const val TARGET_PACKAGE_KEY = "target_package_name"
        const val TARGET_PACKAGES_KEY = "target_package_names"
        private const val TAG = "FUEL_PARSER"
        private const val RESULT_TIMEOUT_MS = 8_000L
    }
}

data class FuelPrices(val ethanol: Double? = null, val regular: Double? = null, val premium: Double? = null) {
    fun isEmpty() = ethanol == null && regular == null && premium == null
}

data class FuelRecommendation(val fuel: String, val message: String)

object FuelCalculator {
    private const val ETHANOL_FACTOR = 0.706
    private const val PREMIUM_MAX_DIFFERENCE = 0.15

    fun recommend(prices: FuelPrices): FuelRecommendation {
        val ethanol = prices.ethanol
        val regular = prices.regular
        val premium = prices.premium
        if (ethanol == null && regular == null && premium == null) return FuelRecommendation("", "Preços indisponíveis. Edite manualmente.")
        val gasolineReference = regular ?: premium
        if (ethanol != null && gasolineReference != null && ethanol < gasolineReference * ETHANOL_FACTOR) {
            val saving = ((gasolineReference * ETHANOL_FACTOR - ethanol) / (gasolineReference * ETHANOL_FACTOR)) * 100.0
            return FuelRecommendation("ETANOL", String.format(Locale("pt", "BR"), "ETANOL compensa (%.1f%% abaixo do limite).", saving))
        }
        if (regular == null && premium != null) return FuelRecommendation("GASOLINA ADITIVADA", "Gasolina aditivada disponível: ${String.format(Locale("pt", "BR"), "R$ %.2f", premium)}")
        if (regular != null && premium == null) return FuelRecommendation("GASOLINA COMUM", "Gasolina comum disponível: ${String.format(Locale("pt", "BR"), "R$ %.2f", regular)}")
        if (regular != null && premium != null) {
            val difference = premium - regular
            return if (difference <= PREMIUM_MAX_DIFFERENCE) FuelRecommendation("GASOLINA ADITIVADA", String.format(Locale("pt", "BR"), "Gasolina aditivada compensa; diferença de R$ %.2f.", difference))
            else FuelRecommendation("GASOLINA COMUM", String.format(Locale("pt", "BR"), "Gasolina comum compensa; diferença de R$ %.2f.", difference))
        }
        if (ethanol != null) return FuelRecommendation("ETANOL", String.format(Locale("pt", "BR"), "Só encontrei etanol: R$ %.2f.", ethanol))
        return FuelRecommendation("", "Não há preços suficientes. Edite manualmente.")
    }
}

object ScreenParser {
    private val priceRegex = Regex("R\\$\\s*(\\d{1,3}(?:\\.\\d{3})*(?:[,.]\\d{2})|\\d+(?:[,.]\\d{2}))")
    private val standalonePriceRegex = Regex("(?<![\\d.,])(\\d+(?:[,.]\\d{2}))(?![\\d.,])")

    fun parse(lines: List<String>): FuelPrices {
        var ethanol: Double? = null
        var regular: Double? = null
        var premium: Double? = null
        val candidates = mutableListOf<Double>()
        var activeFuel: FuelKind? = null
        var foundFuelLabel = false
        lines.forEach { line ->
            val normalized = line.lowercase(Locale.ROOT)
            activeFuel = when {
                "etanol" in normalized || "alcool" in normalized || "álcool" in normalized -> FuelKind.ETHANOL
                "aditiv" in normalized || "premium" in normalized -> FuelKind.PREMIUM
                "diesel" in normalized -> null
                "comum" in normalized || "regular" in normalized -> FuelKind.REGULAR
                else -> activeFuel
            }
            if (activeFuel != null && ("etanol" in normalized || "alcool" in normalized || "álcool" in normalized || "aditiv" in normalized || "premium" in normalized || "comum" in normalized || "regular" in normalized)) {
                foundFuelLabel = true
            }

            val value = priceRegex.find(line)?.groupValues?.getOrNull(1)?.let(::toPrice)
                ?: standalonePriceRegex.find(line)?.groupValues?.getOrNull(1)?.let(::toPrice)
            if (value != null) {
                candidates += value
                when (activeFuel) {
                    FuelKind.ETHANOL -> ethanol = value
                    FuelKind.REGULAR -> regular = value
                    FuelKind.PREMIUM -> premium = value
                    null -> Unit
                }
            }
        }
        if (!foundFuelLabel) {
            val distinct = candidates.distinct()
            if (distinct.isNotEmpty()) ethanol = distinct.getOrNull(0)
            if (distinct.size > 1) regular = distinct[1]
            if (distinct.size > 2) premium = distinct[2]
        }
        return FuelPrices(ethanol, regular, premium)
    }

    private fun toPrice(raw: String): Double? = if (',' in raw) {
        raw.replace(".", "").replace(',', '.').toDoubleOrNull()
    } else {
        raw.toDoubleOrNull()
    }

    private enum class FuelKind { ETHANOL, REGULAR, PREMIUM }
}

private object SettingsAccess {
    fun canDrawOverlays(context: Context) = android.provider.Settings.canDrawOverlays(context)
}
