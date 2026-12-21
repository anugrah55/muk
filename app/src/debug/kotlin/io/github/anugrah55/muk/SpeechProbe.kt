package io.github.anugrah55.muk

import android.os.ParcelFileDescriptor
import android.util.Log
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import kotlinx.coroutines.*

/** Streams a public synthetic phrase at real-time pace into the installed on-device recognizer. */
object SpeechProbe {
    /** Exercise offline reply synthesis on a separate engine with playback volume set to zero. */
    suspend fun reply(service: MukService) {
        val ready = CompletableDeferred<Int>()
        val finished = CompletableDeferred<Boolean>()
        val engine = TextToSpeech(service) { ready.complete(it) }
        try {
            val embedded = withTimeoutOrNull(5000) { ready.await() } == TextToSpeech.SUCCESS &&
                service.voice.selectEmbeddedVoice(engine)
            Log.i("MukVoice", "embeddedTts=$embedded")
            if (!embedded) return
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String) = Unit
                override fun onDone(id: String) { finished.complete(true) }
                @Deprecated("Legacy callback")
                override fun onError(id: String) { finished.complete(false) }
            })
            val volume = android.os.Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 0f) }
            val sent = engine.speak("Done", TextToSpeech.QUEUE_FLUSH, volume, "offline-probe")
            val ok = sent == TextToSpeech.SUCCESS && withTimeoutOrNull(6000) { finished.await() } == true
            Log.i("MukVoice", "silentReply=$ok")
        } finally { engine.stop(); engine.shutdown() }
    }

    fun run(service: MukService, expected: String, decisionOnly: Boolean, listenOnly: Boolean,
            language: String?, hints: Boolean, segments: Boolean, autoEnd: Boolean) {
        if (service.running || android.os.Build.VERSION.SDK_INT < 33 || !service.voice.onDevice) return
        val input = File(service.filesDir, "test-phrase.pcm")
        if (input.length() !in 4000..480000) return
        val (read, write) = ParcelFileDescriptor.createPipe()
        val ready = CompletableDeferred<Unit>()
        val end = java.util.concurrent.atomic.AtomicLong(0L)
        if (!decisionOnly && !listenOnly) service.startWarmup()
        val producer = service.scope.launch(Dispatchers.IO) {
            runCatching {
                withTimeoutOrNull(1500) { ready.await() }
                ParcelFileDescriptor.AutoCloseOutputStream(write).use { output ->
                    val buffer = ByteArray(640)
                    val start = now()
                    var bytes = 0L
                    input.inputStream().use { pcm ->
                        while (true) {
                            val size = pcm.read(buffer)
                            if (size == -1) break
                            output.write(buffer, 0, size)
                            bytes += size
                            delay((start + bytes / 32 - now()).coerceAtLeast(0))
                        }
                    }
                    end.set(now())
                    repeat(80) { output.write(ByteArray(640)); delay(20) }
                }
            }
        }
        fun finish() {
            producer.cancel()
            runCatching { read.close() }
            runCatching { write.close() }
            input.delete()
        }
        var question = false
        service.pill.status("Voice test", "Listening to a synthetic phrase")
        service.voice.capture(
            onPartial = { if (Guard.mode(it) != Mode.ACT) question = true },
            onFinal = { heard, time ->
                val stop = end.get()
                val match = Apps.normalize(heard) == Apps.normalize(expected)
                val cleaned = if (decisionOnly) heard else SpokenCommand.clean(heard)
                val review = !decisionOnly && SpokenCommand.route(cleaned,question,service.voice.confidence,
                    false,service.muk.library.names) != SpokenCommand.Route.RUN
                fun equivalent(text: String) = Apps.normalize(text).replace("summarize", "summarise")
                val equivalent = equivalent(cleaned) == equivalent(expected)
                Log.i("MukVoice", "fixture match=$match finalAfterAudioMs=" + (now()-stop) +
                    " endpointAfterAudioMs=" + (time-stop) + " equivalent=$equivalent review=$review")
                finish()
                if (listenOnly) {
                    val names = service.muk.library.names
                    val action = FastPath.parse(cleaned,names = names)
                    val recipient = action?.get("contact").orEmpty()
                    val matched = action?.tool == "whatsapp" && names.isSavedName(recipient)
                    val choice = action?.tool == "whatsapp" && names.nearby(recipient).isNotEmpty()
                    Log.i("MukVoice", "localMessage=" + (action?.tool == "whatsapp") +
                        " nickname=$matched manualChoice=$choice")
                    // Synthetic input only. Keep the recognized words out of logcat.
                    service.pill.status("Heard offline", Redact.safe(heard), true)
                } else if (decisionOnly) {
                    // Isolated diagnostic. Never touch the real approval state or start an action.
                    Log.i("MukVoice", "decisionOnly match=" +
                        (VoiceDecision.answer(heard) == VoiceDecision.answer(expected)) +
                        " understood=" + (VoiceDecision.answer(heard) != null))
                    service.pill.idle()
                } else if (equivalent && !review && stop > 0 && !service.locked) {
                    service.begin(RunOptions(cleaned, eval = true, started = stop, spoken = true))
                } else {
                    service.clearWarmup()
                    service.pill.idle()
                }
            },
            onError = {
                finish()
                service.clearWarmup()
                Log.i("MukVoice", "fixture did not produce a phrase. " + it)
                service.pill.idle()
            },
            localOnly = true, audio = read, decisionOnly = decisionOnly, ready = { ready.complete(Unit) },
            language = language?.takeIf { it in setOf("en-US","en-IN","en-GB") } ?: SpeechSupport.language(service),
            useHints = hints, segmentedInput = segments && listenOnly || autoEnd,
            // The recognizer detected the endpoint. Stop supplying synthetic silence now,
            // just as a microphone source stops recording the utterance.
            endpoint = { if (!decisionOnly && !(listenOnly && segments) && end.get() > 0) producer.cancel() }
        )
    }
}
