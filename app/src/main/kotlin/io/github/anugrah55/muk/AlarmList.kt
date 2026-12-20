package io.github.anugrah55.muk

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** All evidence must come from one visible card, not a matching time on a different alarm. */
fun Screen.containsAlarm(time: LocalDateTime): Boolean {
    if (app != "com.sec.android.app.clockpackage") return false
    val date = time.format(DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH))
    val longDate = time.format(DateTimeFormatter.ofPattern("MMMM d", Locale.ENGLISH))
    val period = if (time.hour >= 12) "PM" else "AM"
    return elements.filter { it.viewId.endsWith("/alarm_list_cardView") && it.owner == app }.any { card ->
        val children = elements.filter {
            it.owner == app && it.window == card.window && card.bounds.contains(it.bounds.x,it.bounds.y)
        }
        fun field(name: String) = children.singleOrNull { it.viewId == "$app:id/$name" }
        val ampm = field("alarm_item_ampm")?.label.orEmpty()
        val format = if (ampm.isEmpty()) "H:mm" else "h:mm"
        val expected = time.format(DateTimeFormatter.ofPattern(format,Locale.ENGLISH))
        val clock = field("alarm_item_time")?.label?.substringBefore(" · ")?.trim()?.trimStart('0')
        val day = field("alarm_list_alert_date")?.label.orEmpty()
        val rightDate = listOf(date,longDate).any { Regex(Regex.escape(it) + """(?!\d)""").containsMatchIn(day) }
        clock == expected.trimStart('0') && (ampm.isEmpty() || ampm.startsWith(period)) && rightDate &&
            field("alarm_onoff_switch")?.checked == true
    }
}
