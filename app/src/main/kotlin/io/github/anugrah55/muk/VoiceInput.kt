package io.github.anugrah55.muk

import android.os.ParcelFileDescriptor

/** A test source can replace whole utterances, never the approval recognizer.
 * The release variant has no implementation. */
internal interface VoiceInput {
    val audio: ParcelFileDescriptor
    val expected: String
    fun ready()
    fun endpoint()
    fun close()
}

internal interface TurnSource {
    fun next(): VoiceInput?
    fun close()
}
