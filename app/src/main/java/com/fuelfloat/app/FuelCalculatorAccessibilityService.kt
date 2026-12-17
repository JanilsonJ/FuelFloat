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

    override fun onServiceConnected() { super.onServiceConnected(); windowManager = getSystemService(WINDOW_SERVICE) as WindowManager; targetPackages = selectedTargetPackages() }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        targetPackages = selectedTargetPackages()
        val pkg = event.packageName?.toString()
        when {
            pkg?.startsWith("com.coffeeincode.postoaki.") == true || pkg != null && pkg in targetPackages -> { if (!temporarilyHidden && android.provider.Settings.canDrawOverlays(this)) showFloatingButton() }
            pkg == packageName -> Unit
            event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> { temporarilyHidden = false; hideFloatingButton() }
        }
    }
    override fun onInterrupt() = Unit
    override fun onDestroy() { hideResultCard(); hideFloatingButton(); super.onDestroy() }

    private fun showFloatingButton() {
        if (floatingButton != null) return
        val view = LayoutInflater.from(this).inflate(R.layout.layout_floating_widget, null)
        val params = WindowManager.LayoutParams(dp(56), dp(56), overlayType(), WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.END; x = dp(12); y = dp(180) }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var dragged = false; var longPressed = false; var longPress: Runnable? = null
        view.setOnTouchListener { _, event -> when (event.action) {
            MotionEvent.ACTION_DOWN -> { downX=event.rawX; downY=event.rawY; startX=params.x; startY=params.y; dragged=false; longPressed=false; longPress=Runnable { longPressed=true; temporarilyHidden=true; hideFloatingButton() }.also { handler.postDelayed(it,650) }; true }
            MotionEvent.ACTION_MOVE -> { val dx=(event.rawX-downX).toInt(); val dy=(event.rawY-downY).toInt(); if(abs(dx)>dp(6)||abs(dy)>dp(6)){dragged=true;longPress?.let(handler::removeCallbacks);params.x=(startX-dx).coerceAtLeast(0);params.y=(startY+dy).coerceAtLeast(0);runCatching{windowManager.updateViewLayout(view,params)}};true }
            MotionEvent.ACTION_UP -> { longPress?.let(handler::removeCallbacks); if(!dragged&&!longPressed) readScreenAndCalculate(); true }
            MotionEvent.ACTION_CANCEL -> {longPress?.let(handler::removeCallbacks);true}; else -> true
        } }
        floatingButton=view; runCatching { windowManager.addView(view,params) }.onFailure { floatingButton=null; Log.e(TAG,"Falha ao exibir widget",it) }
    }
    private fun hideFloatingButton(){floatingButton?.let{runCatching{windowManager.removeView(it)}};floatingButton=null}
    private fun readScreenAndCalculate(){
        val root=rootInActiveWindow
        if(root==null){activePrices=FuelPrices();showResultCard("Não foi possível ler a tela. Digite os preços manualmente.");return}
        val texts=mutableListOf<String>();collectTexts(root,texts);root.recycle();activePrices=ScreenParser.parse(texts)
        Log.i(TAG,"Preços identificados: ${activePrices.allOptions()}")
        showResultCard(if(activePrices.isEmpty()) "Não encontrei preços. Confira e edite manualmente." else null)
    }
    private fun collectTexts(node:AccessibilityNodeInfo,out:MutableList<String>){node.text?.toString()?.trim()?.takeIf{it.isNotBlank()}?.let(out::add);node.contentDescription?.toString()?.trim()?.takeIf{it.isNotBlank()}?.let(out::add);for(i in 0 until node.childCount) node.getChild(i)?.let{collectTexts(it,out);it.recycle()} }

    private fun showResultCard(message:String?){
        hideResultCard();val view=LayoutInflater.from(this).inflate(R.layout.layout_fuel_result,null)
        val prices=view.findViewById<TextView>(R.id.capturedPrices);val recommendation=view.findViewById<TextView>(R.id.recommendation);val manual=view.findViewById<LinearLayout>(R.id.manualInputs);val selector=view.findViewById<Spinner>(R.id.vehicleSpinner)
        val store=VehicleStore(this);vehicles=store.getVehicles();selectedVehicle=store.getSelectedVehicle()
        selector.adapter=ArrayAdapter(this,android.R.layout.simple_spinner_dropdown_item,vehicles.map{ "${it.name} (${it.consumptionLabel()})" }.ifEmpty{listOf("Cadastre um veículo no FuelFloat")})
        selector.setSelection(vehicles.indexOfFirst{it.id==selectedVehicle?.id}.coerceAtLeast(0))
        selector.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{
            override fun onNothingSelected(parent:AdapterView<*>?)=Unit
            override fun onItemSelected(parent:AdapterView<*>?, item:View?, position:Int,id:Long){selectedVehicle=vehicles.getOrNull(position);selectedVehicle?.let(store::select);render(prices,recommendation,message)}
        }
        render(prices,recommendation,message)
        view.findViewById<Button>(R.id.manualButton).setOnClickListener{manual.visibility=if(manual.visibility==View.VISIBLE)View.GONE else View.VISIBLE;resultTimeout?.let(handler::removeCallbacks)}
        view.findViewById<Button>(R.id.closeResultButton).setOnClickListener{hideResultCard()}
        view.findViewById<Button>(R.id.calculateManualButton).setOnClickListener{
            activePrices=FuelPrices(readPrice(view,R.id.ethanolInput),readPrice(view,R.id.regularInput),readPrice(view,R.id.premiumInput),readPrice(view,R.id.dieselInput),readPrice(view,R.id.otherInput)?.let{listOf(FuelOption("Outro",it))}.orEmpty())
            render(prices,recommendation,null)
        }
        val params=WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,WindowManager.LayoutParams.WRAP_CONTENT,overlayType(),WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT).apply{gravity=Gravity.CENTER}
        resultCard=view;runCatching{windowManager.addView(view,params)}.onFailure{resultCard=null;Log.e(TAG,"Falha ao exibir resultado",it)}
        resultTimeout=Runnable{hideResultCard()}.also{handler.postDelayed(it,RESULT_TIMEOUT_MS)}
    }
    private fun readPrice(view:View,id:Int)=view.findViewById<EditText>(id).text.toString().trim().replace(',','.').toDoubleOrNull()
    private fun render(prices:TextView,recommendation:TextView,message:String?){prices.text=activePrices.allOptions().joinToString("\n"){"${it.name}: ${formatPrice(it.price)}"}.ifBlank{"Nenhum preço identificado"};val result=selectedVehicle?.let{FuelCalculator.recommend(activePrices,it)};recommendation.text=message?:result?.message?:"Cadastre ou selecione um veículo para comparar pelo consumo informado."}
    private fun hideResultCard(){resultTimeout?.let(handler::removeCallbacks);resultTimeout=null;resultCard?.let{runCatching{windowManager.removeView(it)}};resultCard=null}
    private fun formatPrice(value:Double)=String.format(Locale("pt","BR"),"R$ %.2f",value)
    private fun selectedTargetPackages()=getSharedPreferences(PREFERENCES,MODE_PRIVATE).getStringSet(TARGET_PACKAGES_KEY,emptySet()).orEmpty().toSet()
    private fun dp(value:Int)=(value*resources.displayMetrics.density).toInt()
    private fun overlayType()=if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.O)WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
    companion object{const val PREFERENCES="fuel_float_preferences";const val TARGET_PACKAGE_KEY="target_package_name";const val TARGET_PACKAGES_KEY="target_package_names";const val POSTOAKI_PACKAGE_PREFIX="com.coffeeincode.postoaki.";private const val TAG="FUEL_PARSER";private const val RESULT_TIMEOUT_MS=8000L}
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
        val options=prices.allOptions().mapNotNull{o->val consumption=when(o.kind){FuelKind.ETHANOL->vehicle.ethanolKmPerLiter.takeIf{vehicle.acceptsEthanol};FuelKind.GASOLINE->vehicle.gasolineKmPerLiter;FuelKind.DIESEL->vehicle.dieselKmPerLiter;FuelKind.OTHER->null};consumption?.takeIf{it>0}?.let{o to it}}
        if(options.isEmpty())return FuelRecommendation("","Sem preços compatíveis com ${vehicle.name}. Confira os combustíveis e consumos cadastrados.")
        val (best,consumption)=options.minBy{it.first.price/it.second};return FuelRecommendation(best.name.uppercase(Locale.ROOT),String.format(Locale("pt","BR"),"Para %s, %s tem menor custo: R$ %.3f por km (consumo %.1f km/L).",vehicle.name,best.name,best.price/consumption,consumption))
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
