package io.github.anugrah55.muk

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class HistoryEntry(
    val at: Long, val title: String, val status: String, val summary: String,
    val steps: Int, val requests: Int, val totalMs: Long, val timings: String
) {
    fun json() = JSONObject().put("at",at).put("title", title).put("status", status).put("summary", summary)
        .put("steps",steps).put("requests",requests).put("totalMs",totalMs).put("timings",timings)
    companion object {
        fun parse(v: JSONObject) = HistoryEntry(v.getLong("at"),v.getString("title"),v.getString("status"),
            v.getString("summary"),v.getInt("steps"),v.getInt("requests"),v.getLong("totalMs"),v.getString("timings"))
        fun from(r: RunReport): HistoryEntry {
            val redact = Guard.secretText(r.options.task) || Guard.personal(r.options.task) ||
                r.gates > 0 || r.status == "handoff"
            val timing = buildString {
                r.options.finalDelayMs?.let { appendLine("Speech endpoint to transcript · $it ms") }
                r.firstMs?.let { appendLine("First action · $it ms") }
                if (r.confirmationMs > 0) appendLine("Review · " + r.confirmationMs + " ms")
                if (r.usedWarmScreen) appendLine("Screen read while listening")
                if (r.reads > 0) appendLine("Planning screen reads · " + r.observeMs + " ms · " + r.reads + " reads")
                if (r.replay) appendLine("Saved task")
                if (r.shortcut) appendLine("Local shortcut")
                r.parts.forEach { part ->
                    appendLine("Part " + part.index + "/" + r.partCount + " · " + part.status +
                        " · " + part.durationMs + " ms · " + part.steps + " actions · " + part.requests + " requests" +
                        if (part.replayed) " · Saved task" else "")
                }
                r.requests.forEach { t ->
                    appendLine(t.provider + " · sent +" + (t.sentAt-r.options.started) + " ms · first token " +
                        (t.firstMs ?: "–") + " ms · model " + t.totalMs + " ms")
                }
                r.steps.forEach { s ->
                    appendLine(s.tool + (if (s.ok) "" else " (failed)") + " · action " +
                        s.actionMs + " ms · settle " + s.settleMs + " ms")
                }
            }.trim()
            val title = if (redact) "Private task" else r.options.task.take(200)
            val summary = if (redact || Guard.secretText(r.summary)) "" else r.summary.take(1800)
            return HistoryEntry(System.currentTimeMillis(), title, r.status, summary, r.steps.size,
                r.requests.size, r.total, timing)
        }
    }
}

/** All records and instructions use the same Android Keystore vault as provider keys.
 * Evaluation and personal recipes are never mixed.
 */
class Library(private val vault: Vault) {
    private val mutex = Any()
    private fun bucket(eval: Boolean) = if (eval) "tasks-v1-eval" else "tasks-v1"
    private fun records(id: String): List<JSONObject> {
        val array = JSONArray(vault.read(id) ?: "[]")
        return (0 until array.length()).map { array.getJSONObject(it) }
    }
    private fun write(id: String, records: List<JSONObject>) {
        if (records.isEmpty()) vault.remove(id)
        else vault.put(id,JSONArray(records).toString())
    }
    private suspend fun <T> work(block: () -> T): T = withContext(Dispatchers.IO) { synchronized(mutex, block) }

    @Volatile var names = VoiceNames.NONE
        private set
    @Volatile private var loadedNames = false
    suspend fun voiceNames(): VoiceNames = if (loadedNames) names else work {
        if (!loadedNames) {
            names = VoiceNames.parse(vault.read("voice-names") ?: "")
            loadedNames = true
        }
        names
    }
    suspend fun saveNames(list: VoiceNames) = work {
        vault.put("voice-names",list.text)
        names = list
        loadedNames = true
    }

    private val wakeId = "wake-features-1"
    fun hasWake() = vault.contains(wakeId)
    suspend fun wake(): WakeMatcher? = work {
        vault.read(wakeId)?.let { WakeMatcher.read(android.util.Base64.decode(it,android.util.Base64.NO_WRAP)) }
    }
    suspend fun saveWake(model: WakeMatcher) = work {
        vault.put(wakeId,android.util.Base64.encodeToString(model.bytes(),android.util.Base64.NO_WRAP))
    }
    suspend fun forgetWake() = work { vault.remove(wakeId) }

    suspend fun preferences() = work { vault.read("instructions").orEmpty() }
    suspend fun instruct(value: String) = work {
        require(value.length <= 1200 && !Guard.secretText(value))
        vault.put("instructions", value.trim())
    }
    suspend fun find(pattern: TaskPattern, eval: Boolean) = work {
        records(bucket(eval)).firstOrNull { it.getString("id") == pattern.id }?.let(Recipe::parse)
    }
    suspend fun save(item: Recipe, eval: Boolean) = work {
        val id = bucket(eval)
        write(id, listOf(item.json()) + records(id).filterNot { it.getString("id") == item.pattern.id }.take(49))
    }
    suspend fun tasks(eval: Boolean = false) = work { records(bucket(eval)).map(Recipe::parse) }
    suspend fun delete(item: Recipe, eval: Boolean = false) = work {
        val id = bucket(eval)
        write(id, records(id).filterNot { it.getString("id") == item.pattern.id })
    }
    suspend fun history() = work { records("history").map(HistoryEntry::parse) }
    suspend fun add(r: RunReport) = work {
        if (!r.options.eval) write("history",listOf(HistoryEntry.from(r).json()) + records("history").take(49))
    }
    suspend fun clearHistory() = work { vault.remove("history") }
}
