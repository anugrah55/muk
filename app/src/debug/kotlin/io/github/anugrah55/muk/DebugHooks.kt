package io.github.anugrah55.muk

import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

object DebugHooks {
    internal var turns: TurnSource? = null
    @androidx.compose.runtime.Composable fun Panel() = DebugPanel.Controls()
    fun stop() = DebugPanel.cancel()
    fun event(message: String) { Log.i("MukStep", message) }
    fun voice(message: String) { Log.i("MukVoice", message) }
    suspend fun hold(service: MukService, report: RunReport): Boolean {
        if (!report.options.eval) return false
        if (report.options.task == "__picker_probe__") {
            val index = RecipientIndex(listOf(Recipient("Asha Rao","+12025550101"),
                Recipient("Asha Shah","+12025550102"), Recipient("Ravi", "+12025550103")))
            val picked = RecipientPicker(service).choose(index,"Aasha",emptyList())
            // This fixture cannot resolve real contacts, start an app or send anything.
            val ok = picked != null && index.contains(picked)
            report.finish(if (ok) "done" else "cancelled", if (ok) "Test contact picked." else "No contact picked.")
            return true
        }
        if (report.options.task != "__stop_probe__") return false
        service.pill.status("Stop test", "No actions will run")
        delay(45000)
        report.finish("timeout", "Stop test timed out")
        return true
    }
    fun error(e: Exception) { Log.e("MukEval", e.javaClass.simpleName + " at " + e.stackTrace.firstOrNull()) }
    fun report(report: RunReport) {
        val tag = if (report.options.ticket.isNotEmpty()) " ticket=" + report.options.ticket else ""
        report.parts.forEach { part ->
            Log.i("MukTiming", "part=" + part.index + "/" + report.partCount + " state=" + part.status +
                " durationMs=" + part.durationMs + " steps=" + part.steps + " requests=" + part.requests +
                " replay=" + part.replayed + tag)
        }
        report.steps.forEachIndexed { i, t ->
            Log.i("MukTiming", "step=$i tool=" + t.tool + " ok=" + t.ok + " actionMs=" + t.actionMs + " settleMs=" + t.settleMs + tag)
        }
        for (r in report.requests) {
            Log.i("MukTiming", "provider=" + r.provider + " sentMs=" + (r.sentAt - report.options.started) +
                " image=" + r.image + " ttftMs=" + r.firstMs + " modelMs=" + r.totalMs + " actions=" + r.actions + " status=" + r.status + tag)
        }
        Log.i("MukEval", "RESULT status=" + report.status + " steps=" + report.steps.size +
            " requests=" + report.requests.size + " firstMs=" + report.firstMs +
            " totalMs=" + report.total + " gates=" + report.gates + " replay=" + report.replay +
            " miss=" + report.memoryMiss + " images=" + report.images + " noImage=" + report.imageUnavailable +
            " reads=" + report.reads + " observeMs=" + report.observeMs + " warm=" + report.usedWarmScreen +
            " shortcut=" + report.shortcut + " confirmMs=" + report.confirmationMs +
            " eval=" + report.options.eval + " mode=" + report.options.mode + tag)
    }
    fun stopped(source: String, ms: Long) { Log.i("MukEval", "STOP source=$source haltMs=$ms") }

    @OptIn(FlowPreview::class)
    fun connect(service: MukService) {
        Log.i("MukProbe", "service connected")
        service.scope.launch {
            var previous: Int? = null
            service.changes.debounce(100).collect {
                try {
                    val s = service.observer.read().screen
                    if (s.fingerprint != previous && s.app.isNotBlank()) {
                        previous = s.fingerprint
                        Log.d("MukTree", s.app + " " + s.activity + " elements=" + s.elements.size)
                        s.elements.forEach { e -> Log.d("MukTree", e.line()) }
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { Log.d("MukProbe", e.javaClass.simpleName) }
            }
        }
    }
}
