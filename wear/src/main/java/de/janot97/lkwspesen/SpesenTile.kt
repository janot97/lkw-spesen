package de.janot97.lkwspesen

import androidx.wear.tiles.TileService
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.protolayout.*
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.ColorBuilders.argb
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

class SpesenTile: TileService() {
    override fun onTileResourcesRequest(requestParams:RequestBuilders.ResourcesRequest):ListenableFuture<ResourceBuilders.Resources> =
        Futures.immediateFuture(ResourceBuilders.Resources.Builder().setVersion("4").build())

    override fun onTileEnterEvent(requestParams:androidx.wear.tiles.EventBuilders.TileEnterEvent) {
        val current=monthValues(java.time.YearMonth.now().toString())
        val cache=getSharedPreferences("tile",0)
        if(current==null || current.received!=cache.getLong("rendered",-1L) ||
            System.currentTimeMillis()-current.received>900000L) requestTileRefresh(this)
    }

    override fun onTileRequest(requestParams:RequestBuilders.TileRequest):ListenableFuture<TileBuilders.Tile>{
        val today=LocalDate.now()
        val month=today.toString().take(7)
        val cache=getSharedPreferences("tile",0)
        val values=monthValues(month)
        val ready=values!=null
        cache.edit().putLong("rendered",values?.received ?: -1L).apply()
        val now=System.currentTimeMillis()
        runCatching {
        if(!ready){
            val app=applicationContext
            Wearable.getDataClient(app).getDataItems(android.net.Uri.parse("wear://*/spesen/ack/defaults"))
                .addOnSuccessListener { items ->
                    try {
                        for(item in items){
                            val map=com.google.android.gms.wearable.DataMapItem.fromDataItem(item).dataMap
                            val date=map.getString("date") ?: continue
                            if(date.take(7)!=month || !map.containsKey("minutes") || !map.containsKey("expenses")) continue
                            val previous=readObject(cache.getString("month",null))
                            if(previous.optLong("received")>=now) break
                            val snapshot=JSONObject().put("date",date).put("minutes",map.getDouble("minutes"))
                                .put("expenses",map.getDouble("expenses")).put("received",now)
                            cache.edit().putString("month",snapshot.toString()).apply()
                            requestTileRefresh(app)
                            break
                        }
                    } catch(e:Exception){android.util.Log.w("Spesen","Totals unavailable",e)} finally { items.release() }
                }
        }
        if((requestParams.currentState?.lastClickableId=="refresh" || now-cache.getLong("requested",0)>60000L) && (!ready || now-(values?.received ?: 0L)>900000L)){
            cache.edit().putLong("requested",now).apply()
            val req=PutDataMapRequest.create("/spesen/in/request")
            req.dataMap.putString("date",today.toString())
            req.dataMap.putLong("attempt",now)
            Wearable.getDataClient(this).putDataItem(req.asPutDataRequest().setUrgent())
        }
        }.onFailure { android.util.Log.w("Spesen","Request failed",it) }
        return renderMonth(today,values,requestParams.deviceConfiguration.screenWidthDp,applicationContext.packageName)
    }
    internal fun renderMonth(today:LocalDate,values:MonthValues?,width:Int,appId:String):ListenableFuture<TileBuilders.Tile>{
        val ready=values!=null
        val de=Locale.GERMANY
        val title=today.format(DateTimeFormatter.ofPattern("MMMM yyyy",de))
        val hours=values?.hoursText ?: "Monatswerte"
        val money=values?.moneyText ?: "Zum Laden tippen"
        val scale=(width/192f).coerceIn(0.82f,1.18f)
        fun text(value:String,size:Float,color:Int)=LayoutElementBuilders.Text.Builder()
            .setText(value).setFontStyle(LayoutElementBuilders.FontStyle.Builder()
                .setSize(sp(size*scale)).setColor(argb(color)).setWeight(LayoutElementBuilders.FONT_WEIGHT_BOLD).build()).build()
        fun gap(height:Float)=LayoutElementBuilders.Spacer.Builder().setHeight(dp(height*scale)).build()
        fun launch(id:String,activity:Class<*>):ModifiersBuilders.Clickable {
            val target=ActionBuilders.AndroidActivity.Builder().setPackageName(appId)
                .setClassName(activity.name).build()
            return ModifiersBuilders.Clickable.Builder().setId(id)
                .setOnClick(ActionBuilders.LaunchAction.Builder().setAndroidActivity(target).build()).build()
        }
        val click=launch("new_entry",TileEntryActivity::class.java)
        val summaryClick=if(ready) launch("open_app",MainActivity::class.java)
            else ModifiersBuilders.Clickable.Builder().setId("refresh")
                .setOnClick(ActionBuilders.LoadAction.Builder().build()).build()
        val white=0xFFFFFFFF.toInt()
        val button=LayoutElementBuilders.Box.Builder().setWidth(dp(132f*scale)).setHeight(dp(48f))
            .setModifiers(ModifiersBuilders.Modifiers.Builder().setClickable(click)
                .setBackground(ModifiersBuilders.Background.Builder().setColor(argb(0xFFCA2033.toInt()))
                    .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(22f)).build()).build()).build())
            .addContent(text("Eintrag erstellen",13f,white)).build()
        val content=LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .addContent(LayoutElementBuilders.Column.Builder()
                .setModifiers(ModifiersBuilders.Modifiers.Builder().setClickable(summaryClick).build())
                .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
                .addContent(text(title,12f,0xFFFF6875.toInt())).addContent(gap(3f))
                .addContent(text(hours,19f,white)).addContent(text(money,if(ready)22f else 13f,white)).build())
            .addContent(gap(5f)).addContent(button).build()
        val root=LayoutElementBuilders.Box.Builder().setWidth(DimensionBuilders.expand()).setHeight(DimensionBuilders.expand())
            .setModifiers(ModifiersBuilders.Modifiers.Builder().setBackground(ModifiersBuilders.Background.Builder()
                .setColor(argb(0xFF000000.toInt())).build()).build()).addContent(content).build()
        val layout=LayoutElementBuilders.Layout.Builder().setRoot(root).build()
        val timeline=TimelineBuilders.Timeline.Builder().addTimelineEntry(TimelineBuilders.TimelineEntry.Builder().setLayout(layout).build()).build()
        return Futures.immediateFuture(TileBuilders.Tile.Builder().setResourcesVersion("4")
            .setFreshnessIntervalMillis(if(ready)900000L else 60000L).setTileTimeline(timeline).build())
    }
}
