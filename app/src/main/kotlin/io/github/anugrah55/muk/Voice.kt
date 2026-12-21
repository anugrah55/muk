package io.github.anugrah55.muk

import android.Manifest
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.*
import java.util.Locale

/** A single Android utterance. Hands-free turns are scheduled by MukService. */
class Voice(private val service: MukService) {
    private var recognizer: SpeechRecognizer? = null
    private var timer: Job? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var queued: String? = null
    private var token = 0
    private var delivered = 0L
    val replying get() = queued != null || now()-delivered < 300 || tts?.isSpeaking == true
    var confidence: Float? = null
        private set
    val listening get() = recognizer != null
    val onDevice get() = SpeechRecognizer.isOnDeviceRecognitionAvailable(service)

    fun capture(
        onPartial: (String) -> Unit,
        onFinal: (String, Long) -> Unit,
        onError: (String) -> Unit,
        localOnly: Boolean = false,
        audio: android.os.ParcelFileDescriptor? = null,
        ready: () -> Unit = {},
        endpoint: () -> Unit = {},
        decisionOnly: Boolean = false,
        language: String = SpeechSupport.language(service),
        useHints: Boolean = true,
        segmentedInput: Boolean = false,
        practice: Boolean = false,
        beginning: () -> Unit = {},
        onQuiet: (() -> Unit)? = null
    ) {
        cancel()
        confidence = null
        if (!service.granted(Manifest.permission.RECORD_AUDIO)) {
            onError("Allow the microphone in .muk settings, or type your task.")
            return
        }
        val local = onDevice
        if (!local && (localOnly || !service.muk.prefs.getBoolean("systemSpeech", false))) {
            onError("On-device speech unavailable. Type instead, or opt into system speech in settings.")
            return
        }
        val mine = token
        var endedAt = 0L
        var partial = ""
        var repeats = 0
        fun fail(message: String) {
            if (token != mine) return
            cancel()
            onError(message)
        }
        fun quiet() {
            if (token != mine) return
            if (onQuiet == null) return fail("I didn’t hear a task.")
            cancel()
            onQuiet()
        }
        try {
            val speech = if (local) SpeechRecognizer.createOnDeviceSpeechRecognizer(service)
                else SpeechRecognizer.createSpeechRecognizer(service)
            recognizer = speech
            val request = SpeechSupport.request(language).apply {
                if (local && !decisionOnly && useHints && language.startsWith("en", true) &&
                    android.os.Build.VERSION.SDK_INT >= 33) {
                    // Explicit nicknames go only to the local recognizer. No contacts scan.
                    // Keep every hint out of approval decisions and system speech.
                    putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, arrayListOf(
                        "WhatsApp", "YouTube", "Instagram", "Google Maps", "Play Store", "Bluetooth",
                        "Wi-Fi", "Settings", "Calculator", "Chrome", "brightness", "dark mode",
                        "Clock", "sound settings", "display settings", "battery settings",
                        "notifications", "alarm", "timer", "lo-fi", "summarise", "contacts").apply {
                        addAll(service.muk.library.names.hints)
                    })
                }
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, !decisionOnly)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                if (audio != null && android.os.Build.VERSION.SDK_INT >= 33) {
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, audio)
                    if (decisionOnly || segmentedInput) putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, android.media.AudioFormat.ENCODING_PCM_16BIT)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16000)
                }
            }
            speech.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (mine == token) { DebugHooks.voice("ready local=$local"); ready() }
                }
                override fun onBeginningOfSpeech() { if (mine == token) beginning() }
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() {
                    if (token == mine && endedAt == 0L) {
                        endedAt = now()
                        endpoint()
                    }
                }
                override fun onError(error: Int) {
                    if (token != mine) return
                    DebugHooks.voice("error=$error")
                    if (onQuiet != null && error in setOf(SpeechRecognizer.ERROR_NO_MATCH,
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT, SpeechRecognizer.ERROR_RECOGNIZER_BUSY)) return quiet()
                    fail(when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone unavailable. Check permissions or use typing."
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "I didn’t catch that. Try again or type."
                        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                            "Check " + Locale.forLanguageTag(language).displayName + " in Settings → Speech language."
                        else -> "Speech unavailable right now ($error). Try typing."
                    })
                }
                private val segments = mutableListOf<String>()
                override fun onSegmentResults(segmentResults: Bundle) {
                    if (mine != token || !(decisionOnly || segmentedInput)) return
                    val segment = segmentResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim().orEmpty()
                    segments += segment
                }
                override fun onEndOfSegmentedSession() {
                    if (mine != token || !(decisionOnly || segmentedInput)) return
                    val text = if (decisionOnly) segments.singleOrNull() else segments.joinToString(" ").trim()
                    DebugHooks.voice("finished segments=" + segments.size)
                    if (text.isNullOrBlank() && onQuiet != null && !decisionOnly) return quiet()
                    if (text.isNullOrBlank()) return fail(if (decisionOnly) "Say yes or no once, or tap the button." else "No final speech segment.")
                    val end = endedAt.takeIf { it > 0 } ?: now()
                    cancel()
                    onFinal(text, end)
                }
                override fun onResults(results: Bundle?) {
                    if (token != mine) return
                    confidence = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)?.firstOrNull()
                    val alternatives = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    // Some on-device recognizers finish with an empty Bundle after multiple identical
                    // partials. Wait for both end-of-speech and the final callback. Never infer consent.
                    val stableTask = partial.takeIf {
                        !decisionOnly && endedAt > 0 && repeats >= 2 && (!localOnly || audio != null || practice || onQuiet != null)
                    }
                    // Only the top final hypothesis may authorize a decision.
                    val result = alternatives?.firstOrNull()?.trim()?.takeIf(String::isNotBlank) ?: stableTask
                    DebugHooks.voice("final alternatives=" + alternatives.orEmpty().size + " partialFallback=" +
                        (result != null && alternatives?.firstOrNull().isNullOrBlank()))
                    if (result.isNullOrEmpty()) return quiet()
                    val end = endedAt.takeIf { it > 0 } ?: now()
                    DebugHooks.voice("final local=$local endCallback=" + (endedAt > 0) + " finalDelayMs=" + (now()-end))
                    cancel()
                    onFinal(result, end)
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    if (mine != token) return
                    val next = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return
                    repeats = if (partial == next) repeats + 1 else 1
                    partial = next
                    onPartial(next)
                }
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            speech.startListening(request)
            timer = service.scope.launch { delay(25000); quiet() }
        } catch (_: Exception) { fail("Could not start speech. Try typing.") }
    }

    fun cancel() {
        token++
        timer?.cancel()
        timer = null
        val old = recognizer
        recognizer = null
        runCatching { old?.cancel() }
        runCatching { old?.destroy() }
    }

    fun speak(text: String) {
        if (!service.muk.prefs.getBoolean("speak", false) || text.isBlank() || service.locked) return
        queued = text.take(1400)
        if (ttsReady) { deliver(); return }
        if (tts != null) { queued = null; return }
        tts = TextToSpeech(service) { code ->
            service.scope.launch {
                val engine = tts ?: return@launch
                if (code != TextToSpeech.SUCCESS) { queued = null; DebugHooks.voice("tts init failed"); return@launch }
                ttsReady = selectEmbeddedVoice(engine)
                DebugHooks.voice("embeddedTts=$ttsReady")
                if (ttsReady) deliver() else queued = null
            }
        }
    }
    internal fun selectEmbeddedVoice(engine: TextToSpeech): Boolean {
        val locale = Locale.forLanguageTag(SpeechSupport.language(service))
        val voice = engine.voices.orEmpty().filter {
            !it.isNetworkConnectionRequired &&
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() &&
                it.locale.language == locale.language
        }.maxByOrNull { (if (it.locale.country == locale.country) 1000 else 0) + it.quality }
        return voice != null && engine.setVoice(voice) == TextToSpeech.SUCCESS &&
            engine.voice?.isNetworkConnectionRequired == false
    }

    private fun deliver() {
        val text = queued ?: return
        queued = null
        if (!listening && !service.locked && tts?.voice?.isNetworkConnectionRequired == false) {
            delivered = now()
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "muk-reply")
        }
    }
    fun silence() {
        queued = null
        delivered = 0L
        tts?.stop()
    }
    fun close() {
        cancel()
        silence()
        tts?.shutdown()
        tts = null
        ttsReady = false
    }
}

object VoiceDecision {
    fun command(text: String) = text.lowercase(Locale.ROOT).trim().trimEnd('.', '!', '?')
    fun stop(text: String) = command(text) in setOf("stop", "stop listening", "stop muk", "muk stop",
        "stop listening please", "please stop listening", "that's all", "that’s all", "that is all", "end session")
    fun standalone(text: String) = answer(text) != null ||
        command(text) in setOf("ok","okay","thanks","thank you","hey muk","hey muck","muk","muck")
    fun answer(text: String): Boolean? = when (command(text)) {
        "yes", "confirm", "yes confirm" -> true
        "no", "cancel", "stop" -> false
        else -> null
    }
}
