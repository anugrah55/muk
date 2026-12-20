package io.github.anugrah55.muk

import kotlinx.coroutines.*
import kotlin.coroutines.coroutineContext

data class RunOptions(
    val task: String, val eval: Boolean = false, val vision: String = "auto",
    val started: Long = now(), val mode: Mode = Guard.mode(task),
    val stepByStep: Boolean = false, val preferences: String = "", val spoken: Boolean = false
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
    private val brain get() = service.muk.brain

    suspend fun run(report: RunReport, caption: (String, String) -> Unit) {
        val o = report.options
        val history = mutableListOf<String>()
        val repeats = Repetition()
        val task = o.task
        if (Guard.secretText(task)) {
            report.finish("handoff", "Keep passwords, verification codes and card details private. Please do this part yourself.")
            return
        }
        var rounds = 0
        while (report.steps.size < 25 && ++rounds <= 25 && report.status == "running") {
            coroutineContext.ensureActive()
            caption("Thinking", "Reading the screen")
            if (service.locked) { report.finish("handoff", "Please unlock your phone."); return }
            val base = report.warmScreen?.takeIf { rounds == 1 } ?: service.observer.read()
            report.warmScreen = null
            val s = base.screen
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
            brain.plan(prompt, attempts = report.requests) { a ->
                coroutineContext.ensureActive()
                if (report.status != "running" || report.steps.size >= 25) return@plan false
                val screen = snapshot.screen
                if (a.usesElement && (screen.app != s.app ||
                        screen.element(a.id)?.identity != s.element(a.id)?.identity)) {
                    history += "Screen changed. Observe before using a new id."
                    return@plan false
                }
                if (repeats.repeated(screen, a)) {
                    report.finish("loop", "The same action kept returning to this screen. Please take over.")
                    return@plan false
                }
                if (a.tool == "done" || a.tool == "ask_user") {
                    report.finish(if (a.tool == "done") "done" else "ask",
                        a["summary"].ifEmpty { a["question"] })
                    return@plan false
                }
                if (a.tool !in Tools.formats || a.tool in Tools.shortcuts || a.tool == "screenshot") {
                    history += "Unsupported tool. Try an available control."
                    return@plan false
                }
                val check = Guard.evaluate(a, screen, o.mode, task)
                if (check.verdict == Verdict.HANDOFF) {
                    report.finish("handoff", check.reason)
                    return@plan false
                }
                if (check.verdict == Verdict.CONFIRM) {
                    report.gates++
                    if (o.eval) {
                        report.finish("gate", "Stopped before confirmation")
                        return@plan false
                    }
                }
                val description = a.label() + (screen.element(a.id)?.label?.let { " · " + it.take(100) } ?: "")
                if (o.stepByStep && check.verdict == Verdict.ALLOW && !o.eval) {
                    caption("Waiting for you", description)
                    val shownAt = now()
                    val accepted = service.confirm(description, false, o.spoken)
                    report.confirmationMs += now() - shownAt
                    if (!accepted) { report.finish("cancelled", "Cancelled"); return@plan false }
                }
                caption(a.label(), screen.element(a.id)?.label.orEmpty().take(80))
                val issued = now()
                val result = service.hands.run(a, snapshot, o.mode, task) { gate ->
                    if (o.eval) return@run false
                    caption("Waiting for you", "Review the action")
                    val shownAt = now()
                    val yes = service.confirm(gate.reason, true, o.spoken)
                    report.confirmationMs += now() - shownAt
                    yes
                }
                if (!result.ok && result.gated) {
                    report.finish("cancelled", "Cancelled or the screen changed. No retry.")
                    return@plan false
                }
                if (result.ok && a.tool != "wait" && report.firstAction == null) report.firstAction = issued
                report.steps += StepTiming(a.tool, result.actionMs, result.settleMs, result.ok)
                history += a.label() + " → " + result.note
                if (result.handoff) { report.finish("handoff", result.note); return@plan false }
                if (a.tool == "highlight" && result.ok) {
                    report.finish("done", a["note"])
                    return@plan false
                }
                if (result.gated) {
                    report.finish("confirmed", "Confirmed action performed. Check the result on screen.")
                    return@plan false
                }
                if (!result.ok || a.tool in Tools.navigation) return@plan false
                snapshot = service.observer.read()
                snapshot.screen.app == s.app
            }
        }
        if (report.status == "running") report.finish("limit", "Stopped after 25 steps. Please take over.")
    }
}
