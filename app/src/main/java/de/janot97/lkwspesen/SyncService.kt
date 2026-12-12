package de.janot97.lkwspesen

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.os.Environment
import android.os.Build
import com.google.android.gms.wearable.*
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import com.google.android.gms.tasks.Tasks
import java.util.concurrent.TimeUnit

object Ledger {
    private fun prefs(c: Context) = c.getSharedPreferences("ledger", Context.MODE_PRIVATE)
    @Synchronized fun read(c: Context) = prefs(c).getString("data","") ?: ""
    @Synchronized fun write(c: Context, json: String, rev: Int): Boolean {
        val old = read(c)
        if ((if(old.isEmpty()) 0 else JSONObject(old).getInt("revision")) != rev) return false
        val data = JSONObject(json).put("revision",rev+1)
        val saved=prefs(c).edit().putString("data",data.toString()).commit()
        if(saved) runCatching { publish(c) }
        return saved
    }

    @Synchronized fun publish(c:Context,requested:String?=null):com.google.android.gms.tasks.Task<DataItem>? {
        val raw=read(c)
        if(raw.isBlank()) return null
        val p=prefs(c)
        if(requested!=null) p.edit().putString("requested",LocalDate.parse(requested).toString()).apply()
        val date=LocalDate.parse(p.getString("requested",null) ?: LocalDate.now().toString())
        val prior=date.minusDays(1).toString()
        val rows=JSONObject(raw).getJSONArray("records")
        val month=date.toString().take(7)
        var minutes=0.0
        var expenses=0.0
        var last:JSONObject?=null
        for(i in 0 until rows.length()){
            val row=rows.optJSONObject(i) ?: continue
            if(row.optString("date").startsWith(month) && (row.optString("absenceType")!="Urlaub" || month<=LocalDate.now().toString().take(7))){
                minutes+=row.optDouble("work",0.0)+60.0*row.optDouble("absenceHours",0.0)
                expenses+=row.optDouble("rate",0.0)
            }
            if(row.optString("date")==prior && row.optLong("id") >= (last?.optLong("id") ?: Long.MIN_VALUE)) last=row
        }
        val req=PutDataMapRequest.create("/spesen/ack/defaults")
        req.dataMap.putString("date",date.toString())
        req.dataMap.putDouble("minutes",minutes)
        req.dataMap.putDouble("expenses",expenses)
        req.dataMap.putString("place",last?.optString("endPlace").orEmpty().take(100))
        req.dataMap.putString("start",if(last?.optString("end")=="24:00") "00:00" else "")
        if(requested!=null) req.dataMap.putLong("response",System.currentTimeMillis())
        return Wearable.getDataClient(c.applicationContext).putDataItem(req.asPutDataRequest().setUrgent())
    }
    fun export(context: Context): Boolean = with(context) {
        val json = read(context)
        if (json.isEmpty()) return@with false
            try {
                val prefs = getSharedPreferences("automatic_backup", Context.MODE_PRIVATE)
                val fileName = "lkw-spesen-daten.json"

                fun writeTo(uri: Uri) {
                    contentResolver.openOutputStream(uri, "wt")?.use { stream ->
                        stream.write(json.toByteArray(Charsets.UTF_8))
                        stream.flush()
                    } ?: throw IllegalStateException("Datei konnte nicht geöffnet werden")
                }

                // Zuerst immer die bereits gespeicherte Datei-URI verwenden.
                var savedUri = prefs.getString("backup_uri", null)?.let { Uri.parse(it) }
                var written = false
                if (savedUri != null) {
                    try {
                        writeTo(savedUri)
                        written = true
                    } catch (e: Exception) {
                        android.util.Log.w("LkwSpesen", "Gespeicherte Backup-Datei nicht erreichbar; suche sie erneut", e)
                        prefs.edit().remove("backup_uri").apply()
                        savedUri = null
                    }
                }

                if (!written) {
                    // Downloads-Collection direkt abfragen, nicht die allgemeine Files-Collection.
                    val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    val projection = arrayOf(MediaStore.MediaColumns._ID)
                    val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?"
                    val args = arrayOf(fileName, "Download/")
                    val matches = mutableListOf<Uri>()

                    contentResolver.query(collection, projection, selection, args, null)?.use { cursor ->
                        val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                        while (cursor.moveToNext()) {
                            matches.add(android.content.ContentUris.withAppendedId(collection, cursor.getLong(idColumn)))
                        }
                    }

                    val targetUri = matches.firstOrNull() ?: run {
                        val values = ContentValues().apply {
                            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                            put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/")
                        }
                        contentResolver.insert(collection, values)
                            ?: throw IllegalStateException("Datei konnte nicht angelegt werden")
                    }

                    // Die URI sofort merken: alle folgenden Sicherungen schreiben genau in diese Datei.
                    prefs.edit().putString("backup_uri", targetUri.toString()).apply()
                    writeTo(targetUri)

                    // Eventuelle gleichnamige Alt-Duplikate entfernen.
                    matches.drop(1).forEach { duplicate ->
                        try { contentResolver.delete(duplicate, null, null) } catch (_: Exception) { }
                    }
                }
                true
            } catch (e: Exception) {
                android.util.Log.e("LkwSpesen", "Automatische JSON-Sicherung fehlgeschlagen", e)
                false
                
            }
    }

    private fun duration(a:String,b:String):Int {
        require(a.length==5 && b.length==5)
        val start = LocalTime.parse(a).toSecondOfDay()/60
        val end = if(b=="24:00") 1440 else LocalTime.parse(b).toSecondOfDay()/60
        return if(end<start) end+1440-start else end-start
    }

    @Synchronized fun receive(c:Context,id:String,r:JSONObject):String {
        val prefs = prefs(c)
        prefs.getString(id,null)?.let { return it }
        val raw = read(c)
        if(raw.isEmpty()) return "Handy-App einmal öffnen, dann erneut senden"
        val data = JSONObject(raw)
        val list = data.getJSONArray("records")
        val date = LocalDate.parse(r.getString("date")).toString()
        for(i in 0 until list.length()) {
            if(list.getJSONObject(i).getString("date")==date) return "Tag bereits belegt – am Handy prüfen"
        }
        for(key in listOf("startPlace","endPlace")) {
            val place=r.getString(key)
            require(place.isNotBlank() && place.length<=100 && '<' !in place && '>' !in place)
        }
        val minutes=duration(r.getString("start"),r.getString("end"))
        require(minutes>0)
        val work=duration(r.getString("workStart"),r.getString("workEnd"))
        val rates=data.getJSONObject("spesenRates")
        val rate=if(minutes==1440) rates.getDouble("full24") else rates.getDouble("under24")
        val record=JSONObject()
        for(key in listOf("startPlace","endPlace","start","end","workStart","workEnd")) record.put(key,r.getString(key))
        list.put(record.put("id",System.currentTimeMillis()).put("date",date).put("work",work)
            .put("presence",minutes).put("rate",rate).put("absenceType","").put("absenceHours",0)
            .put("notes","").put("workNote",""))
        data.put("revision",data.getInt("revision")+1)
        val result="OK "+rate.toString().removeSuffix(".0")+" €"
        if(!prefs.edit().putString("data",data.toString()).putString(id,result).commit()) return "Speicherfehler"
        runCatching { publish(c) }
        if (!export(c)) return result+" • JSON-Sicherung prüfen"
        return result
    }
}

class SyncService: WearableListenerService() {
    override fun onDataChanged(events:DataEventBuffer) {
        for(e in events) {
            val id=e.dataItem.uri.lastPathSegment ?: continue
            if(id=="request" && e.type==DataEvent.TYPE_CHANGED){
                runCatching {
                    val date=DataMapItem.fromDataItem(e.dataItem).dataMap.getString("date")!!
                    Ledger.publish(this,date)?.let { Tasks.await(it,8,TimeUnit.SECONDS) }
                }
                continue
            }
            if(!id.matches(Regex("[a-f0-9-]{36}"))) continue
            val client=Wearable.getDataClient(this)
            if(e.type==DataEvent.TYPE_DELETED) {
                client.deleteDataItems(Uri.parse("wear://*/spesen/ack/"+id))
                continue
            }
            val map=DataMapItem.fromDataItem(e.dataItem).dataMap
            val result=runCatching { Ledger.receive(this,id,JSONObject(map.getString("entry")!!)) }.getOrElse { "Eingaben prüfen" }
            val ack=PutDataMapRequest.create("/spesen/ack/"+id)
            ack.dataMap.putString("result",result)
            ack.dataMap.putLong("attempt",map.getLong("attempt"))
            runCatching { Tasks.await(client.putDataItem(ack.asPutDataRequest().setUrgent()),10,TimeUnit.SECONDS) }
        }
    }
}
