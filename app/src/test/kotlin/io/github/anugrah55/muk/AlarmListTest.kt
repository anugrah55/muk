package io.github.anugrah55.muk

import java.time.LocalDateTime
import org.junit.Assert.*
import org.junit.Test

class AlarmListTest {
    private val pkg = "com.sec.android.app.clockpackage"
    private val t = LocalDateTime.of(2026,12,22,6,30)
    private fun entry(hour: String = "6:30", period: String = "AM", enabled: Boolean = true, date: String = "Tue, Dec 22"): Screen {
        fun e(name: String, value: String, x: Int, checked: Boolean? = null) =
            Element(x,"View",value,"$pkg:id/$name",Box(x,5,x+10,30),owner=pkg,checked=checked)
        return Screen(pkg,"Clock",listOf(
            e("alarm_list_cardView","",1).copy(bounds=Box(0,0,200,200)),
            e("alarm_item_time",hour,2),
            e("alarm_item_ampm",period,15),
            e("alarm_list_alert_date",date,30),
            e("alarm_onoff_switch","",45,enabled)
        ),700,1024)
    }
    @Test fun timeDateAndSwitchMustShareACard() {
        assertTrue(entry().containsAlarm(t))
        assertFalse(entry(period="PM").containsAlarm(t))
        assertFalse(entry(hour="7:30").containsAlarm(t))
        assertFalse(entry(enabled=false).containsAlarm(t))
        assertFalse(entry(date="Tue, Dec 29").containsAlarm(t))
        val s = entry()
        assertFalse(s.copy(elements=s.elements.dropLast(1) + s.elements.last().copy(
            bounds=Box(12,205,24,240))).containsAlarm(t))
    }
}
