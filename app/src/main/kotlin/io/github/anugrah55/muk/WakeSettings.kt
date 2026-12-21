package io.github.anugrah55.muk

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.*

@Composable fun WakeSettings() {
    val context = LocalContext.current
    val library = context.muk.library
    val scope = rememberCoroutineScope()
    val service by MukService.connected.collectAsStateWithLifecycle()
    val enabled by WakeService.enabled.collectAsStateWithLifecycle()
    val error by WakeService.error.collectAsStateWithLifecycle()
    var saved by remember { mutableStateOf(library.hasWake()) }
    var setup by remember { mutableStateOf<Job?>(null) }
    var status by remember { mutableStateOf("") }
    var count by remember { mutableIntStateOf(0) }
    fun cancel() {
        setup?.cancel()
        setup = null
        count = 0
        status = ""
    }
    LifecycleResumeEffect(Unit) { onPauseOrDispose { cancel() } }

    fun record() {
        val connected = service
        if (connected == null || connected.locked || connected.running ||
            !WakeService.supported(context) || !context.muk.foreground) {
            status = "Finish any active task. Allow both microphone and notifications in Settings."
            return
        }
        WakeService.error.value = ""
        count = 0
        status = "Say “Hey Muk” once, then pause."
        setup = scope.launch {
            val examples = mutableListOf<WakeTemplate>()
            try {
                withTimeout(45_000) {
                    WakeAudio.capture { next ->
                        val ok = WakeMatcher.consistent(examples,next)
                        if (ok) examples.add(next)
                        withContext(Dispatchers.Main) {
                            count = examples.size
                            status = when {
                                !ok -> "That sounded different. Say “Hey Muk” again."
                                count == 3 -> "Saving…"
                                else -> "Got it. Say “Hey Muk” again."
                            }
                        }
                        examples.size == 3
                    }
                }
                ensureActive()
                library.saveWake(WakeMatcher(examples.toList()))
                saved = true
                status = "Saved on this phone. Turn on Hey Muk below."
            } catch (_: TimeoutCancellationException) {
                status = "Setup timed out. Find a quiet spot, then try again."
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { status = "Couldn’t save the examples. Check microphone access." }
            finally {
                if (setup === coroutineContext[Job]) setup = null
            }
        }
    }

    Hero("Voice · Experimental", "Hey Muk", "Start without touching the pill. Say “Hey Muk”, pause until Listening appears, then give a task.")
    Panel {
        Title(if (enabled) "On · Leave .muk to try it" else "Your wake phrase")
        Detail("Use your normal voice. In a quiet room, say “Hey Muk” three times with a pause after each one. Setup never runs tasks.")
        if (setup != null) Title("$count of 3")
        if (status.isNotBlank()) Detail(status)
        if (error.isNotBlank()) Detail(error)
        if (enabled) {
            WideButton("Turn off Hey Muk") { WakeService.disable(context) }
        } else if (setup != null) {
            OutlinedButton({ cancel() }) { Text("Cancel recording") }
        } else {
            if (saved) WideButton("Turn on Hey Muk") {
                status = ""
                WakeService.start(context)
            }
            OutlinedButton({ record() }) { Text(if (saved) "Record again" else "Record three examples") }
            if (saved) TextButton({
                scope.launch {
                    library.forgetWake()
                    saved = false
                    status = "Voice examples removed."
                }
            }) { Text("Delete voice examples") }
        }
    }
    Panel {
        Title("What stays on")
        Detail("While enabled and unlocked, .muk checks sounds locally outside this app. A notification lets you turn it off. It uses extra battery. Restart it here after a reboot.")
        Detail("Only encrypted voice features are saved. Raw audio stays in memory. A match starts listening and cannot approve an action. Similar sounds can wake .muk.")
        Detail("Keep listening lets you give more tasks in a row. Say Stop or press volume down to end that session. Turn off Hey Muk separately to stop listening for the phrase.")
    }
}
