package io.github.anugrah55.muk

import kotlinx.coroutines.*
import kotlin.coroutines.coroutineContext

data class RunOptions(
    val task: String, val eval: Boolean = false, val vision: String = "auto",
    val started: Long = now(), val mode: Mode = Guard.mode(task),
    val stepByStep: Boolean = false, val preferences: String = "", val spoken: Boolean = false,
    val previewAlarm: Boolean = false, val cloud: Boolean = false
)
data class StepTiming(val tool: String, val actionMs: Long, val settleMs: Long, val ok: Boolean)
class RunReport(val options: RunOptions) {
    val steps = mutableListOf<StepTiming>()
    val requests = mutableListOf<ModelTiming>()
    var status = "running"
    var summary = ""
    var firstAction: Long? = null
    var total = 0L
    var gates = 0
    var replay = false
    var shortcut = false
    var confirmationMs = 0L
    var warmScreen: Snapshot? = null
    val firstMs get() = firstAction?.let { (it - options.started).coerceAtLeast(0) }
    val requestMs get() = requests.firstOrNull()?.let { (it.sentAt - options.started).coerceAtLeast(0) }
    fun finish(result: String, message: String) {
        status = result
        summary = message
        total = now() - options.started
    }
}

class Repetition {
    private val uses = mutableMapOf<Pair<Int, Act>, Int>()
    fun repeated(s: Screen, a: Act): Boolean {
        val key = s.fingerprint to a
        val times = uses.getOrDefault(key, 0) + 1
        uses[key] = times
        return times >= 3
    }
}

class AgentLoop(private val service: MukService) {
    suspend fun run(report: RunReport, caption: (String, String) -> Unit) =
        Session(report, caption).execute()

    private inner class Session(val report: RunReport, val caption: (String, String) -> Unit) {
        private val o = report.options
        private val task = o.task
        private val history = mutableListOf<String>()
        private val repeats = Repetition()
        private val running get() = report.status == "running" && report.steps.size < 25

        suspend fun execute() {
            if (Guard.secretText(task)) {
                report.finish("handoff", "Keep passwords, verification codes and card details private. Please do this part yourself.")
                return
            }
            val local = FastPath.parse(task, o.preferences)?.takeIf {
                !o.cloud || it.tool in setOf("whatsapp", "dial", "alarm", "timer")
            }
            var rounds = 0
            while (running && ++rounds <= 25) {
                coroutineContext.ensureActive()
                caption("Thinking", "Reading the screen")
                if (service.locked) { report.finish("handoff", "Please unlock your phone."); return }
                val base = report.warmScreen?.takeIf { rounds == 1 } ?: service.observer.read()
                report.warmScreen = null
                val s = base.screen
                if (local != null && rounds == 1) {
                    report.shortcut = true
                    step(local, base)
                    if (running) {
                        val result = report.steps.lastOrNull()
                        if (result?.ok == true) report.finish("done", completion(local))
                        else report.finish("handoff", "Couldn't verify that shortcut. Check the target app.")
                    }
                    return
                }
                if (s.app.isEmpty() && history.isNotEmpty()) {
                    report.finish("handoff", "Android has hidden this screen. Open the target page manually.")
                    return
                }
                if (s.hasSecret || Guard.sensitiveApp(s.app)) {
                    report.finish("handoff", "A protected screen is open. Continue manually.")
                    return
                }
                val prompt = Planner.prompt(task, o.mode, s, history, o.preferences)
                caption("Thinking", "Choosing the next step")
                var snapshot = base
                service.muk.brain.plan(prompt, attempts = report.requests) { a ->
                    val screen = snapshot.screen
                    if (a.usesElement && (screen.app != s.app ||
                            screen.element(a.id)?.identity != s.element(a.id)?.identity)) {
                        history += "Screen changed. Observe before using a new id."
                        return@plan false
                    }
                    if (!step(a, snapshot) || !running) return@plan false
                    snapshot = service.observer.read()
                    snapshot.screen.app == s.app && !snapshot.screen.hasSecret
                }
            }
            if (report.status == "running") report.finish("limit", "Stopped after 25 steps. Please take over.")
        }

        private fun completion(a: Act) = when (a.tool) {
            "alarm" -> if (o.previewAlarm) "Verified the date and time. Left unsaved."
                else "Alarm requested for %02d:%02d".format(a.num("hour"), a.num("minute")) +
                    if (a["tomorrow"].toBoolean()) " tomorrow." else "."
            "timer" -> "Requested a timer for " + a["seconds"] + " seconds."
            "settings" -> "Opened " + a["page"].replace('_', ' ') + " settings."
            "open_app" -> "Opened " + a["name"] + "."
            "youtube", "maps", "play_store" -> "Opened search for “" + a["query"] + "”."
            else -> "Done."
        }

        // All action sources, including local shortcuts, enter through this policy boundary.
        // False stops consumption of the current streamed batch immediately.
        private suspend fun step(a: Act, snapshot: Snapshot): Boolean {
            coroutineContext.ensureActive()
            if (!running) return false
            val screen = snapshot.screen
            if (repeats.repeated(screen, a)) {
                report.finish("loop", "The same action kept returning to this screen. Please take over.")
                return false
            }
            if (a.tool == "done" || a.tool == "ask_user") {
                report.finish(if (a.tool == "done") "done" else "ask",
                    a["summary"].ifEmpty { a["question"] })
                return false
            }
            if (a.tool !in Tools.formats || a.tool == "screenshot") {
                history += "Unsupported tool. Try an available control."
                return false
            }
            val check = Guard.evaluate(a, screen, o.mode, task)
            if (check.verdict == Verdict.HANDOFF) {
                report.finish("handoff", check.reason)
                return false
            }
            if (check.verdict == Verdict.CONFIRM) {
                report.gates++
                if (o.eval) {
                    report.finish("gate", "Stopped before confirmation")
                    return false
                }
            }
            val description = a.label() + (screen.element(a.id)?.label?.let { " · " + it.take(100) } ?: "")
            if (o.stepByStep && check.verdict == Verdict.ALLOW && !o.eval) {
                caption("Waiting for you", description)
                if (!review(description, false)) {
                    report.finish("cancelled", "Cancelled")
                    return false
                }
            }
            caption(a.label(), screen.element(a.id)?.label.orEmpty().take(80))
            val result = service.hands.run(a, snapshot, o.mode, task, o.previewAlarm) { gate ->
                if (o.eval) false else {
                    caption("Waiting for you", "Review the action")
                    review(gate.reason, true)
                }
            }
            if (result.ok && a.tool != "wait" && report.firstAction == null) report.firstAction = result.issuedAt
            report.steps += StepTiming(a.tool, result.actionMs, result.settleMs, result.ok)
            history += a.label() + " → " + result.note
            if (result.handoff) { report.finish("handoff", result.note); return false }
            if (!result.ok && result.gated) {
                report.finish("cancelled", "Cancelled or the screen changed. No retry.")
                return false
            }
            if (a.tool == "highlight" && result.ok) {
                report.finish("done", a["note"])
                return false
            }
            if (result.gated) {
                report.finish("confirmed", "Confirmed action performed. Check the result on screen.")
                return false
            }
            if (result.ok && a.tool in setOf("alarm", "timer")) {
                report.finish("done", completion(a))
                return false
            }
            return result.ok && a.tool !in Tools.navigation
        }

        private suspend fun review(message: String, sensitive: Boolean): Boolean {
            val shownAt = now()
            return try { service.confirm(message, sensitive, o.spoken) }
            finally { report.confirmationMs += now() - shownAt }
        }
    }
}
