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
    private val session = VoiceSession()
    private var rearm: Job? = null
    private var lockWatcher: Job? = null
    private val power by lazy { getSystemService(android.os.PowerManager::class.java) }
    private var lastAnswer: String? = null
    private var menuChoice: MenuRequest.Choice? = null
    private val busy get() = job?.isActive == true || voice.listening
    val running get() = busy || session.active || rearm?.isActive == true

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
    fun listen(fromWake: Boolean = false) {
        if (running || locked || consent.waiting || !muk.prefs.getBoolean("ready", false)) return
        if (fromWake && !voice.onDevice || !power.isInteractive) return
        session.start(voice.onDevice, muk.prefs.getBoolean("handsFree", true))
        // Some phones turn the display off without emitting a window change.
        lockWatcher?.cancel()
        lockWatcher = scope.launch {
            while (isActive) {
                delay(250)
                if (!power.isInteractive || locked) { stop("lock"); break }
            }
        }
        voice.silence()
        muk.prefs.edit().putBoolean("preferVoice", true).apply()
        notification.show()
        val reader = WakeService.pauseReader()
        if (reader == null) captureTask(localStart = fromWake)
        else {
            pill.status("Getting ready", "Switching to voice")
            rearm = scope.launch {
                yield()
                reader.join()
                rearm = null
                if (locked) stop("lock") else captureTask()
            }
        }
    }

    fun endHandsFree() {
        if (session.active) stop("settings")
    }

    private fun endSession() {
        session.end()
        lockWatcher?.cancel()
        lockWatcher = null
        DebugHooks.turns?.close()
        rearm?.cancel()
        rearm = null
        lastAnswer = null
        menuChoice = null
        notification.hide()
    }

    private fun nextTurn(waitMs: Long = 0, repeating: Boolean = false) {
        val ticket = session.ticket()
        val previous = job
        rearm?.cancel()
        rearm = scope.launch {
            // Defer until the previous task's finally block or recognition callback returns.
            yield()
            previous?.join()
            if (waitMs > 0) delay(waitMs)
            if (voice.replying) {
                if (withTimeoutOrNull(30_000) { while (voice.replying) delay(60); true } != true) {
                    stop("reply timeout")
                    return@launch
                }
                delay(120)
            }
            if (!session.valid(ticket)) return@launch
            if (!power.isInteractive || locked || busy || consent.waiting || !voice.onDevice ||
                !muk.prefs.getBoolean("handsFree", true) || !muk.prefs.getBoolean("ready", false)) {
                stop("session ended")
                return@launch
            }
            rearm = null
            captureTask(repeating, followUp = true)
        }
    }

    private fun captureTask(repeating: Boolean = false, followUp: Boolean = false, localStart: Boolean = false) {
        val source = DebugHooks.turns
        val fixture = source?.next()
        if (source != null && fixture == null) { stop("end fixture"); return }
        captionDraft = null
        val message = when {
            !voice.onDevice -> "System speech may send audio off this phone"
            session.active -> "On device · Say Stop to finish"
            else -> "On device · Tap words to edit"
        }
        val caption = lastAnswer ?: message
        val started = now()
        if (repeating) pill.status("Say that again", "Please repeat the whole task")
        else pill.status(if (followUp) "Getting ready" else "Listening", caption)
        var warmed = false
        fun warm() {
            if (!warmed) { startWarmup(); warmed = true }
        }
        if (!followUp) warm()
        fun failed(message: String) {
            captionDraft = null
            clearWarmup()
            endSession()
            pill.status("Voice", message, true)
        }
        val quiet: (() -> Unit)? = if (!session.active) null else ({
            fixture?.close()
            clearWarmup()
            captionDraft = null
            val retry = session.retryDelay(now()-started)
            if (retry == null) failed("The microphone is busy. Please try again.")
            else nextTurn(retry)
        })
        var question = false
        voice.capture(onPartial = { partial ->
            if (VoiceDecision.stop(partial)) stop("speech")
            else {
                warm()
                if (Guard.mode(partial) != Mode.ACT) question = true
                captionDraft = SpokenCommand.clean(partial).takeUnless(Guard::secretText)
                pill.status("Listening", captionDraft ?: "[private]")
                if (warmSnapshot?.first != changes.value) prepare()
            }
        }, onFinal = { text, end ->
            preparing?.cancel()
            fixture?.close()
            if (fixture != null) {
                val exact = Apps.normalize(text) == Apps.normalize(fixture.expected)
                val equivalent = Apps.normalize(SpokenCommand.clean(text)) == Apps.normalize(fixture.expected)
                DebugHooks.voice("voice check exact=$exact equivalent=$equivalent")
                if (!equivalent) {
                    stop("fixture mismatch")
                    return@capture
                }
            }
            session.heard()
            lastAnswer = null
            if (VoiceDecision.stop(text) || !power.isInteractive || locked) stop("speech")
            else if (session.active && VoiceDecision.standalone(text)) {
                // No consent prompt is active. Do not send a stray "yes" to a planner.
                clearWarmup()
                nextTurn(120)
            } else {
                val selection = menuChoice?.resolve(text,rootInActiveWindow?.packageName?.toString().orEmpty(),now())
                menuChoice = null
                val task = selection ?: SpokenCommand.clean(text)
                captionDraft = task.takeUnless(Guard::secretText)
                when (SpokenCommand.route(task, question, voice.confidence,
                        muk.prefs.getBoolean("reviewSpeech",false), muk.library.names)) {
                    SpokenCommand.Route.STOP -> stop("speech")
                    SpokenCommand.Route.EDIT -> editSpeech()
                    SpokenCommand.Route.RUN -> begin(RunOptions(task, eval = fixture != null, memory = fixture == null, started = end, spoken = true,
                        finalDelayMs = (now()-end).coerceAtLeast(0)))
                    SpokenCommand.Route.REPEAT -> {
                        clearWarmup()
                        captionDraft = null
                        if (session.active) {
                            pill.status("Say that again","Please repeat the whole task")
                            nextTurn(150, repeating = true)
                        } else if (!repeating && voice.onDevice && !locked) captureTask(repeating = true)
                        else failed("I’m unsure what you meant. Try saying the full task again.")
                    }
                }
            }
        }, onError = ::failed, onQuiet = quiet, localOnly = localStart || followUp || session.active,
            audio = fixture?.audio, segmentedInput = fixture != null, endpoint = { fixture?.endpoint() },
            beginning = ::warm, ready = {
                fixture?.ready()
                if (followUp && !repeating) {
                    DebugHooks.voice("follow-up ready")
                    pill.status(if (lastAnswer == null) "Listening" else "Listening · Tap for result",caption)
                }
            })
    }

    fun editSpeech() {
        val draft = captionDraft
        if (draft == null) {
            val answer = lastAnswer ?: return
            if (consent.waiting || locked || job?.isActive == true) return
            stop("read")
            pill.readAnswer(answer)
            return
        }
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
                onPartial = { if (VoiceDecision.stop(it)) stop("speech") },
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
        if (busy || consent.waiting || ((session.active || rearm?.isActive == true) && !options.spoken)) return
        if (options.task.isBlank() || locked) { stop("unavailable"); return }
        if (!muk.prefs.getBoolean("ready", false) || muk.providers.active().isEmpty()) {
            endSession()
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
                    val resume = session.canResume(options.spoken,options.eval && DebugHooks.turns == null,
                        report.status,locked) &&
                        report.continuation == null && muk.prefs.getBoolean("handsFree", true)
                    if (!resume) endSession()
                    if (resume) {
                        menuChoice = report.menuChoice
                        lastAnswer = report.summary + if (menuChoice == null) "" else "\nSay first or second."
                        pill.status(if (report.status=="done") "Done" else "Your turn",lastAnswer.orEmpty())
                    } else if (report.status == "cancelled" || locked ||
                        report.status == "done" && report.steps.lastOrNull()?.tool == "highlight" && !report.imageUnavailable)
                        pill.idle()
                    else pill.status(when (report.status) {
                        "done", "confirmed" -> "Done"
                        "gate" -> "Stopped at confirmation"
                        else -> "Your turn"
                    }, report.summary + if (report.continuation != null) "\nOpen .muk to continue remaining steps." else "", true)
                    report.highlighted?.let(pill::keepGuideClear)
                    if (!report.options.eval && report.status in setOf("done","ask","handoff")) voice.speak(report.summary)
                    if (resume) nextTurn()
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
        if (DebugHooks.turns != null && ticket == null) { stop("adb"); return }
        val options = current?.options ?: return
        if (options.eval && (ticket == null || ticket == options.ticket)) stop("adb")
    }

    fun stop(source: String) {
        val started = now()
        captionDraft = null
        val wasActive = running || consent.waiting
        endSession()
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
        if (connected.value === this) {
            connected.value = null
            WakeService.disable(this)
        }
        endSession()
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
