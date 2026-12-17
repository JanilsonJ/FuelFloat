package com.tanquecerto.app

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
import android.view.ContextThemeWrapper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.*
import java.util.Locale
import kotlin.math.abs

class FuelCalculatorAccessibilityService : AccessibilityService() {
    private lateinit var windowManager: WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private var floatingButton: View? = null
    private var resultCard: View? = null
    private var resultTimeout: Runnable? = null
    private var temporarilyHidden = false
    private var targetPackages: Set<String> = emptySet()
    private var activePrices = FuelPrices()
    private var vehicles: List<Vehicle> = emptyList()
    private var selectedVehicle: Vehicle? = null
    private var ethanolInput: EditText? = null
    private var regularInput: EditText? = null
    private var premiumInput: EditText? = null
    private var resultParams: WindowManager.LayoutParams? = null
    private var activeTargetPackage: String? = null

    override fun onServiceConnected() { super.onServiceConnected(); windowManager = getSystemService(WINDOW_SERVICE) as WindowManager; targetPackages = selectedTargetPackages() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        targetPackages = selectedTargetPackages()
        val pkg = event.packageName?.toString()
        if (pkg == packageName) return
        val inputMethods = (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
            .enabledInputMethodList.map { it.packageName }.toSet()
        if (pkg != null && pkg in inputMethods) return
        val isTarget = pkg?.startsWith(POSTOAKI_PACKAGE_PREFIX) == true || pkg != null && pkg in targetPackages
        if (isTarget) {
            activeTargetPackage = pkg
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) temporarilyHidden = false
            if (!temporarilyHidden && android.provider.Settings.canDrawOverlays(this)) showFloatingButton()
        } else if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            temporarilyHidden = false
            activeTargetPackage = null
            hideResultCard()
            hideFloatingButton()
        }
    }
    override fun onInterrupt() = Unit
    override fun onDestroy() { handler.removeCallbacksAndMessages(null); hideResultCard(); hideFloatingButton(); super.onDestroy() }

    private fun showFloatingButton() {
        if (floatingButton != null) return
        val view = LayoutInflater.from(this).inflate(R.layout.layout_floating_widget, null)
        val params = WindowManager.LayoutParams(dp(52), dp(52), overlayType(), WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.BOTTOM or Gravity.END; x = dp(16); y = dp(92) }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var dragged = false; var longPressed = false; var longPress: Runnable? = null
        view.setOnTouchListener { _, event -> when (event.action) {
            MotionEvent.ACTION_DOWN -> { downX=event.rawX; downY=event.rawY; startX=params.x; startY=params.y; dragged=false; longPressed=false; longPress=Runnable { longPressed=true; temporarilyHidden=true; hideFloatingButton(); handler.postDelayed({ temporarilyHidden=false; if(activeTargetPackage!=null && android.provider.Settings.canDrawOverlays(this)) showFloatingButton() },2000) }.also { handler.postDelayed(it,650) }; true }
            MotionEvent.ACTION_MOVE -> { val dx=(event.rawX-downX).toInt(); val dy=(event.rawY-downY).toInt(); if(abs(dx)>dp(6)||abs(dy)>dp(6)){dragged=true;longPress?.let(handler::removeCallbacks);params.x=(startX-dx).coerceAtLeast(0);params.y=(startY+dy).coerceAtLeast(0);runCatching{windowManager.updateViewLayout(view,params)}};true }
            MotionEvent.ACTION_UP -> { longPress?.let(handler::removeCallbacks); if(!dragged&&!longPressed) readScreenAndCalculate(); true }
            MotionEvent.ACTION_CANCEL -> {longPress?.let(handler::removeCallbacks);true}; else -> true
        } }
        floatingButton=view; runCatching { windowManager.addView(view,params) }.onFailure { floatingButton=null; Log.e(TAG,"Falha ao exibir widget",it) }
    }
    private fun hideFloatingButton(){floatingButton?.let{runCatching{windowManager.removeView(it)}};floatingButton=null}
    private fun readScreenAndCalculate() {
        try {
            val root = rootInActiveWindow
            if (root == null) {
                showResultCard("Não foi possível ler esta tela. Insira os preços manualmente.")
                return
            }
            val texts = mutableListOf<String>()
            try { collectTexts(root, texts) } finally { root.recycle() }
            activePrices = ScreenParser.parse(texts)
            Log.i(TAG, "Preços identificados: ${activePrices.allOptions()}")
            showResultCard(if (activePrices.isEmpty()) "Não encontrei preços legíveis. Confira e insira manualmente." else null)
        } catch (error: Exception) {
            Log.e(TAG, "Falha ao ler preços da tela", error)
            showResultCard("A leitura falhou. Você ainda pode informar os preços manualmente.")
        }
    }    private fun collectTexts(node:AccessibilityNodeInfo,out:MutableList<String>){
        val text=node.text?.toString()?.trim().orEmpty();val description=node.contentDescription?.toString()?.trim().orEmpty()
        if(text.isNotBlank())out+=text;if(description.isNotBlank())out+=description
        for(i in 0 until node.childCount) node.getChild(i)?.let{collectTexts(it,out);it.recycle()}
    }

    private fun showResultCard(message:String?){
        hideResultCard()
        // The accessibility service has no Activity theme attached. Material views in an
        // application overlay must be inflated with the app's Material theme explicitly.
        val themedContext = ContextThemeWrapper(this, R.style.Theme_TanqueCerto)
        val view=LayoutInflater.from(themedContext).inflate(R.layout.layout_fuel_result,null)
        val prices=view.findViewById<TextView>(R.id.capturedPrices);val recommendation=view.findViewById<TextView>(R.id.recommendation);val detail=view.findViewById<TextView>(R.id.resultDetail)
        view.findViewById<ImageButton>(R.id.closeResultButton).setOnClickListener { hideResultCard() }
        val store=VehicleStore(this);vehicles=store.getVehicles();selectedVehicle=store.getSelectedVehicle()
        render(prices,recommendation,detail,message)
        view.findViewById<TextView>(R.id.vehicleLabel).setOnClickListener {
            if (vehicles.size < 2) {
                Toast.makeText(this, "Cadastre mais veículos no TanqueCerto para alternar aqui", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val currentIndex = vehicles.indexOfFirst { it.id == selectedVehicle?.id }.coerceAtLeast(0)
            selectedVehicle = vehicles[(currentIndex + 1) % vehicles.size]
            selectedVehicle?.let(store::select)
            render(prices, recommendation, detail, message)
        }
        view.findViewById<ImageButton>(R.id.reloadResultButton).setOnClickListener { readScreenAndCalculate() }
        val screenWidth = resources.displayMetrics.widthPixels
        val horizontalMargin = dp(12)
        // Keep the overlay focusable so its controls reliably receive touch input.
        val params = WindowManager.LayoutParams((screenWidth - horizontalMargin * 2).coerceAtLeast(dp(280)), WindowManager.LayoutParams.WRAP_CONTENT, overlayType(), WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; x = 0; y = dp(92) }
        resultParams = params
        resultCard=view;runCatching{windowManager.addView(view,params)}.onFailure{resultCard=null;Log.e(TAG,"Falha ao exibir resultado",it)}
        resultTimeout=null
    }
    private fun render(prices:TextView,recommendation:TextView,detail:TextView,message:String?){
        prices.text=activePrices.allOptions().joinToString("  |  "){ "${shortFuelName(it.name)} ${formatPrice(it.price)}" }.ifBlank{"Nenhum preço identificado"}
        val vehicle=selectedVehicle
        val result=vehicle?.let{FuelCalculator.recommend(activePrices,it)}
        val winningPrice = when (result?.fuel) {
            "ETANOL COMPENSA", "ETANOL" -> activePrices.ethanol
            "GASOLINA ADITIVADA" -> activePrices.premium ?: activePrices.regular
            "GASOLINA COMUM" -> activePrices.regular ?: activePrices.premium
            else -> null
        }
        recommendation.text = if (message != null) "REVISAR PREÇOS" else result?.fuel?.takeIf(String::isNotBlank)?.let { "⛽ $it${winningPrice?.let { price -> " • ${formatPrice(price)}" }.orEmpty()}" } ?: "⛽ Compare os preços"
        recommendation.setTextColor(getColor(if(result?.fuel?.contains("ETANOL")==true) R.color.etanolAccent else R.color.gasolinaAccent))
        viewResultTitle(detail,message,result)
        val label=resultCard?.findViewById<TextView>(R.id.vehicleLabel)
        label?.text=vehicle?.let { "🚗 ${it.name} ▾" } ?: "🚗 Cadastre um veículo ▾"
        updateComparisonBar(vehicle)
    }
    private fun updateComparisonBar(vehicle: Vehicle?) {
        val card = resultCard ?: return
        val cutoffLabel = card.findViewById<TextView>(R.id.cutoffLabel)
        val marker = card.findViewById<View>(R.id.cutoffMarker)
        val track = card.findViewById<View>(R.id.comparisonTrack)
        val fill = card.findViewById<View>(R.id.comparisonFill)
        val comparison = card.findViewById<TextView>(R.id.comparisonText)
        val savings = card.findViewById<TextView>(R.id.savingsBadge)
        val gasoline = activePrices.regular ?: activePrices.premium
        val ethanolPrice = activePrices.ethanol
        val cutoff = if (vehicle?.gasolineKmPerLiter != null && vehicle.ethanolKmPerLiter != null && vehicle.gasolineKmPerLiter > 0) vehicle.ethanolKmPerLiter / vehicle.gasolineKmPerLiter else null
        val ratio = if (gasoline != null && gasoline > 0 && ethanolPrice != null) ethanolPrice / gasoline else null
        cutoffLabel.text = cutoff?.let { "Corte: ${formatPercent(it)}" } ?: "Corte: —"
        comparison.text = if (ratio != null && cutoff != null) "${formatPercent(ratio)} da Gasolina (${if (ratio <= cutoff) "Abaixo" else "Acima"} do limite de ${formatPercent(cutoff)})" else "Aguardando preços de etanol e gasolina"
        savings.text = if (ratio != null && cutoff != null && gasoline != null) "Economia: ${formatPrice((cutoff - ratio) * gasoline)}/L".takeIf { cutoff > ratio } ?: "Sem economia por litro" else "Economia: —"
        val color = if (ratio != null && cutoff != null && ratio <= cutoff) 0xFF6EE7B7.toInt() else 0xFFFBBF24.toInt()
        fill.setBackgroundColor(color)
        track.post {
            val width = track.width
            if (width > 0) {
                val start = 0.5
                val end = 1.0
                val markerFraction = cutoff?.let { ((it - start) / (end - start)).coerceIn(0.0, 1.0) } ?: 1.0
                val ratioFraction = ratio?.let { ((it - start) / (end - start)).coerceIn(0.0, 1.0) } ?: 0.0
                (marker.layoutParams as android.widget.FrameLayout.LayoutParams).also { it.leftMargin = (width * markerFraction).toInt(); marker.layoutParams = it }
                (fill.layoutParams as android.widget.FrameLayout.LayoutParams).also { it.width = (width * ratioFraction).toInt(); fill.layoutParams = it }
            }
        }
        val badgePrices = buildList {
            activePrices.ethanol?.let { add("E ${formatPrice(it)}") }
            activePrices.regular?.let { add("GC ${formatPrice(it)}") }
            activePrices.premium?.let { add("GA ${formatPrice(it)}") }
            if (activePrices.regular != null && activePrices.premium != null) add(1, "vs")
        }
        card.findViewById<TextView>(R.id.capturedPrices).text = badgePrices.joinToString("   ").ifBlank { "Nenhum preço identificado" }
    }
    private fun formatPercent(value: Double) = String.format(Locale("pt", "BR"), "%.1f%%", value * 100)
    private fun shortFuelName(name:String)=when(name){"Etanol"->"E";"Gasolina comum"->"G";"Gasolina aditivada"->"GA";"Diesel"->"D";else->name.take(8)}
    private fun viewResultTitle(detail:TextView,message:String?,result:FuelRecommendation?){
        val vehicle=selectedVehicle
        val title=if(result?.fuel=="ETANOL COMPENSA"&&vehicle?.gasolineKmPerLiter!=null&&vehicle.ethanolKmPerLiter!=null) String.format(Locale("pt","BR"),"%.1f%% da autonomia (corte HB20X: %.1f%%)",vehicle.ethanolKmPerLiter/vehicle.gasolineKmPerLiter*100,vehicle.ethanolKmPerLiter/vehicle.gasolineKmPerLiter*100) else result?.fuel?.lowercase(Locale("pt","BR"))?.replaceFirstChar{it.titlecase(Locale("pt","BR"))}.orEmpty()
        resultCard?.findViewById<TextView>(R.id.resultTitle)?.text=message?:title.ifBlank{"Compare os preços capturados"}
        detail.text=if(message!=null) message else result?.message?:"Selecione um veículo para estimar a economia."
    }
    private fun hideResultCard(){resultTimeout?.let(handler::removeCallbacks);resultTimeout=null;resultCard?.let{runCatching{windowManager.removeView(it)}};resultCard=null;resultParams=null}
    private fun formatPrice(value:Double)=String.format(Locale("pt","BR"),"R$ %.2f",value)
    private fun selectedTargetPackages()=getSharedPreferences(PREFERENCES,MODE_PRIVATE).getStringSet(TARGET_PACKAGES_KEY,emptySet()).orEmpty().toSet()
    private fun dp(value:Int)=(value*resources.displayMetrics.density).toInt()
    private fun overlayType()=if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.O)WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
    companion object{const val PREFERENCES="fuel_float_preferences";const val TARGET_PACKAGE_KEY="target_package_name";const val TARGET_PACKAGES_KEY="target_package_names";const val POSTOAKI_PACKAGE_PREFIX="com.coffeeincode.postoaki.";private const val TAG="FUEL_PARSER"}
}
