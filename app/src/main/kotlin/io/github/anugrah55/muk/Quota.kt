package io.github.anugrah55.muk

import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import org.json.JSONArray

interface BudgetStorage {
    fun get(key: String): String?
    fun set(key: String, data: String)
}

data class Reservation(val bucket: String, val uid: String, val timestamp: Long)

/**
 * Local request counts, never an account balance. All keys and models on a host
 * share one bucket so changing a key cannot reset the counters. Across unknown
 * reset boundaries use the stricter rolling 24 h cap.
 */
class Quota(private val storage: BudgetStorage, private val clock: () -> Long = System::currentTimeMillis) {
    private data class Entry(val uid: String, val at: Long, var tokens: Int)
    private data class Window(val entries: MutableList<Entry>, var until: Long)
    private val windows = mutableMapOf<String, Window>()

    private fun bucket(p: Provider) = "requests/" + java.net.URI(p.base).host.lowercase()
    private fun load(key: String): Window = windows.getOrPut(key) {
        val json = JSONArray(storage.get(key) ?: "[0]")
        Window((1 until json.length()).mapTo(mutableListOf()) { index ->
            val e = json.getJSONArray(index)
            Entry(e.getString(0), e.getLong(1), e.getInt(2))
        }, json.getLong(0))
    }
    private fun persist(key: String, window: Window) {
        val json = JSONArray().put(window.until)
        window.entries.forEach { json.put(JSONArray().put(it.uid).put(it.at).put(it.tokens)) }
        storage.set(key, json.toString())
    }
    private fun dayStart(now: Long, p: Provider): Long {
        val zone = if (p.id == "gemini") ZoneId.of("America/Los_Angeles") else ZoneId.systemDefault()
        return Instant.ofEpochMilli(now).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
    }
    private fun cut(now: Long, p: Provider) = if (p.id == "gemini") dayStart(now, p) else now - 86_400_000L
    @Synchronized fun today(p: Provider): Int {
        val since = dayStart(clock(), p)
        return load(bucket(p)).entries.count { it.at >= since }
    }
    @Synchronized fun reserve(p: Provider, estimate: Int): Reservation? {
        val now = clock()
        val key = bucket(p)
        val w = load(key)
        if (w.until > now) return null
        val since = cut(now, p)
        w.entries.removeAll { it.at < minOf(since, now - 60_000) }
        val minute = w.entries.filter { it.at > now - 60_000 }
        val day = w.entries.filter { it.at >= since }
        if (minute.size >= p.rpm || day.size >= p.rpd) return null
        // Token guard for the documented Groq default. Actual usage replaces the estimate when available.
        if (p.id == "groq" && p.model == Catalog.defaults.first().model &&
            (minute.sumOf { it.tokens } + estimate > 8000 || day.sumOf { it.tokens } + estimate > 200000)) return null
        val id = UUID.randomUUID().toString()
        w.entries.add(Entry(id, now, estimate))
        persist(key, w)
        return Reservation(key, id, now)
    }

    @Synchronized fun finish(r: Reservation, usedTokens: Int? = null, retryAfterMs: Long = 0) {
        val w = load(r.bucket)
        if (usedTokens != null && usedTokens > 0) w.entries.find { it.uid == r.uid }?.tokens = usedTokens
        if (retryAfterMs > 0) w.until = maxOf(w.until, clock() + retryAfterMs)
        persist(r.bucket, w)
    }
}

object Routing {
    fun candidates(list: List<Provider>, image: Boolean, privateScreen: Boolean): List<Provider> {
        val preferred = if (image) listOf("gemini", "groq", "router") else listOf("groq", "gemini", "router")
        return list.filter { p -> p.valid() && (!image || p.vision) && !(privateScreen && p.id == "gemini") }
            .sortedBy { preferred.indexOf(it.id).let { n -> if (n < 0) 4 else n } }
    }
}
