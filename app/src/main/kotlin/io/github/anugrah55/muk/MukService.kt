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
    val vision by lazy { Vision(this) }
    val consent by lazy { Consent(this) }
    val voice by lazy { Voice(this) }
    private var preparing: Job? = null
    private var warmConnection: okhttp3.Call? = null
    private var warmSnapshot: Pair<Long, Snapshot>? = null
    val hands by lazy { Hands(this) }
    val shortcuts by lazy { Shortcuts(this) }
    val pill by lazy { Pill(this) }
    val changes = MutableStateFlow(0L)
    private val notification by lazy { RunNotification(this) }
    private val loop by lazy { AgentLoop(this) }
    private var job: Job? = null
    private var current: RunReport? = null
    private var captionDraft: String? = null
    val lastReport = MutableStateFlow<RunReport?>(null)
    val running get() = job?.isActive == true || voice.listening

    override fun onServiceConnected() {
        super.onServiceConnected()
        connected.value = this
        DebugHooks.connect(this)
        scope.launch {
            try { hands.apps.prepare() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { DebugHooks.error(e) }
        }
        scope.launch {
            try { muk.library.voiceNames() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { DebugHooks.error(e) }
        }
        notification.hide()
        pill.idle()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.packageName?.toString() == packageName) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (locked) {
                if (running) stop("lock")
                visuals.clear()
                pill.remove()
                return
            }
            visuals.windowChanged(event.packageName?.toString().orEmpty())
            pill.restoreAfterUnlock()
            observer.windowChanged(event.packageName?.toString().orEmpty(), event.className?.toString().orEmpty())
        }
        changes.value = SystemClock.elapsedRealtimeNanos()
    }

    fun startPreferred() {
        if (muk.prefs.getBoolean("preferVoice", false)) listen() else pill.input()
    }
    fun listen(repeating: Boolean = false) {
        if (running || locked || !muk.prefs.getBoolean("ready", false)) return
        voice.silence()
        muk.prefs.edit().putBoolean("preferVoice", true).apply()
        notification.show()
        captionDraft = null
        val message = if (voice.onDevice) "On device · Tap words to edit" else "System speech may send audio off this phone"
        if (repeating) pill.status("Say that again", "Please repeat the whole task")
        else pill.status("Listening", message)
        startWarmup()
        var question = false
        voice.capture(onPartial = { partial ->
            if (VoiceDecision.command(partial) == "stop") stop("speech")
            else {
                if (Guard.mode(partial) != Mode.ACT) question = true
                captionDraft = SpokenCommand.clean(partial).takeUnless(Guard::secretText)
                pill.status("Listening", captionDraft ?: "[private]")
                if (warmSnapshot?.first != changes.value) prepare()
            }
        }, onFinal = { text, end ->
            preparing?.cancel()
            if (VoiceDecision.command(text) == "stop") stop("speech")
            else {
                val task = SpokenCommand.clean(text)
                captionDraft = task.takeUnless(Guard::secretText)
                when (SpokenCommand.route(task, question, voice.confidence,
                        muk.prefs.getBoolean("reviewSpeech",false), muk.library.names)) {
                    SpokenCommand.Route.STOP -> stop("speech")
                    SpokenCommand.Route.EDIT -> editSpeech()
                    SpokenCommand.Route.RUN -> begin(RunOptions(task, started = end, spoken = true,
                        finalDelayMs = (now()-end).coerceAtLeast(0)))
                    SpokenCommand.Route.REPEAT -> {
                        clearWarmup()
                        captionDraft = null
                        if (!repeating && voice.onDevice && !locked) listen(repeating = true)
                        else {
                            notification.hide()
                            pill.status("Voice", "I’m unsure what you meant. Try saying the full task again.", true)
                        }
                    }
                }
            }
        }, onError = {
            captionDraft = null
            clearWarmup()
            notification.hide()
            pill.status("Voice", it, true)
        })
    }

    fun editSpeech() {
        val draft = captionDraft ?: return
        if (consent.waiting || locked) return
        val previous = job
        stop("edit")
        scope.launch {
            previous?.join()
            if (!running && !locked && !consent.waiting) pill.input(draft, fromSpeech = true)
        }
    }

    internal fun startWarmup() {
        clearWarmup()
        warmConnection = muk.brain.warm()
        prepare()
    }

    private fun prepare() {
        if (preparing?.isActive == true) return
        preparing = scope.launch {
            val stamp = changes.value
            val screen = observer.read()
            if (screen.screen.app.isNotBlank() && stamp == changes.value) warmSnapshot = stamp to screen
        }
    }

    internal fun clearWarmup() {
        preparing?.cancel()
        warmConnection?.cancel()
        warmConnection = null
        warmSnapshot = null
    }

    suspend fun confirm(text: String, sensitive: Boolean, spoken: Boolean): Boolean = coroutineScope {
        voice.silence()
        fun listenForDecision() {
            if (!consent.waiting || voice.listening || locked) return
            voice.capture(
                onPartial = { if (VoiceDecision.command(it) == "stop") stop("speech") },
                onFinal = { answer, _ ->
                    val yes = VoiceDecision.answer(answer)
                    if (yes != null) consent.answer(yes)
                    else pill.status("Waiting for you", "Tap Confirm or Cancel")
                },
                onError = { pill.status("Waiting for you", "Tap Confirm or Cancel") },
                localOnly = true, decisionOnly = true
            )
        }
        if (voice.onDevice && granted(android.Manifest.permission.RECORD_AUDIO)) consent.voice = {
            pill.status("Listening", "Say yes or no")
            listenForDecision()
        }
        val listenJob = if (spoken && consent.voice != null) launch {
            delay(if (sensitive) 1000 else 400)
            consent.voice?.invoke()
        } else null
        try { consent.request(text, sensitive) } finally {
            listenJob?.cancel()
            consent.voice = null
            voice.cancel()
        }
    }

    fun begin(options: RunOptions, fromInput: Boolean = false) {
        if (running || consent.waiting || options.task.isBlank() || locked) return
        if (!muk.prefs.getBoolean("ready", false) || muk.providers.active().isEmpty()) {
            pill.status("Setup needed", "Open .muk to finish setup.", true)
            return
        }
        val report = RunReport(options.copy(
            task = options.task.trim().take(2000),
            memory = options.memory && (options.eval || muk.prefs.getBoolean("memory", true)),
            vision = if (!options.eval && muk.prefs.getBoolean("images", false)) "image" else options.vision,
            stepByStep = !options.eval && muk.prefs.getBoolean("steps", false)
        ))
        if (options.spoken) report.warmScreen = warmSnapshot?.takeIf { it.first == changes.value }?.second
        clearWarmup()
        voice.silence()
        current = report
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                visuals.clear()
                notification.show()
                if (fromInput && (muk.foreground || rootInActiveWindow?.packageName == packageName)) {
                    withTimeoutOrNull(420L) {
                        while (rootInActiveWindow?.packageName == packageName) {
                            val before = changes.value
                            changes.first { it != before }
                        }
                    }
                }
                if (DebugHooks.hold(this@MukService, report)) return@launch
                loop.run(report) { state, caption ->
                    if (current === report) {
                        val words = captionDraft?.takeIf { report.steps.isEmpty() && state == "Thinking" }
                        if (words != null) pill.status("Thinking · Tap to edit",words)
                        else {
                            captionDraft = null
                            pill.status(state, caption)
                        }
                    }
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
                    captionDraft = null
                    notification.hide()
                    if (report.status == "cancelled" || locked ||
                        report.status == "done" && report.steps.lastOrNull()?.tool == "highlight" && !report.imageUnavailable)
                        pill.idle()
                    else pill.status(when (report.status) {
                        "done", "confirmed" -> "Done"
                        "gate" -> "Stopped at confirmation"
                        else -> "Your turn"
                    }, report.summary + if (report.continuation != null) "\nOpen .muk to continue remaining steps." else "", true)
                    report.highlighted?.let(pill::keepGuideClear)
                    if (!report.options.eval && report.status in setOf("done","ask","handoff")) voice.speak(report.summary)
                }
                lastReport.value = report
                DebugHooks.report(report)
                if (!report.options.eval) scope.launch {
                    try { muk.library.add(report) }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { DebugHooks.error(e) }
                }
            }
        }
        job?.start()
    }

    fun stopEvaluation(ticket: String?) {
        val options = current?.options ?: return
        if (options.eval && (ticket == null || ticket == options.ticket)) stop("adb")
    }

    fun stop(source: String) {
        val started = now()
        captionDraft = null
        val wasActive = running || consent.waiting
        job?.cancel()
        clearWarmup()
        voice.cancel()
        voice.silence()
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
        clearWarmup()
        voice.close()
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
