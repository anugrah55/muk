package io.github.anugrah55.muk

import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.File
import kotlinx.coroutines.*

/** Streams a public synthetic phrase at real-time pace into the installed on-device recognizer. */
object SpeechProbe {
    fun run(service: MukService, expected: String) {
        if (service.running || android.os.Build.VERSION.SDK_INT < 33 || !service.voice.onDevice) return
        val input = File(service.filesDir, "test-phrase.pcm")
        if (input.length() !in 4000..480000) return
        val (read, write) = ParcelFileDescriptor.createPipe()
        val ready = CompletableDeferred<Unit>()
        val end = java.util.concurrent.atomic.AtomicLong(0L)
        service.startWarmup()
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
        }
        service.pill.status("Voice test", "Listening to a synthetic phrase")
        service.voice.capture(
            onPartial = {},
            onFinal = { heard, time ->
                val stop = end.get()
                val match = Apps.normalize(heard) == Apps.normalize(expected)
                Log.i("MukVoice", "fixture match=$match finalAfterAudioMs=" + (now()-stop) +
                    " endpointAfterAudioMs=" + (time-stop))
                finish()
                if (match && stop > 0 && !service.locked) {
                    service.begin(RunOptions(heard, eval = true, started = stop, spoken = true))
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
            localOnly = true, audio = read, ready = { ready.complete(Unit) },
            // The recognizer detected the endpoint. Stop supplying synthetic silence now,
            // just as a microphone source stops recording the utterance.
            endpoint = { if (end.get() > 0) producer.cancel() }
        )
    }
}
