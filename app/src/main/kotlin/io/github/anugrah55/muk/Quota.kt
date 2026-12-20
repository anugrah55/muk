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

    private fun bucket(p: Provider) = "requests/" + p.host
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
        val zone = when (p.host) {
            "generativelanguage.googleapis.com" -> ZoneId.of("America/Los_Angeles")
            "openrouter.ai" -> ZoneId.of("UTC")
            else -> ZoneId.systemDefault()
        }
        return Instant.ofEpochMilli(now).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
    }
    private fun cut(now: Long, p: Provider) = when (p.host) {
        "generativelanguage.googleapis.com", "openrouter.ai" -> dayStart(now, p)
        else -> now - 86_400_000L
    }

    @Synchronized fun inLastMinute(p: Provider): Int {
        val since = clock() - 60_000L
        return load(bucket(p)).entries.count { it.at > since }
    }
    @Synchronized fun today(p: Provider): Int {
        val since = dayStart(clock(), p)
        return load(bucket(p)).entries.count { it.at >= since }
    }
    /** Describe only a local admission decision. This is never the provider's remaining balance. */
    @Synchronized fun blocked(p: Provider, estimate: Int): String? {
        val now = clock()
        val w = load(bucket(p))
        if (w.until > now) return "The provider asked us to wait. Try later."
        val since = cut(now, p)
        val minute = w.entries.filter { it.at > now - 60_000 }
        val day = w.entries.filter { it.at >= since }
        if (day.size >= p.rpd) return "Daily request budget reached on this phone."
        if (minute.size >= p.rpm) return "Minute request budget reached. Try again in a minute."
        if (p.host == "api.groq.com" && p.model in setOf(Catalog.defaults.first().model,
                "openai/gpt-oss-20b", "openai/gpt-oss-120b")) {
            if (estimate > 8000) return "This request is too large. Try a shorter task or less screen content."
            if (day.sumOf { it.tokens.toLong() } + estimate > 200000)
                return "Daily token budget reached on this phone."
            if (minute.sumOf { it.tokens.toLong() } + estimate > 8000)
                return "Minute token budget reached. Try again in a minute."
        }
        return null
    }

    @Synchronized fun reserve(p: Provider, estimate: Int): Reservation? {
        require(estimate >= 0)
        if (blocked(p, estimate) != null) return null
        val now = clock()
        val key = bucket(p)
        val w = load(key)
        val since = cut(now, p)
        w.entries.removeAll { it.at < minOf(since, now - 60_000) }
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
        return list.filter { p -> p.valid() && (!image || p.vision) && !(privateScreen && p.host == "generativelanguage.googleapis.com") }
            .sortedBy { preferred.indexOf(it.id).let { n -> if (n < 0) 4 else n } }
    }
}
