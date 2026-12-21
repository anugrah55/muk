package io.github.anugrah55.muk

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The only PCM reader for setup and wake detection. The callback gets features only. */
internal object WakeAudio {
    private val owner = Mutex()

    @SuppressLint("MissingPermission") // Both entry points check RECORD_AUDIO while visible.
    suspend fun capture(accept: suspend (WakeTemplate) -> Boolean) = withContext(Dispatchers.IO) {
        owner.withLock {
            val rate = WakeSegments.RATE
            val channels = AudioFormat.CHANNEL_IN_MONO
            val encoding = AudioFormat.ENCODING_PCM_16BIT
            val min = AudioRecord.getMinBufferSize(rate,channels,encoding)
            check(min > 0)
            val recorder = AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                .setAudioFormat(AudioFormat.Builder().setEncoding(encoding).setChannelMask(channels)
                    .setSampleRate(rate).build())
                .setBufferSizeInBytes(maxOf(min,6400)).build()
            val frame = ShortArray(WakeSegments.BLOCK)
            val segments = WakeSegments()
            try {
                check(recorder.state == AudioRecord.STATE_INITIALIZED)
                recorder.startRecording()
                check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                var filled = 0
                while (true) {
                    ensureActive()
                    val n = recorder.read(frame,filled,frame.size-filled,AudioRecord.READ_BLOCKING)
                    check(n > 0)
                    filled += n
                    if (filled != frame.size) continue
                    filled = 0
                    val pcm = segments.feed(frame) ?: continue
                    val sample = try { WakeTemplate.extract(pcm) } finally { pcm.fill(0) }
                    ensureActive()
                    if (sample != null && accept(sample)) break
                }
            } finally {
                frame.fill(0)
                segments.reset()
                runCatching { recorder.stop() }
                recorder.release()
            }
        }
    }
}
