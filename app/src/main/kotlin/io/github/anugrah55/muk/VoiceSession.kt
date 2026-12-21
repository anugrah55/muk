package io.github.anugrah55.muk

/** One deliberate start, many independent tasks. Only local recognition may re-arm. */
class VoiceSession {
    private var generation = 0
    var active = false
        private set
    private var shortErrors = 0

    fun start(local: Boolean, enabled: Boolean) {
        end()
        active = local && enabled
    }

    fun end() {
        active = false
        generation++
        shortErrors = 0
    }

    fun ticket() = generation
    fun valid(ticket: Int) = active && generation == ticket
    fun canResume(spoken: Boolean, eval: Boolean, status: String, locked: Boolean): Boolean =
        active && spoken && !eval && !locked && status in setOf("done","ask","confirmed","provider")

    /** Quiet rooms produce timeouts. A sequence of immediate failures means the
     * recognizer is unavailable, and must never spin or fall back to cloud speech. */
    fun retryDelay(elapsed: Long): Long? {
        if (!active) return null
        shortErrors = if (elapsed < 1300) shortErrors + 1 else 0
        return when (shortErrors) {
            0 -> 120L
            1 -> 350L
            2 -> 750L
            3 -> 1500L
            else -> null
        }
    }
    fun heard() { shortErrors = 0 }
}
