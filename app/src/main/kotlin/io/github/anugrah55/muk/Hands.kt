package io.github.anugrah55.muk

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo as Node
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction as A
import kotlinx.coroutines.*
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.math.abs

data class Outcome(
    val ok: Boolean, val note: String, val actionMs: Long = 0, val settleMs: Long = 0,
    val gated: Boolean = false, val handoff: Boolean = false, val issuedAt: Long? = null
)

class Hands(private val service: MukService) {
    private val settle = Settle(service.changes)
    val apps = Apps(service)
    private val observer get() = service.observer
    private val visuals get() = service.visuals

    // Exactly one policy check per fresh target. A decision never authorizes a second action.
    suspend fun run(
        action: Act, snapshot: Snapshot, mode: Mode, task: String,
        previewAlarm: Boolean = false, spoken: Boolean = false, approve: suspend (Check) -> Boolean = { false }
    ): Outcome {
        Tools.checked(action)
        if (service.locked) return Outcome(false, "Unlock the phone yourself first.", handoff = true)
        coroutineContext.ensureActive()
        val first = snapshot.screen
        val check = Guard.evaluate(action, first, mode, task)
        if (check.verdict == Verdict.HANDOFF) return Outcome(false, check.reason, handoff = true)
        val gated = check.verdict == Verdict.CONFIRM
        val recipient = if (action.tool == "whatsapp") {
            service.shortcuts.contacts.resolve(action["contact"], spoken) ?: return Outcome(false,
                "No contact selected. Nothing was sent. Check Contacts permission or try the saved name.", handoff = true)
        } else null
        val review = if (recipient != null) check.copy(reason = "Send on WhatsApp to " +
            recipient.name + " (" + recipient.number + ")\n“" + action["message"] + "”") else check
        if (gated && !approve(review)) return Outcome(false, "Cancelled", gated = true)
        coroutineContext.ensureActive()
        val inspect = gated && action.tool !in Tools.shortcuts
        val fresh = if (inspect || action.usesElement || action.tool in listOf("tap_xy", "swipe", "scroll")) observer.read() else snapshot
        val s = fresh.screen
        if (s.app != first.app || (gated && s.fingerprint != first.fingerprint) ||
            action.usesElement && (s.element(action.id)?.identity != first.element(action.id)?.identity ||
                s.element(action.id)?.window != first.element(action.id)?.window) ||
            Guard.evaluate(action, s, mode, task) != check) {
            return Outcome(false, "Screen changed. Recheck the target.", gated = gated)
        }
        if (service.locked) return Outcome(false, "Phone locked.", handoff = true)
        val element = s.element(action.id)
        val node = fresh.node(action.id)
        val b = element?.bounds
        if (b != null) service.pill.avoid(b.x, b.y)
        val before = service.changes.value
        val start = now()
        coroutineContext.ensureActive()
        val target = if (action.tool == "open_app") apps.find(action["name"]) else null
        val issue = if (action.tool == "open_app") now() else start
        coroutineContext.ensureActive()
        if (service.locked) return Outcome(false, "Phone locked.", handoff = true)
        val accepted = when (action.tool) {
            "tap" -> click(node!!, element!!, s, gated)
            "tap_xy" -> gesture(s, action.num("x"), action.num("y"))
            "swipe" -> gesture(s, action.num("x1"), action.num("y1"), action.num("x2"), action.num("y2"))
            "long_press" -> node!!.performAction(A.ACTION_LONG_CLICK.id).also {
                if (it) visuals.mark(b!!.x, b.y)
            }
            "type" -> node!!.performAction(A.ACTION_SET_TEXT.id, Bundle().apply {
                putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, action["text"])
            })
            "submit" -> node!!.performAction(A.ACTION_IME_ENTER.id)
            "set_value" -> adjust(node!!, element!!, action.num("value"), gated)
            "scroll" -> scroll(s, node, action["dir"])
            "open_app" -> target != null && apps.open(target)
            in Tools.shortcuts -> service.shortcuts.execute(action, recipient, previewAlarm)
            "back" -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            "home" -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            "recents" -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
            "notifications" -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            "quick_settings" -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
            "wait" -> { delay(action.num("ms").toLong()); true }
            "highlight" -> { visuals.highlight(b!!, action["note"], s.app); true }
            "ask_user", "done" -> true
            else -> false
        }
        val duration = now() - start
        coroutineContext.ensureActive()
        if (accepted) settle.after(action, before)
        val reached = !accepted || action.tool !in Tools.navigation || service.shortcuts.reached(action, target)
        val quiet = now() - (start + duration)
        if (action.tool == "open_app") DebugHooks.voice("launch lookupMs=" + (issue-start) +
            " dispatchMs=" + (start+duration-issue) + " verifyMs=" + quiet)
        val ok = accepted && reached && when (action.tool) {
            "type" -> node!!.refresh() && (node.text?.toString() == action["text"] ||
                element?.viewId?.endsWith("/numberpicker_input") == true &&
                    node.text?.toString()?.substringBefore(", ") == action["text"])
            "set_value" -> matches(node!!, action.num("value"))
            else -> true
        }
        val failure = when (action.tool) {
            "whatsapp" -> "I couldn't verify the conversation, draft and Send button. Check WhatsApp manually."
            "alarm" -> "Check Clock manually. The exact alarm could not be verified. No automatic retry."
            "timer" -> "Check the timer in Clock. No automatic retry."
            else -> if (accepted) "Could not verify the new value" else "No change or unsupported action"
        }
        return Outcome(ok, if (ok) "ok" else failure, duration, quiet, gated,
            !ok && action.tool in setOf("alarm", "timer", "whatsapp"), issue)
    }

    private suspend fun click(n: Node, element: Element, screen: Screen, gated: Boolean): Boolean {
        val b = element.bounds
        suspend fun attempt(node: Node): Boolean {
            coroutineContext.ensureActive()
            val stamp = service.changes.value
            if (!node.performAction(A.ACTION_CLICK.id)) return false
            visuals.mark(b.x, b.y)
            return settle.changed(stamp, if (gated) 650L else 230L) ||
                observer.read().screen.fingerprint != screen.fingerprint
        }
        if (attempt(n)) return true
        // An outward-facing action must never be repeated on an ambiguous result.
        if (gated) return false
        val parent = generateSequence(n.parent) { it.parent }.take(10).firstOrNull { it.isClickable && it.isEnabled }
        if (parent != null) {
            val ancestor = listOf(parent.text, parent.contentDescription, parent.viewIdResourceName).joinToString(" ")
            val proxy = element.copy(context = element.context + " " + ancestor)
            val verify = screen.copy(elements = listOf(proxy))
            if (Guard.evaluate(Act("tap", "id" to proxy.id), verify, Mode.ACT, "").verdict != Verdict.ALLOW) return false
            if (attempt(parent)) return true
        }
        val last = observer.read().screen
        if (last.app != screen.app || last.element(element.id) != element) return false
        val stamp = service.changes.value
        return stroke(b.x, b.y) && (settle.changed(stamp, 290) || observer.read().screen.fingerprint != screen.fingerprint)
    }

    private fun matches(n: Node, percent: Int): Boolean {
        if (!n.refresh()) return false
        val r = n.rangeInfo ?: return false
        return r.max > r.min && abs(100f * (r.current - r.min) / (r.max - r.min) - percent) <= 3
    }

    private suspend fun adjust(n: Node, element: Element, percent: Int, gated: Boolean): Boolean {
        val r = element.progress ?: return false
        if (r.max <= r.min) return false
        if (matches(n, percent)) return true
        val stamp = service.changes.value
        val accepted = n.performAction(A.ACTION_SET_PROGRESS.id, Bundle().apply {
            putFloat(Node.ACTION_ARGUMENT_PROGRESS_VALUE, r.min + (r.max - r.min) * percent / 100f)
        })
        if (accepted) {
            settle.changed(stamp, 160)
            if (matches(n, percent)) return true
        }
        if (gated || !n.refresh()) return false
        val b = element.bounds
        val inset = minOf(b.height / 2, b.width / 12)
        val width = b.width - 2 * inset
        val start = b.left + inset + (width * (r.current - r.min) / (r.max - r.min)).toInt()
        val end = b.left + inset + width * percent / 100
        return stroke(start, b.y, end, b.y, 190)
    }

    private suspend fun scroll(s: Screen, n: Node?, direction: String): Boolean {
        val a = when (direction) {
            "up" -> A.ACTION_SCROLL_UP
            "left" -> A.ACTION_SCROLL_LEFT
            "right" -> A.ACTION_SCROLL_RIGHT
            else -> A.ACTION_SCROLL_DOWN
        }
        if (n != null) {
            if (n.performAction(a.id)) return true
            val forward = direction in listOf("down", "right")
            val fallback = if (forward) A.ACTION_SCROLL_FORWARD else A.ACTION_SCROLL_BACKWARD
            return n.performAction(fallback.id)
        }
        return when (direction) {
            "up" -> gesture(s, 500, 300, 500, 770)
            "left" -> gesture(s, 180, 500, 820, 500)
            "right" -> gesture(s, 820, 500, 180, 500)
            else -> gesture(s, 500, 770, 500, 300)
        }
    }

    private suspend fun gesture(s: Screen, x: Int, y: Int, endX: Int = x, endY: Int = y): Boolean {
        fun px(q: Int) = (s.width - 1) * q / 1000
        fun py(q: Int) = (s.height - 1) * q / 1000
        return stroke(px(x), py(y), px(endX), py(endY), if (x == endX && y == endY) 60 else 215)
    }

    private suspend fun stroke(x: Int, y: Int, x2: Int = x, y2: Int = y, ms: Long = 65): Boolean {
        coroutineContext.ensureActive()
        service.pill.avoid(x, y)
        val path = Path().apply {
            moveTo(x.toFloat(), y.toFloat())
            if (x != x2 || y != y2) lineTo(x2.toFloat(), y2.toFloat())
        }
        val gesture = GestureDescription.Builder().addStroke(
            GestureDescription.StrokeDescription(path, 0, ms.coerceIn(30, 270))
        ).build()
        val success = withTimeoutOrNull(650) {
            suspendCancellableCoroutine { cont ->
                val callback = object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }
                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                }
                if (!service.dispatchGesture(gesture, callback, null) && cont.isActive) cont.resume(false)
            }
        } ?: false
        if (success) visuals.mark(x2, y2, x, y)
        return success
    }
}
