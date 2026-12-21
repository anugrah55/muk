package io.github.anugrah55.muk

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class WakeMatcherTest {
    private fun phrase(volume: Int = 3000, pitch: Double = 290.0) = ShortArray(11600) {
        if (it in 4300..5000) 0 else {
            val frequency = if (it < 4300) pitch else 2.1 * pitch
            val angle = 2 * PI * it * frequency / WakeSegments.RATE
            (volume*(sin(angle)+0.5*sin(2*angle)+0.25*sin(3*angle))).toInt().toShort()
        }
    }
    private fun feed(pcm: ShortArray): List<WakeTemplate> {
        val segments = WakeSegments()
        val padded = ShortArray(6400) + pcm + ShortArray(8500)
        return (0 until padded.size-320 step 320).mapNotNull { index ->
            segments.feed(padded.copyOfRange(index,index+320))?.let(WakeTemplate::extract)
        }
    }

    @Test fun onlyAShortSpokenSegmentIsEligible() {
        assertTrue(feed(ShortArray(16000)).isEmpty())
        assertTrue(feed(phrase().copyOf(1800)).isEmpty())
        assertTrue(feed(phrase()+phrase()+phrase()+phrase()).isEmpty())
        assertEquals(2,feed(phrase()+ShortArray(9500)+phrase()).size)
    }

    @Test fun matchesChangesInVolumeAndRejectsUnrelatedSamples() {
        val samples = listOf(2800,3100,3400).map { feed(phrase(it)).single() }
        val model = WakeMatcher(samples)
        val saved = WakeMatcher.read(model.bytes())
        val quieter = feed(phrase(1400)).single()
        val other = feed(phrase(pitch=1100.0)).single()
        assertTrue(saved.accepts(quieter))
        assertTrue(WakeMatcher.consistent(samples,quieter))
        assertFalse(saved.accepts(other))
        assertFalse(WakeMatcher.consistent(samples,other))
        assertEquals(model.score(quieter),saved.score(quieter),0.00001)
    }

    @Test fun invalidOrTruncatedDataCannotActivate() {
        val bytes = WakeMatcher(List(3) { feed(phrase()).single() }).bytes()
        for (data in listOf(byteArrayOf(),byteArrayOf(-1,-1,-1,-1),bytes.dropLast(1).toByteArray(),bytes+0))
            assertTrue(runCatching { WakeMatcher.read(data) }.isFailure)
    }
}
