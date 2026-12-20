package io.github.anugrah55.muk

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

class MukService : AccessibilityService() {
    companion object {
        val connected = MutableStateFlow<MukService?>(null)
    }

    val locked get() = getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val observer = Observer(this)
    val visuals by lazy { Visuals(this) }
    val consent by lazy { Consent(this) }
    val hands by lazy { Hands(this) }
    val pill by lazy { Pill(this) }
    val changes = MutableStateFlow(0L)
    private val notification by lazy { RunNotification(this) }
    private val loop by lazy { AgentLoop(this) }
    private var job: Job? = null
    private var current: RunReport? = null
    val lastReport = MutableStateFlow<RunReport?>(null)
    val running get() = job?.isActive == true

    override fun onServiceConnected() {
        super.onServiceConnected()
        connected.value = this
        DebugHooks.connect(this)
        notification.hide()
        pill.idle()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.packageName?.toString() == packageName) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (locked) {
                if (running) stop("lock")
                pill.remove()
                return
            }
            observer.windowChanged(event.packageName?.toString().orEmpty(), event.className?.toString().orEmpty())
        }
        changes.value = SystemClock.elapsedRealtimeNanos()
    }

    fun startPreferred() {
        if (muk.prefs.getBoolean("preferVoice", false)) listen() else pill.input()
    }
    fun listen() = pill.input()

    fun begin(options: RunOptions, fromInput: Boolean = false) {
        if (running || consent.waiting || options.task.isBlank() || locked) return
        if (!muk.prefs.getBoolean("ready", false) || muk.providers.active().isEmpty()) {
            pill.status("Setup needed", "Open .muk to finish setup.", true)
            return
        }
        val report = RunReport(options.copy(
            task = options.task.trim().take(2000),
            stepByStep = !options.eval && muk.prefs.getBoolean("steps", false)
        ))
        current = report
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                visuals.clear()
                notification.show()
                if (fromInput) {
                    val before = changes.value
                    withTimeoutOrNull(420L) { changes.first { it != before } }
                }
                loop.run(report) { state, caption ->
                    if (current === report) pill.status(state, caption)
                }
            } catch (e: CancellationException) {
                if (report.status == "running") report.finish("cancelled", "Stopped")
                throw e
            } catch (e: ModelFailure) {
                report.finish("provider", e.explanation)
            } catch (e: Exception) {
                report.finish("error", "Stopped safely (" + e.javaClass.simpleName + "). Please try again.")
                DebugHooks.error(e)
            } finally {
                if (current === report) {
                    current = null
                    notification.hide()
                    if (report.status == "cancelled" || locked) pill.idle()
                    else pill.status(when (report.status) {
                        "done", "confirmed" -> "Done"
                        "gate" -> "Stopped at confirmation"
                        else -> "Your turn"
                    }, report.summary, true)
                }
                lastReport.value = report
                DebugHooks.report(report)
            }
        }
        job?.start()
    }

    fun stop(source: String) {
        val started = now()
        val wasActive = running || consent.waiting
        job?.cancel()
        consent.answer(false)
        DebugHooks.stop()
        visuals.clear()
        notification.hide()
        if (!locked) pill.idle() else pill.remove()
        if (wasActive) DebugHooks.stopped(source, now() - started)
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && event.action == KeyEvent.ACTION_DOWN &&
            (running || consent.waiting)) {
            stop("volume")
            return true
        }
        return super.onKeyEvent(event)
    }

    override fun onInterrupt() = stop("interrupt")
    private fun shutdown() {
        if (connected.value === this) connected.value = null
        scope.cancel()
        notification.hide()
        visuals.clear()
        pill.remove()
    }
    override fun onUnbind(intent: Intent?): Boolean {
        shutdown()
        return super.onUnbind(intent)
    }
    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }
}
