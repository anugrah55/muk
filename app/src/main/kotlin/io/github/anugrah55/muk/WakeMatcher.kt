package io.github.anugrah55.muk

import java.nio.ByteBuffer
import kotlin.math.*

/** Short speech segments only. 20 ms mono PCM frames at 16 kHz. No disk or network. */
class WakeSegments {
    private val before = ShortArray(BLOCK*5)
    private var offset = 0
    private val buffer = ShortArray(BLOCK*110)
    private var length = 0
    private var silence = 0
    private var noise = 70.0
    private var voiced = 0
    private var overflow = false

    fun reset() {
        before.fill(0)
        buffer.fill(0)
        offset = 0
        length = 0
        silence = 0
        voiced = 0
        overflow = false
    }

    fun feed(frame: ShortArray): ShortArray? {
        require(frame.size == BLOCK)
        val level = energy(frame,0,BLOCK)
        val loud = level > max(115.0, noise*2.75)
        if (length == 0 && !loud) {
            noise = 0.94*noise + 0.06*level.coerceAtLeast(24.0)
            frame.copyInto(before,offset)
            offset = (offset+BLOCK) % before.size
            return null
        }
        if (length == 0) {
            before.copyInto(buffer,0,offset,before.size)
            before.copyInto(buffer,before.size-offset,0,offset)
            length = before.size
        }
        if (length < buffer.size) {
            frame.copyInto(buffer,length)
            length += BLOCK
        } else overflow = true
        if (loud) { silence = 0; voiced++ } else silence++
        if (overflow && loud) {
            // Adapt after sustained background noise. Never accept a clipped phrase.
            noise = 0.9*noise + 0.1*level.coerceIn(24.0,2400.0)
        }
        if (silence < 12) return null
        val result = if (!overflow && voiced >= 8) buffer.copyOf(length) else null
        reset()
        return result
    }

    companion object {
        const val RATE = 16000
        const val BLOCK = 320
        fun energy(pcm: ShortArray, at: Int, size: Int): Double {
            var sum = 0.0
            for (i in at until at+size) sum += pcm[i].toDouble()*pcm[i]
            return sqrt(sum / size)
        }
    }
}

/** Speaker-dependent keyword spotter. A small set of mel cepstral vectors is enough
 * to match a short phrase without retaining or transcribing the original audio. */
class WakeTemplate internal constructor(internal val features: Array<FloatArray>) {
    companion object {
        private const val FFT = 512
        private const val FRAME = 400
        private const val HOP = 160
        private const val BANDS = 24
        const val DIM = 12
        private val window = DoubleArray(FRAME) { 0.54-0.46*cos(2*PI*it/(FRAME-1)) }
        private val edges = IntArray(BANDS+2) {
            val f = 800.0*((7700.0+700)/800.0).pow(it.toDouble()/(BANDS+1)) - 700.0
            (f*FFT/WakeSegments.RATE).roundToInt()
        }
        private val cosines = Array(DIM) { i -> DoubleArray(BANDS) { j -> cos(PI*(i+1)*(j+0.5)/BANDS) } }
        private val sine = DoubleArray(FFT/2) { -sin(2*PI*it/FFT) }
        private val cosine = DoubleArray(FFT/2) { cos(2*PI*it/FFT) }

        private fun power(real: DoubleArray, imaginary: DoubleArray) {
            var j = 0
            for (i in 1 until FFT) {
                var step = FFT/2
                while (j and step != 0) { j = j xor step; step /= 2 }
                j = j xor step
                if (i < j) { val tmp = real[i]; real[i] = real[j]; real[j] = tmp }
            }
            var width = 2
            while (width <= FFT) {
                val half = width/2
                for (start in 0 until FFT step width) for (i in 0 until half) {
                    val index = i*FFT/width
                    val a = start+i
                    val b = a+half
                    val re = real[b]*cosine[index] - imaginary[b]*sine[index]
                    val im = real[b]*sine[index] + imaginary[b]*cosine[index]
                    real[b] = real[a]-re
                    imaginary[b] = imaginary[a]-im
                    real[a] += re
                    imaginary[a] += im
                }
                width *= 2
            }
            for (i in 0..FFT/2) real[i] = real[i]*real[i] + imaginary[i]*imaginary[i]
        }

        fun extract(pcm: ShortArray): WakeTemplate? {
            if (pcm.size !in 4000..40000) return null
            val levels = DoubleArray(pcm.size/HOP) { WakeSegments.energy(pcm,it*HOP,HOP) }
            val peak = levels.maxOrNull() ?: return null
            if (peak < 135) return null
            val threshold = max(52.0,peak*0.065)
            val start = (levels.indexOfFirst { it > threshold } - 3).coerceAtLeast(0)*HOP
            val end = ((levels.indexOfLast { it > threshold } + 5)*HOP).coerceAtMost(pcm.size)
            val frames = (end-start-FRAME)/HOP+1
            if (frames !in 29..175) return null
            val real = DoubleArray(FFT)
            val imaginary = DoubleArray(FFT)
            val bands = DoubleArray(BANDS)
            val data = Array(frames) { frame ->
                val at = start+frame*HOP
                real.fill(0.0)
                imaginary.fill(0.0)
                for (i in 0 until FRAME) {
                    val sample = at+i
                    real[i] = (pcm[sample] - 0.965*pcm[(sample-1).coerceAtLeast(0)])*window[i]/peak
                }
                power(real,imaginary)
                for (i in 0 until BANDS) {
                    val lo = edges[i]
                    val mid = edges[i+1]
                    val hi = edges[i+2]
                    var v = 0.0
                    for (b in lo until mid) v += real[b]*(b-lo)/(mid-lo)
                    for (b in mid until hi) v += real[b]*(hi-b)/(hi-mid)
                    bands[i] = ln(v + 0.01)
                }
                FloatArray(DIM) { i ->
                    var c = 0.0
                    for (b in 0 until BANDS) c += bands[b]*cosines[i][b]
                    (c/BANDS).toFloat()
                }
            }
            // Attenuate constant microphone colour while preserving the vowel shape.
            for (j in 0 until DIM) {
                val mean = data.sumOf { it[j].toDouble() } / frames
                for (frame in data) frame[j] -= (mean*0.65).toFloat()
            }
            return WakeTemplate(data)
        }
    }

    /** Constrained, symmetric dynamic time warping tolerates changes in speaking rate. */
    fun distance(other: WakeTemplate): Double {
        val a = features
        val b = other.features
        if (max(a.size,b.size) > min(a.size,b.size)*1.7) return 10.0
        var prev = DoubleArray(b.size+1) { Double.POSITIVE_INFINITY }
        var next = prev.copyOf()
        prev[0] = 0.0
        val span = ceil(b.size*0.2).toInt()
        for (i in a.indices) {
            next.fill(Double.POSITIVE_INFINITY)
            val center = i*b.size/a.size
            for (j in max(0,center-span)..min(b.lastIndex,center+span)) {
                var distance = 0.0
                for (k in 0 until DIM) {
                    val d = a[i][k]-b[j][k]
                    distance += d*d
                }
                val cost = sqrt(distance / DIM)
                next[j+1] = minOf(prev[j]+2*cost,prev[j+1]+cost+0.06,next[j]+cost+0.06)
            }
            val swap = prev
            prev = next
            next = swap
        }
        return prev.last()/(a.size+b.size)
    }
}

class WakeMatcher(val samples: List<WakeTemplate>) {
    init { require(samples.size == 3) }
    fun score(candidate: WakeTemplate): Double {
        val scores = samples.map { it.distance(candidate) }.sorted()
        return (scores[0]+scores[1])/2
    }

    // Adapt slightly to how consistently the user repeats the phrase. The cap
    // prevents a poor enrolment from accepting arbitrary speech.
    private val limit = run {
        val distances = listOf(samples[0].distance(samples[1]), samples[0].distance(samples[2]),
            samples[1].distance(samples[2]))
        (distances.sorted()[1]+0.048).coerceIn(0.155,0.195)
    }
    fun accepts(candidate: WakeTemplate) = score(candidate) <= limit
    fun bytes(): ByteArray {
        val out = ByteBuffer.allocate(12 + samples.sumOf { it.features.size }*WakeTemplate.DIM*4)
        for (sample in samples) {
            out.putInt(sample.features.size)
            for (frame in sample.features) for (v in frame) out.putFloat(v)
        }
        return out.array()
    }

    companion object {
        fun consistent(previous: List<WakeTemplate>, next: WakeTemplate) =
            previous.all { it.distance(next) <= 0.218 }

        fun read(bytes: ByteArray): WakeMatcher {
            val buf = ByteBuffer.wrap(bytes)
            val samples = List(3) {
                val n = buf.int
                require(n in 29..175)
                WakeTemplate(Array(n) { FloatArray(WakeTemplate.DIM) { buf.float.also { require(it.isFinite()) } } })
            }
            require(!buf.hasRemaining())
            return WakeMatcher(samples)
        }
    }
}
