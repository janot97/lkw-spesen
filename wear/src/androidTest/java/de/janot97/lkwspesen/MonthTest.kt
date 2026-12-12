package de.janot97.lkwspesen

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.Assert.*
import java.time.LocalDate

class MonthTest {
    @Test fun formDataReachesTile(){
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val watch=ctx.getSharedPreferences("watch",0)
        val cache=ctx.getSharedPreferences("tile",0)
        val date=LocalDate.of(2026,12,12)
        val m="2026-12"
        cache.edit().clear().commit()
        watch.edit().putString("defaults","""{"date":"2026-12-12","minutes":9870,"expenses":364,"received":10}""").commit()
        val values=ctx.monthValues(m)!!
        assertEquals("164,50 Std.",values.hoursText)
        assertEquals("364,00 €",values.moneyText)
        assertNull(ctx.monthValues("2027-01"))
        val tile=SpesenTile().renderMonth(date,values,227,ctx.packageName).get()
        val layout=tile.tileTimeline!!.timelineEntries.first().layout!!.root.toString()
        assertTrue(layout,layout.contains(values.hoursText)&&layout.contains(values.moneyText))
        cache.edit().putString("month","""{"date":"2026-12-15","minutes":0,"expenses":0,"received":15}""").commit()
        assertEquals("0,00 €",ctx.monthValues(m)!!.moneyText)
        cache.edit().putString("month","invalid").commit()
        assertEquals(values,ctx.monthValues(m))
    }
}