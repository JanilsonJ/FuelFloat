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
        val id=runCatching{node.viewIdResourceName}.getOrNull().orEmpty()
        Log.d(PARSER_TAG,"node id=$id text=$text description=$description class=${node.className}")
        if(text.isNotBlank())out+=text;if(description.isNotBlank())out+=description
        for(i in 0 until node.childCount) node.getChild(i)?.let{collectTexts(it,out);it.recycle()}
    }

    private fun showResultCard(message:String?){
        hideResultCard()
        // The accessibility service has no Activity theme attached. Material views in an
        // application overlay must be inflated with the app's Material theme explicitly.
        val themedContext = ContextThemeWrapper(this, R.style.Theme_TanqueCerto)
        val view=LayoutInflater.from(themedContext).inflate(R.layout.layout_fuel_result,null)
        val prices=view.findViewById<TextView>(R.id.capturedPrices);val recommendation=view.findViewById<TextView>(R.id.recommendation);val detail=view.findViewById<TextView>(R.id.resultDetail);val manual=view.findViewById<LinearLayout>(R.id.manualInputs);val selector=view.findViewById<Spinner>(R.id.vehicleSpinner)
        val store=VehicleStore(this);vehicles=store.getVehicles();selectedVehicle=store.getSelectedVehicle()
        selector.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,vehicles.map{ "${it.name} (${it.consumptionLabel()})" }.ifEmpty{listOf("Cadastre um veículo no FuelFloat")})
        selector.setSelection(vehicles.indexOfFirst{it.id==selectedVehicle?.id}.coerceAtLeast(0))
        selector.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{
            override fun onNothingSelected(parent:AdapterView<*>?)=Unit
            override fun onItemSelected(parent:AdapterView<*>?, item:View?, position:Int,id:Long){selectedVehicle=vehicles.getOrNull(position);selectedVehicle?.let(store::select);render(prices,recommendation,detail,message)}
        }
        render(prices,recommendation,detail,message)
        view.findViewById<Button>(R.id.manualButton).setOnClickListener{manual.visibility=if(manual.visibility==View.VISIBLE)View.GONE else View.VISIBLE;resultTimeout?.let(handler::removeCallbacks)}
        view.findViewById<Button>(R.id.closeResultButton).setOnClickListener{hideResultCard();showFloatingButton()}
        view.findViewById<Button>(R.id.calculateManualButton).setOnClickListener{
            activePrices=FuelPrices(readPrice(view,R.id.ethanolInput),readPrice(view,R.id.regularInput),readPrice(view,R.id.premiumInput))
            render(prices,recommendation,detail,null)
        }
        val params=WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.WRAP_CONTENT,overlayType(),WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,PixelFormat.TRANSLUCENT).apply{gravity=Gravity.BOTTOM or Gravity.END;x=dp(16);y=dp(92);softInputMode=WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN};resultParams=params
        view.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE && manual.visibility == View.VISIBLE) {
                (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                    .hideSoftInputFromWindow(view.windowToken, 0)
                manual.visibility = View.GONE
                params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                runCatching { windowManager.updateViewLayout(view, params) }
            }
            false
        }
        if (activePrices.ethanol != null) view.findViewById<EditText>(R.id.ethanolInput).setText(activePrices.ethanol.toString())
        if (activePrices.regular != null) view.findViewById<EditText>(R.id.regularInput).setText(activePrices.regular.toString())
        if (activePrices.premium != null) view.findViewById<EditText>(R.id.premiumInput).setText(activePrices.premium.toString())
        val manualButton=view.findViewById<Button>(R.id.manualButton)
        manualButton.setOnClickListener {
            val opening=manual.visibility!=View.VISIBLE
            manual.visibility=if(opening)View.VISIBLE else View.GONE
            if(opening){ manualButton.text="Aplicar preços";params.flags=params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv();runCatching{windowManager.updateViewLayout(view,params)};resultTimeout?.let(handler::removeCallbacks) }
            else { activePrices=FuelPrices(readPrice(view,R.id.ethanolInput),readPrice(view,R.id.regularInput),readPrice(view,R.id.premiumInput));render(prices,recommendation,detail,null) }
        }
        view.findViewById<Button>(R.id.calculateManualButton).setOnClickListener {
            activePrices=FuelPrices(readPrice(view,R.id.ethanolInput),readPrice(view,R.id.regularInput),readPrice(view,R.id.premiumInput))
            manual.visibility=View.GONE;manualButton.text="Editar";params.flags=params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;runCatching{windowManager.updateViewLayout(view,params)};render(prices,recommendation,detail,null)
        }
        resultCard=view;runCatching{windowManager.addView(view,params)}.onFailure{resultCard=null;Log.e(TAG,"Falha ao exibir resultado",it)}
        resultTimeout=Runnable{hideResultCard()}.also{handler.postDelayed(it,RESULT_TIMEOUT_MS)}
    }
    private fun readPrice(view:View,id:Int)=view.findViewById<EditText>(id).text.toString().trim().replace(',','.').toDoubleOrNull()
    private fun render(prices:TextView,recommendation:TextView,detail:TextView,message:String?){
        prices.text=activePrices.allOptions().joinToString("  |  "){ "${shortFuelName(it.name)} ${formatPrice(it.price)}" }.ifBlank{"Nenhum preço identificado"}
        val vehicle=selectedVehicle
        val result=vehicle?.let{FuelCalculator.recommend(activePrices,it)}
        recommendation.text=if(message!=null) "REVISAR PREÇOS" else result?.let { option ->
            val fuelPrice=activePrices.allOptions().firstOrNull { item -> item.name.contains(if(option.fuel.contains("ETANOL")) "Etanol" else "Gasolina",true) }?.let { formatPrice(it.price) }.orEmpty()
            "${option.fuel} • $fuelPrice"
        }?:"SELECIONE VEÍCULO"
        recommendation.setTextColor(getColor(if(result?.fuel?.contains("ETANOL")==true) R.color.etanolAccent else R.color.gasolinaAccent))
        viewResultTitle(detail,message,result)
        val selector=resultCard?.findViewById<Spinner>(R.id.vehicleSpinner)
        val label=resultCard?.findViewById<TextView>(R.id.vehicleLabel)
        label?.text=vehicle?.name?:"Cadastre um veículo"
        label?.setOnClickListener { selector?.visibility=if(selector.visibility==View.VISIBLE)View.GONE else View.VISIBLE }
    }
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
    companion object{const val PREFERENCES="fuel_float_preferences";const val TARGET_PACKAGE_KEY="target_package_name";const val TARGET_PACKAGES_KEY="target_package_names";const val POSTOAKI_PACKAGE_PREFIX="com.coffeeincode.postoaki.";private const val TAG="FUEL_PARSER";private const val PARSER_TAG="TANQUE_CERTO_PARSER";private const val RESULT_TIMEOUT_MS=8000L}
}

data class FuelOption(val name:String,val price:Double,val kind:FuelKind=FuelKind.OTHER)
enum class FuelKind{ETHANOL,GASOLINE,DIESEL,OTHER}
data class FuelPrices(val ethanol:Double?=null,val regular:Double?=null,val premium:Double?=null,val diesel:Double?=null,val other:List<FuelOption> = emptyList()){
    fun allOptions()=buildList{ethanol?.let{add(FuelOption("Etanol",it,FuelKind.ETHANOL))};regular?.let{add(FuelOption("Gasolina comum",it,FuelKind.GASOLINE))};premium?.let{add(FuelOption("Gasolina aditivada",it,FuelKind.GASOLINE))};diesel?.let{add(FuelOption("Diesel",it,FuelKind.DIESEL))};addAll(other)}
    fun isEmpty()=allOptions().isEmpty()
}
data class FuelRecommendation(val fuel:String,val message:String)
data class Vehicle(val id:String,val name:String,val gasolineKmPerLiter:Double?,val ethanolKmPerLiter:Double?,val dieselKmPerLiter:Double?,val acceptsEthanol:Boolean){fun consumptionLabel()=buildList{gasolineKmPerLiter?.let{add("gasolina $it km/L")};ethanolKmPerLiter?.let{add("etanol $it km/L")};dieselKmPerLiter?.let{add("diesel $it km/L")}}.joinToString(" • ")}
class VehicleStore(context:Context){
    private val prefs=context.getSharedPreferences(FuelCalculatorAccessibilityService.PREFERENCES,Context.MODE_PRIVATE)
    fun getVehicles():List<Vehicle> = prefs.getString(KEY,"").orEmpty().split('\n').filter{it.isNotBlank()}.mapNotNull{row->val p=row.split('|');if(p.size!=6)null else runCatching{Vehicle(p[0],java.net.URLDecoder.decode(p[1],"UTF-8"),p[2].toDoubleOrNull(),p[3].toDoubleOrNull(),p[4].toDoubleOrNull(),p[5].toBoolean())}.getOrNull()}
    fun save(v:Vehicle){persist(getVehicles().filterNot{it.id==v.id}+v);select(v)}
    fun deleteVehicle(id:String){persist(getVehicles().filterNot{it.id==id});if(prefs.getString(SELECTED,null)==id)prefs.edit().remove(SELECTED).apply()}
    fun select(v:Vehicle){prefs.edit().putString(SELECTED,v.id).apply()}
    fun getSelectedVehicle():Vehicle?{val list=getVehicles();return list.firstOrNull{it.id==prefs.getString(SELECTED,null)}?:list.firstOrNull()?.also(::select)}
    private fun persist(list:List<Vehicle>){prefs.edit().putString(KEY,list.joinToString("\n"){listOf(it.id,java.net.URLEncoder.encode(it.name,"UTF-8"),it.gasolineKmPerLiter?.toString().orEmpty(),it.ethanolKmPerLiter?.toString().orEmpty(),it.dieselKmPerLiter?.toString().orEmpty(),it.acceptsEthanol.toString()).joinToString("|")}).apply()}
    companion object{private const val KEY="vehicles";private const val SELECTED="selected_vehicle"}
}
object FuelCalculator{
    fun recommend(prices:FuelPrices,vehicle:Vehicle):FuelRecommendation{
        val gas=vehicle.gasolineKmPerLiter?.takeIf{it>0};val ethanol=vehicle.ethanolKmPerLiter?.takeIf{it>0 && vehicle.acceptsEthanol}
        if(gas==null && ethanol==null)return FuelRecommendation("","Sem consumo válido cadastrado para ${vehicle.name}.")
        val regular=prices.regular;val premium=prices.premium
        val gasolineReference = regular ?: premium
        val ethanolWins=ethanol!=null&&gas!=null&&prices.ethanol!=null&&gasolineReference!=null&&prices.ethanol < gasolineReference*(ethanol/gas)
        if(ethanolWins){
            val reference = gasolineReference!!
            val saving=reference*(ethanol!!/gas!!)-prices.ethanol!!
            return FuelRecommendation("ETANOL COMPENSA",String.format(Locale("pt","BR"),"Etanol a %.1f%% da gasolina • Economia de R$ %.2f/L",prices.ethanol!!/reference*100,saving))
        }
        if(regular!=null){
            val selected=if(premium!=null&&premium-regular<=0.15) "GASOLINA ADITIVADA" else "GASOLINA COMUM"
            return FuelRecommendation(selected,if(premium!=null&&selected.contains("ADITIVADA"))"Aditivada por até R$ 0,15/L a mais" else "Melhor custo por quilômetro para o consumo informado")
        }
        if(prices.ethanol!=null&&ethanol!=null)return FuelRecommendation("ETANOL", "Preço de gasolina não identificado; revise os valores capturados.")
        if(premium!=null)return FuelRecommendation("GASOLINA ADITIVADA","Preço da gasolina comum não identificado; revise os valores capturados.")
        return FuelRecommendation("","Preços insuficientes para comparar com segurança.")
    }
}
object ScreenParser{
    private val money=Regex("R\\$\\s*(\\d{1,3}(?:\\.\\d{3})*(?:[,.]\\d{2})|\\d+(?:[,.]\\d{2}))")
    private val standalone=Regex("(?<![\\d.,])(\\d+(?:[,.]\\d{2}))(?![\\d.,])")
    fun parse(lines:List<String>):FuelPrices{
        var ethanol:Double?=null;var regular:Double?=null;var premium:Double?=null;var diesel:Double?=null;val other=mutableListOf<FuelOption>();var current=""
        lines.forEach{line->val n=line.lowercase(Locale.ROOT);when{ "etanol" in n||"álcool" in n||"alcool" in n->current="ethanol";"diesel" in n->current="diesel";"gasolina" in n||"comum" in n||"regular" in n->current=if("aditiv" in n||"premium" in n)"premium" else "regular" }
            val raw=money.find(line)?.groupValues?.get(1)?:standalone.find(line)?.groupValues?.get(1)
            val value=raw?.let{if(',' in it)it.replace(".","").replace(',','.').toDoubleOrNull() else it.toDoubleOrNull()}?:return@forEach
            when(current){"ethanol"->ethanol=value;"diesel"->diesel=value;"regular"->regular=value;"premium"->premium=value;else->other+=FuelOption(line.take(48),value)}
        }
        return FuelPrices(ethanol,regular,premium,diesel,other.distinctBy{it.name to it.price})
    }
}
