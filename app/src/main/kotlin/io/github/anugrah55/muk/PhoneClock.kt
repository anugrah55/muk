package io.github.anugrah55.muk

import android.app.AlarmManager
import android.content.Intent
import android.os.Bundle
import android.provider.AlarmClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction as A
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.coroutines.coroutineContext

data class AlarmTarget(val whenLocal: LocalDateTime, val needsDate: Boolean) {
    companion object {
        fun forTask(a: Act, now: LocalDateTime): AlarmTarget {
            val time = LocalTime.of(a.num("hour"), a.num("minute"))
            val stillToday = time.isAfter(now.toLocalTime())
            val tomorrow = a["tomorrow"] == "true"
            val day = if (tomorrow || !stillToday) now.toLocalDate().plusDays(1) else now.toLocalDate()
            return AlarmTarget(day.atTime(time), stillToday && tomorrow)
        }
    }
}

/**
 * ACTION_SET_ALARM does not encode a one-off date. EXTRA_DAYS would make a recurring alarm.
 * When tomorrow isn't the next occurrence we need a verified one-off calendar selection.
 */
class PhoneClock(private val service: MukService) {
    private val samsung = "com.sec.android.app.clockpackage"
    private val apps get() = service.hands.apps

    suspend fun alarm(a: Act, preview: Boolean): Boolean {
        val target = AlarmTarget.forTask(a, LocalDateTime.now())
        val time = target.whenLocal
        val zone = ZoneId.systemDefault()
        if (zone.rules.getValidOffsets(time).size != 1) return false
        val stamp = time.atZone(zone).toInstant().toEpochMilli()
        val alarms = service.getSystemService(AlarmManager::class.java)
        if (!preview && alarms.nextAlarmClock?.triggerTime == stamp) return true
        // Suppress a rapid duplicate when another earlier alarm hides this one from AlarmManager.
        val last = service.muk.prefs.getLong("alarmAt", 0)
        if (!preview && last == stamp && System.currentTimeMillis() - service.muk.prefs.getLong("alarmIssued", 0) in 0..120000) {
            apps.launch(Intent(AlarmClock.ACTION_SHOW_ALARMS))
            return false
        }
        coroutineContext.ensureActive()
        val accepted = if (target.needsDate || preview) {
            if (a["label"].isNotBlank() || !a["tomorrow"].toBoolean()) return false
            withTimeoutOrNull(4600) { calendar(time, preview) } ?: false
        } else {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, time.hour)
                .putExtra(AlarmClock.EXTRA_MINUTES, time.minute)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            a["label"].takeIf { it.isNotEmpty() }?.let { intent.putExtra(AlarmClock.EXTRA_MESSAGE, it) }
            apps.launch(intent)
        }
        if (accepted && !preview) service.muk.prefs.edit().putLong("alarmAt", stamp)
            .putLong("alarmIssued", System.currentTimeMillis()).apply()
        return accepted
    }

    private fun Element.isField(id: String) = owner == samsung && viewId == "$samsung:id/$id"
    private fun Screen.field(id: String) = elements.singleOrNull { it.isField(id) && it.enabled }
    private fun Screen.digit(part: String) = elements.singleOrNull {
        it.isField("numberpicker_input") && it.label.endsWith(", $part") && it.editable && it.enabled
    }
    private fun Screen.value(part: String) = digit(part)?.label?.substringBefore(',')?.toIntOrNull()
    private fun Screen.period() = elements.singleOrNull {
        it.isField("numberpicker_input") && it.label in setOf("AM", "PM")
    }?.label

    private suspend fun await(check: (Screen) -> Boolean): Snapshot? = withTimeoutOrNull(1550) {
        var found: Snapshot? = null
        while (found == null) {
            ensureActive()
            if (service.locked) return@withTimeoutOrNull null
            val tick = service.changes.value
            val snap = service.observer.read()
            val screen = snap.screen
            if (screen.app == samsung && !screen.hasSecret && check(screen)) found = snap
            else withTimeoutOrNull(180) { service.changes.first { it != tick } }
        }
        found
    }

    private suspend fun press(snap: Snapshot, e: Element?): Boolean {
        if (e == null || e.owner != samsung || !e.enabled || (!e.clickable && e.role != "View")) return false
        val node = snap.node(e.id) ?: return false
        service.pill.avoid(e.bounds.x, e.bounds.y)
        coroutineContext.ensureActive()
        if (service.locked || service.rootInActiveWindow?.packageName?.toString() != samsung ||
            !node.refresh() || !node.isEnabled || node.viewIdResourceName.orEmpty() != e.viewId) return false
        DebugHooks.event("Clock press " + e.viewId.substringAfterLast('/'))
        return node.performAction(A.ACTION_CLICK.id).also {
            if (it) service.visuals.mark(e.bounds.x, e.bounds.y)
        }
    }

    private suspend fun change(part: String, value: Int): Boolean {
        DebugHooks.event("Clock checking $part")
        val base = await { it.digit(part) != null } ?: return false
        if (base.screen.value(part) == value) return true
        if (base.screen.digit(part)?.focused != true && !press(base, base.screen.digit(part))) return false
        DebugHooks.event("Clock editing $part")
        val edit = await { it.digit(part)?.focused == true } ?: return false
        val node = edit.node(edit.screen.digit(part)?.id) ?: return false
        coroutineContext.ensureActive()
        if (!node.refresh() || !node.isFocused || !node.isEditable || service.locked) return false
        DebugHooks.event("Clock entering $part")
        val text = value.toString().padStart(2, '0')
        if (!node.performAction(A.ACTION_SET_TEXT.id, Bundle().apply {
                putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            })) return false
        return await { it.value(part) == value } != null
    }

    private suspend fun calendar(time: LocalDateTime, preview: Boolean): Boolean {
        val edit = Intent(AlarmClock.ACTION_SET_ALARM).setPackage(samsung)
        if (!apps.launch(edit)) return false
        DebugHooks.event("Clock editor requested")
        val editor = await { it.field("alarm_datepicker") != null && it.value("Hour") != null } ?: return false
        DebugHooks.event("Clock editor visible")
        val period = if (time.hour >= 12) "PM" else "AM"
        val twelveHour = editor.screen.period() != null
        val hour = if (twelveHour) (time.hour + 11) % 12 + 1 else time.hour
        if (!change("Hour", hour) || !change("Minute", time.minute)) return false
        if (twelveHour) {
            val current = await { it.period() != null } ?: return false
            if (current.screen.period() != period && !press(current, current.screen.elements.singleOrNull {
                    it.role == "Button" && it.label == period && it.clickable
                })) return false
        }
        fun Screen.matchesTime() = value("Hour") == hour && value("Minute") == time.minute &&
            (!twelveHour || period() == period)
        val ready = await { it.matchesTime() && it.field("alarm_datepicker") != null } ?: return false
        val date = time.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.ENGLISH))
        val abbreviated = time.format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH))
        fun Screen.matchesDate() = field("noti_alarm_time")?.label?.contains("Tomorrow-$abbreviated") == true
        if (!ready.screen.matchesDate()) {
            if (!press(ready, ready.screen.field("alarm_datepicker"))) return false
            fun Screen.day() = elements.singleOrNull { it.owner == samsung && it.role == "View" && it.label == date }
            val picker = await { it.day() != null } ?: return false
            if (!press(picker, picker.screen.day())) return false
            val selected = await { it.day()?.checked == true || it.matchesDate() } ?: return false
            if (!selected.screen.matchesDate()) {
                val done = selected.screen.elements.singleOrNull {
                    it.owner == samsung && it.viewId.endsWith(":id/button1") && it.label == "Done" && it.clickable
                }
                if (!press(selected, done)) return false
            }
        }
        val verified = await { it.matchesTime() && it.matchesDate() &&
            (0..6).all { day -> it.field("repeat_$day")?.checked == false } &&
            it.field("menu_done")?.label == "Save"
        } ?: return false
        DebugHooks.event("Clock one-time date and time verified")
        if (preview) return true
        if (LocalDateTime.now().toLocalDate().plusDays(1) != time.toLocalDate()) return false
        // Only the exact requested reversible local alarm may pass this point. Never retry Save.
        return press(verified, verified.screen.field("menu_done"))
    }
}
