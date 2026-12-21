package io.github.anugrah55.muk

import android.os.Build
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable fun SpeechSettings() {
    val context = LocalContext.current
    val prefs = context.muk.prefs
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(prefs.getString("speechLanguage", null).orEmpty()) }
    var status by remember { mutableStateOf<SpeechSupport?>(null) }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var check by remember { mutableIntStateOf(0) }
    var requested by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(check, busy) {
        if (busy) return@LaunchedEffect
        repeat(100) {
            val state = SpeechSupport.inspect(context)
            status = state
            val target = requested ?: return@LaunchedEffect
            if (target in state.installed) {
                requested = null
                note = "Installed. Select the language to use it."
                return@LaunchedEffect
            }
            if (target !in state.pending) return@LaunchedEffect
            note = "Waiting for Android to finish installing the language."
            kotlinx.coroutines.delay(4000L)
        }
    }
    val info = status
    val current = LocalLocale.current.platformLocale
    fun title(tag: String) = if (tag.isEmpty()) "Phone language · " + current.displayName
        else Locale.forLanguageTag(tag).getDisplayName(Locale.ENGLISH)
    fun choose(tag: String) {
        if (MukService.connected.value?.running == true) {
            note = "Finish the current task first."
            return
        }
        requested = null
        selected = tag
        prefs.edit().putString("speechLanguage",tag).apply()
        note = "Listening in " + title(tag) + "."
        MukService.connected.value?.voice?.close()
    }
    Hero("Voice", "Speech language", "Choose the English you speak. This affects .muk only. Recognition uses Android’s offline speech service.")
    if (info == null) Detail("Checking installed languages…")
    else {
        val choices = if (info.checked) info.installed else listOf("en-IN","en-US","en-GB")
        Panel {
            Title("Use for voice tasks")
            if (!info.checked) Detail("Android couldn’t list offline languages. Speech requires an installed language pack.")
            for (tag in (listOf("",selected) + choices).distinct()) {
                val active = tag == selected
                if (active) Text("✓  " + title(tag))
                else OutlinedButton({ choose(tag) }, enabled = !busy) { Text(title(tag)) }
            }
            if (note.isNotBlank()) Detail(note)
            Preference("reviewSpeech","Review speech before running",
                "Open the transcript for corrections each time. With this off, tap the live caption to edit while .muk is listening or thinking.")
            if (Build.VERSION.SDK_INT >= 33)
                TextButton({ check++ },enabled = !busy) { Text("Check installed languages") }
        }
        SpeechPractice()
        NicknamePanel()
        val offered = (info.offered + info.pending).distinct().filter {
            it.startsWith("en-",true) && it !in info.installed
        }.sortedBy { when (it) { "en-IN" -> 0; "en-US" -> 1; "en-GB" -> 2; else -> 3 } }
        if (offered.isNotEmpty() && Build.VERSION.SDK_INT >= 33) Panel {
            Title("More English languages")
            Detail("Use Wi-Fi. Android downloads a speech recognition pack and may ask you to approve it. The download size depends on the speech service.")
            for (tag in offered) {
                if (tag in info.pending) Detail(title(tag) + " · Waiting for Android")
                else OutlinedButton(enabled = !busy, onClick = {
                    busy = true
                    requested = tag
                    note = "Requesting " + title(tag) + "…"
                    scope.launch {
                        try {
                            note = SpeechSupport.download(context,tag) { note = it }
                            check++
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { note = "Unable to start. Check Android’s offline speech settings." }
                        finally { busy = false }
                    }
                }) { Text("Download " + title(tag)) }
            }
        }
    }
}

/** An offline mic test that never reaches the agent or writes the transcript to history. */
@Composable private fun SpeechPractice() {
    val service by MukService.connected.collectAsStateWithLifecycle()
    val connected = service ?: return
    var active by remember { mutableStateOf(false) }
    var phrase by remember { mutableStateOf("") }
    fun cancel() {
        if (active) connected.voice.cancel()
        active = false
    }
    LifecycleResumeEffect(connected) {
        onPauseOrDispose {
            cancel()
            phrase = ""
        }
    }
    LaunchedEffect(active) {
        if (active) {
            while (connected.voice.listening) kotlinx.coroutines.delay(200L)
            active = false
        }
    }
    Panel {
        Title("Try a phrase")
        Detail("Check the caption here. Nothing runs. Your voice stays on the phone.")
        if (phrase.isNotEmpty()) Text(phrase)
        OutlinedButton({
            if (active) cancel()
            else if (connected.running) phrase = "Finish the current task first."
            else {
                active = true
                phrase = "Listening…"
                connected.voice.capture(localOnly = true, practice = true,
                    onPartial = { phrase = if (Guard.secretText(it)) "[private]" else it },
                    onFinal = { text, _ ->
                        val cleaned = SpokenCommand.clean(text)
                        val draft = FastPath.parse(cleaned,names = connected.muk.library.names)
                        phrase = when {
                            Guard.secretText(text) -> "[private]"
                            draft?.tool == "whatsapp" -> cleaned + "\nWhatsApp · " + draft["contact"] +
                                "\n“" + draft["message"] + "” · Preview only"
                            else -> cleaned
                        }
                        active = false
                    },
                    onError = { phrase = it; active = false })
            }
        }) { Text(if (active) "Stop listening" else "Test microphone") }
    }
}
