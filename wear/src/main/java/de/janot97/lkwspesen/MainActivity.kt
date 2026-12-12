package de.janot97.lkwspesen

import android.app.*
import android.content.*
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.view.*
import android.widget.*
import com.google.android.gms.wearable.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.UUID
import org.json.JSONObject

internal fun readObject(raw:String?):JSONObject =
    runCatching { JSONObject(raw ?: "{}") }.getOrElse { JSONObject() }

internal data class MonthValues(val month:String,val minutes:Double,val expenses:Double,val received:Long){
    val hoursText:String get()=String.format(java.util.Locale.GERMANY,"%,.2f Std.",minutes/60.0)
    val moneyText:String get()=String.format(java.util.Locale.GERMANY,"%,.2f €",expenses)
}
internal fun Context.monthValues(month:String):MonthValues? {
    val app=applicationContext
    val cache=app.getSharedPreferences("tile",0)
    val form=app.getSharedPreferences("watch",0)
    return listOf(form.getString("defaults",null),cache.getString("month",null),cache.getString("saved_"+month,null))
        .mapNotNull { raw->
            val row=readObject(raw)
            val minutes=row.optDouble("minutes")
            val expenses=row.optDouble("expenses")
            if(row.optString("date").take(7)!=month || !minutes.isFinite() || !expenses.isFinite()) null
            else MonthValues(month,minutes,expenses,row.optLong("received"))
        }.maxByOrNull { it.received }
}

internal fun requestTileRefresh(context:Context){
    val app=context.applicationContext
    Handler(Looper.getMainLooper()).post {
        runCatching { androidx.wear.tiles.TileService.getUpdater(app).requestUpdate(SpesenTile::class.java) }
            .onFailure { android.util.Log.w("Spesen","Tile update failed",it) }
    }
}

class SyncService: WearableListenerService(){
    override fun onDataChanged(events:DataEventBuffer){
        val prefs=getSharedPreferences("watch",0)
        for(e in events){
            if(e.type!=DataEvent.TYPE_CHANGED) continue
            val id=e.dataItem.uri.lastPathSegment ?: continue
            if(id=="defaults"){
                val defaults=DataMapItem.fromDataItem(e.dataItem).dataMap
                val date=defaults.getString("date") ?: continue
                val data=JSONObject().put("date",date)
                    .put("startPlace",defaults.getString("place").orEmpty())
                    .put("start",defaults.getString("start").orEmpty())
                    .put("received",System.currentTimeMillis())
                if(defaults.containsKey("minutes") && defaults.containsKey("expenses")){
                    data.put("minutes",defaults.getDouble("minutes"))
                    data.put("expenses",defaults.getDouble("expenses"))
                }
                if(date==prefs.getString("date",date)) prefs.edit().putString("defaults",data.toString()).commit()
                if(date.take(7)==YearMonth.now().toString() && data.has("minutes") && data.has("expenses")){
                    val cache=getSharedPreferences("tile",0)
                    cache.edit().putString("month",data.toString()).putString("saved_"+date.take(7),data.toString()).commit()
                    requestTileRefresh(this)
                }
                continue
            }
            if(id!=prefs.getString("id","")) continue
            val map=DataMapItem.fromDataItem(e.dataItem).dataMap
            val result=map.getString("result") ?: continue
            if(!result.startsWith("OK") && map.getLong("attempt")!=prefs.getLong("attempt",0)) continue
            if(prefs.edit().putString("status",result).commit() && result.startsWith("OK")){
                Wearable.getDataClient(this).deleteDataItems(android.net.Uri.parse("wear://*/spesen/in/"+id))
                (getSystemService(VIBRATOR_SERVICE) as Vibrator).vibrate(VibrationEffect.createOneShot(120,-1))
            }
        }
    }
}

class TileEntryActivity : MainActivity()

open class MainActivity: Activity(){
    private val prefs by lazy { getSharedPreferences("watch",0) }
    private val listener=SharedPreferences.OnSharedPreferenceChangeListener { _,key -> if(key=="status" || key=="defaults") draw() }
    private fun get(key:String,default:String=""):String {
        if(!prefs.contains(key) && (key=="startPlace" || key=="start")){
            val data=readObject(prefs.getString("defaults","{}"))
            if(data.optString("date")==prefs.getString("date","")) return data.optString(key)
        }
        return prefs.getString(key,default)!!
    }
    private fun errorHint(label:String,err:Throwable){
        android.util.Log.e("Spesen",label,err)
        val frame=err.stackTrace.firstOrNull{it.className.startsWith(packageName)}
        val detail=label+" · "+err.javaClass.simpleName+" · "+(frame?.lineNumber ?: 0)
        if(label=="Anzeige"){
            val message=TextView(this)
            message.text=detail
            message.gravity=Gravity.CENTER
            message.setPadding(60,40,60,40)
            message.setTextColor(Color.WHITE)
            scroll.removeAllViews()
            scroll.addView(message)
        } else Toast.makeText(this,detail,Toast.LENGTH_LONG).show()
    }
    private fun requestDefaults(){
        scroll.post {
            if(!isFinishing && !isDestroyed) runCatching { fetchDefaults() }.onFailure { errorHint("Abgleich",it) }
        }
    }
    private fun fetchDefaults(){
        val req=PutDataMapRequest.create("/spesen/in/request")
        req.dataMap.putString("date",get("date",LocalDate.now().toString()))
        req.dataMap.putLong("attempt",System.currentTimeMillis())
        Wearable.getDataClient(this).putDataItem(req.asPutDataRequest().setUrgent()).addOnFailureListener {
            Toast.makeText(this,"Handy-Abgleich fehlgeschlagen",Toast.LENGTH_SHORT).show()
        }
    }
    private fun set(key:String,value:String){prefs.edit().putString(key,value).apply { if(key=="date")putBoolean("manualDate",true) }.apply();draw();if(key=="date")requestDefaults()}
    private val keys=listOf("date","startPlace","start","endPlace","end","workStart","workEnd")
    private val labels=listOf("Datum","Startort","Spesen ab","Endort","Spesen bis","Arbeit ab","Arbeit bis")
    private val clock=DateTimeFormatter.ofPattern("HH:mm",java.util.Locale.GERMANY)
    private lateinit var scroll:ScrollView
    override fun onCreate(state:Bundle?){
        super.onCreate(state)
        if(runCatching { LocalDate.parse(prefs.getString("date",null)) }.isFailure){
            prefs.edit().putString("date",LocalDate.now().toString()).apply()
        }
        if(state==null && this is TileEntryActivity && get("status").startsWith("OK")){
            val today=LocalDate.now()
            val next=LocalDate.parse(get("date")).plusDays(1)
            val edit=prefs.edit().clear()
            if(next>=today){
                edit.putString("date",next.toString()).putBoolean("manualDate",true)
                edit.putString("defaults",JSONObject().put("date",next.toString())
                    .put("startPlace",get("endPlace")).put("start",if(get("end")=="24:00")"00:00" else "").toString())
            }
            edit.apply()
        }
        scroll=ScrollView(this).apply { isFocusableInTouchMode=true; requestFocus() }
        setContentView(scroll)
        window.setBackgroundDrawableResource(android.R.color.black)
    }
    override fun onNewIntent(intent:Intent){
        super.onNewIntent(intent)
        setIntent(intent)
        scroll.scrollTo(0,0)
        requestDefaults()
    }
    override fun onStart(){super.onStart();prefs.registerOnSharedPreferenceChangeListener(listener)
        if(get("status").isEmpty() && !prefs.contains("manualDate") && keys.drop(1).none{prefs.contains(it)}){
            prefs.edit().putString("date",LocalDate.now().toString()).apply()
        }
        draw()
        requestDefaults()}
    override fun onStop(){prefs.unregisterOnSharedPreferenceChangeListener(listener);super.onStop()}
    private var remainder=0f
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if(event.actionMasked==MotionEvent.ACTION_SCROLL &&
            event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)){
            val factor=ViewConfiguration.get(this).scaledVerticalScrollFactor
            remainder-=event.getAxisValue(MotionEvent.AXIS_SCROLL)*factor
            val pixels=remainder.toInt()
            remainder-=pixels.toFloat()
            scroll.scrollBy(0,pixels)
            return true
        }
        return super.dispatchGenericMotionEvent(event)
    }

    private fun editPlace(key:String,label:String,value:String){
        val dialog=Dialog(this,android.R.style.Theme_Material_NoActionBar_Fullscreen)
        val w=resources.displayMetrics.widthPixels
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            gravity=Gravity.CENTER
            setPadding(w/7,0,w/7,0)
            setBackgroundColor(Color.BLACK)
        }
        panel.addView(TextView(this).apply{
            text=label
            gravity=Gravity.CENTER
            textSize=14f
            setTextColor(0xFFFF626D.toInt())
        },-1,w/7)
        val input=EditText(this).apply {
            isSingleLine=true
            gravity=Gravity.CENTER
            textSize=16f
            setTextColor(Color.WHITE)
            hint="Ort eingeben"
            inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS
            imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            filters=arrayOf(android.text.InputFilter.LengthFilter(100))
            setText(value)
            setSelection(text.length)
        }
        panel.addView(input,-1,w/4)
        fun accept(){
            val place=input.text.toString().trim()
            if(place.isBlank() || '<' in place || '>' in place){
                input.error="Ort prüfen"
                return
            }
            dialog.dismiss()
            set(key,place)
        }
        input.setOnEditorActionListener { _,action,event ->
            if(action==android.view.inputmethod.EditorInfo.IME_ACTION_DONE ||
                (event?.keyCode==KeyEvent.KEYCODE_ENTER && event.action==KeyEvent.ACTION_UP)){
                accept()
                true
            }else false
        }
        panel.addView(TextView(this).apply {
            text="OK"
            gravity=Gravity.CENTER
            textSize=16f
            setTextColor(Color.WHITE)
            background=GradientDrawable().apply { setColor(0xFFD92736.toInt());cornerRadius=w/9f }
            setOnClickListener{accept()}
        },w/2,w/5)
        dialog.setContentView(panel)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN)
        dialog.show()
        dialog.window?.setLayout(-1,-1)
        input.requestFocus()
        input.postDelayed({
            if(dialog.isShowing) (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                .showSoftInput(input,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        },180)
    }
    private fun draw(){
        runCatching { renderForm() }.onFailure { errorHint("Anzeige",it) }
    }
    private fun renderForm(){
        val pos=scroll.scrollY
        scroll.removeAllViews()
        val box=LinearLayout(this)
        box.orientation=LinearLayout.VERTICAL
        val w=resources.displayMetrics.widthPixels
        box.setPadding(w/9,w/5,w/9,w/4)
        scroll.addView(box)
        fun row(label:String,color:Int=0xFF1C1C1E.toInt(),action:(()->Unit)?=null){
            val v=TextView(this)
            v.text=label
            v.textSize=15f
            v.gravity=Gravity.CENTER
            v.setTextColor(Color.WHITE)
            v.setPadding(12,w/25,12,w/25)
            v.background=GradientDrawable().apply { setColor(color);cornerRadius=w/12f }
            if(action!=null) v.setOnClickListener{action()}
            box.addView(v,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=w/55})
        }
        fun totals(){
            val date=LocalDate.parse(get("date",LocalDate.now().toString()))
            val locale=java.util.Locale.GERMANY
            val month=date.toString().take(7)
            val values=monthValues(month)
            val title=date.format(DateTimeFormatter.ofPattern("MMMM yyyy",locale))
            val hours=values?.hoursText ?: "–"
            val amount=values?.moneyText ?: "–"
            if(values!=null && month==YearMonth.now().toString()){
                val cache=getSharedPreferences("tile",0)
                val display=month+hours+amount
                if(cache.getString("shown","")!=display){
                    cache.edit().putString("shown",display).putString("saved_"+month,
                        JSONObject().put("date",date.toString()).put("minutes",values.minutes)
                            .put("expenses",values.expenses).put("received",values.received).toString()).apply()
                    requestTileRefresh(this)
                }
            }
            row(title,0xFF901C28.toInt())
            row("Gesamtstunden\n"+hours)
            row("Gesamtspesen\n"+amount)
        }
        val status=get("status")
        if(status.isNotEmpty()){
            val ok=status.startsWith("OK")
            row(if(ok)"✓ Auf dem Handy gespeichert\n"+status.drop(3) else status,if(ok)0xFF146346.toInt() else 0xFF804A0B.toInt())
            row(get("date")+"\n"+get("startPlace")+" → "+get("endPlace")+"\n"+get("start")+" – "+get("end"))
            if(!ok) row("Erneut senden"){send()}
            if(ok || status!="Bestätigung ausstehend") row(if(ok)"Neuer Tag" else "Zur Eingabe"){
                if(ok){
                    val carry=get("end")=="24:00"
                    val next=LocalDate.parse(get("date")).plusDays(1)
                    val place=get("endPlace")
                    val edit=prefs.edit().clear()
                    edit.putString("date",next.toString()).putBoolean("manualDate",true)
                    edit.putString("defaults",JSONObject().put("date",next.toString()).put("startPlace",place)
                        .put("start",if(carry)"00:00" else "").toString()).apply()
                    requestDefaults()
                }else prefs.edit().remove("status").remove("id").apply()
                draw()
            }
            totals()
            scroll.scrollTo(0,0)
            return
        }
        if(!prefs.contains("date")) prefs.edit().putString("date",LocalDate.now().toString()).apply()
        row("LKW  •  SPESEN",0xFFD92736.toInt())
        keys.forEachIndexed { i,key ->
            val value=get(key)
            row(labels[i]+"\n"+(if(i==0)LocalDate.parse(value).format(DateTimeFormatter.ofPattern("dd.MM.yyyy")) else value.ifBlank{"Auswählen"})){
                when(i){
                    0->{
                        val d=LocalDate.parse(value)
                        DatePickerDialog(this,{_,y,m,day->set(key,LocalDate.of(y,m+1,day).toString())},d.year,d.monthValue-1,d.dayOfMonth).show()
                    }
                    1,3->editPlace(key,labels[i],value)
                    else->{
                        val t=runCatching{LocalTime.parse(value)}.getOrDefault(LocalTime.now())
                        TimePickerDialog(this,{_,h,m->set(key,LocalTime.of(h,m).format(clock))},t.hour,t.minute,true).show()
                    }
                }
            }
            if(i==4) row(labels[i]+" 24:00",0xFF901C28.toInt()){set(key,"24:00")}

        }
        row("Speichern",0xFFD92736.toInt()){
            if(keys.any{get(it).isBlank()} || get("start")==get("end"))
                Toast.makeText(this,"Orte und Zeiten prüfen",Toast.LENGTH_LONG).show()
            else send()
        }
        totals()
        scroll.post {scroll.scrollTo(0,pos)}
    }
    private fun send(){
        val id=get("id",UUID.randomUUID().toString())
        val attempt=System.currentTimeMillis()
        val data=JSONObject()
        val freeze=prefs.edit()
        keys.forEach{data.put(it,get(it));freeze.putString(it,get(it))}
        freeze.apply()
        if(!prefs.edit().putString("id",id).putLong("attempt",attempt).putString("status","Bestätigung ausstehend").commit()) return
        val req=PutDataMapRequest.create("/spesen/in/"+id)
        req.dataMap.putString("entry",data.toString())
        req.dataMap.putLong("attempt",attempt)
        Wearable.getDataClient(this).putDataItem(req.asPutDataRequest().setUrgent()).addOnFailureListener{
            if(get("id")==id && !get("status").startsWith("OK")) set("status","Übertragung fehlgeschlagen")
        }
    }
}
