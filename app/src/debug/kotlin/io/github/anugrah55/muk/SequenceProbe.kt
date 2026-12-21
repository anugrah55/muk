package io.github.anugrah55.muk

import android.os.ParcelFileDescriptor
import android.util.Log
import kotlinx.coroutines.*
import java.io.File

/** Fixed public utterances only. Missing or unrecognised input never opens the live microphone. */
internal class SequenceProbe(private val service: MukService, alternate: Boolean) : TurnSource {
    private val phrases = if (alternate) listOf("Open battery settings","","Open Calculator","Stop")
        else listOf("Open Clock","","Open sound settings","Stop listening")
    private var at = 0
    private var active: VoiceInput? = null
    private fun input(index: Int) = File(service.filesDir,"sequence-$index.pcm")

    override fun next(): VoiceInput? {
        if (at !in phrases.indices) return null
        val i = at++
        val file = input(i)
        if (file.length() !in 4000..480000) return null
        val (read,write) = ParcelFileDescriptor.createPipe()
        return object : VoiceInput {
            override val audio = read
            override val expected = phrases[i]
            private var producer: Job? = null
            @Volatile private var sent = false
            override fun ready() {
                Log.i("MukVoice","fixture ready turn=" + (i+1))
                producer = service.scope.launch(Dispatchers.IO) {
                    runCatching {
                        ParcelFileDescriptor.AutoCloseOutputStream(write).use { pipe ->
                            val start = now()
                            var bytes = 0L
                            val frame = ByteArray(640)
                            file.inputStream().use { pcm ->
                                while (true) {
                                    val n = pcm.read(frame)
                                    if (n < 0) break
                                    pipe.write(frame,0,n)
                                    bytes += n
                                    delay((start+bytes/32-now()).coerceAtLeast(0))
                                }
                            }
                            sent = true
                            repeat(80) { pipe.write(ByteArray(640)); delay(20) }
                        }
                    }
                }
            }
            override fun endpoint() { if (sent) producer?.cancel() }
            override fun close() {
                producer?.cancel()
                runCatching { read.close() }
                runCatching { write.close() }
                file.delete()
            }
        }.also { active = it }
    }

    override fun close() {
        active?.close()
        phrases.indices.forEach { input(it).delete() }
        if (DebugHooks.turns === this) DebugHooks.turns = null
        Log.i("MukVoice","fixture closed turns=$at")
    }

    companion object {
        fun start(service: MukService, alternate: Boolean) {
            if (service.running || service.locked || service.consent.waiting || !service.voice.onDevice ||
                android.os.Build.VERSION.SDK_INT < 33 || service.muk.prefs.getBoolean("reviewSpeech",false) ||
                !service.muk.prefs.getBoolean("handsFree",true) || !service.muk.prefs.getBoolean("ready",false)) return
            val sequence = SequenceProbe(service,alternate)
            DebugHooks.turns = sequence
            service.listen()
        }
    }
}
