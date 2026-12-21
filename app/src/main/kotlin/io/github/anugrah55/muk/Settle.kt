package io.github.anugrah55.muk

import android.os.SystemClock
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal fun now() = SystemClock.elapsedRealtime()

/** Deadlines bound animations that never stop emitting events. */
class Settle(private val events: StateFlow<Long>) {
    suspend fun changed(before: Long, budget: Long): Boolean =
        events.value > before || withTimeoutOrNull(budget) { events.first { it > before } } != null

    suspend fun after(action: Act, before: Long): Long {
        val start = now()
        val (quiet, first, cap) = when (action.tool) {
            "wait", "highlight", "ask_user", "done", "screenshot" -> return 0
            // These routes also verify the actual foreground app, heading or query in reached().
            // Do not wait through every animation and live content update before checking the target.
            "open_app", "settings", "youtube", "play_store", "maps" -> Triple(85L, 180L, 420L)
            "type", "set_value" -> Triple(55L, 130L, 340L)
            "swipe", "scroll", "tap_xy" -> Triple(100L, 180L, 650L)
            "tap", "submit", "long_press" -> Triple(95L, 170L, 680L)
            else -> Triple(160L, 430L, 1300L)
        }
        if (!changed(before, first)) return now() - start
        while (now() - start < cap) {
            val stamp = events.value
            val remaining = quiet - (SystemClock.elapsedRealtimeNanos() - stamp) / 1_000_000
            if (remaining <= 0 || !changed(stamp, minOf(remaining, cap - now() + start))) break
        }
        return now() - start
    }
}
