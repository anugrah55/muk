package io.github.anugrah55.muk

import java.text.Normalizer
import java.util.Locale

/** A guide to possible contacts. Approximate matches can only be picked manually.
 * This index lives for one explicit message request and never enters a model prompt. */
class RecipientIndex(contacts: List<Recipient>) {
    private data class Name(val recipient: Recipient, val whole: String, val words: List<String>)
    private val rows = contacts.filter { safe(it.name) }
        .distinctBy { it.name.lowercase(Locale.ROOT) to it.number }
        .map { Name(it, fold(it.name), it.name.split(parts).map(::fold).filter(String::isNotEmpty)) }

    fun contains(value: Recipient) = rows.any { it.recipient == value }

    fun exact(heard: String): Recipient? = rows.asSequence().map { it.recipient }
        .filter { it.name.trim().equals(heard.trim(), true) }
        .distinctBy { it.number }.singleOrNull()

    fun suggestions(heard: String, alternatives: List<String> = emptyList()): List<Recipient> {
        val keys = (listOf(heard) + alternatives.take(3)).map(::fold).distinct().filter(String::isNotEmpty)
        if (keys.isEmpty()) return emptyList()
        return rows.mapNotNull { name ->
            val score = keys.mapIndexedNotNull { i, key ->
                val best = (listOf(name.whole) + name.words).minOf { rank(key,it) }
                if (best < 100) best + i else null
            }.minOrNull() ?: return@mapNotNull null
            name.recipient to score
        }.sortedWith(compareBy({ it.second }, { it.first.name.length }, { it.first.name }))
            .distinctBy { it.first.number }.take(5).map { it.first }
    }

    private fun rank(key: String, candidate: String): Int {
        if (key == candidate) return 0
        if (candidate.startsWith(key)) return 3
        if (key.length < 3 || candidate.length < 3 || key.first() != candidate.first()) return 100
        if (kotlin.math.abs(key.length - candidate.length) > 4) return 100
        val distance = Apps.distance(key,candidate)
        if (distance == 1) return 2
        if (key.length >= 5 && distance <= 2) return 4
        // Different spellings can share a sound. Never elevate one to an exact match.
        val sounds = skeleton(key)
        if (sounds.length >= 3 && sounds == skeleton(candidate)) return 5
        return if (key.length >= 5 && key.take(3) == candidate.take(3)) 7 else 100
    }

    companion object {
        private val parts = Regex("""[^\p{L}\p{M}\p{N}]+""")
        private val doubles = Regex("""([a-z])\1+""")
        private val hidden = Regex("""[\p{Cc}\u202A-\u202E\u2066-\u2069]""")
        private fun safe(value: String) = value.isNotBlank() && value.length <= 120 && !hidden.containsMatchIn(value)
        private fun fold(value: String) = Normalizer.normalize(value.take(120),Normalizer.Form.NFKD)
            .lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)
        private fun skeleton(key: String) = doubles.replace(key,"$1").filterNot { it in "aeiouyh" }
        fun hints(value: String) = value.lineSequence().map { it.trim() }
            .filter { safe(it) && it.length <= 60 && it.any(Char::isLetter) && it.none(Char::isDigit) &&
                !Guard.secretText(it) && '@' !in it }.distinctBy { it.lowercase(Locale.ROOT) }.take(32).toList()
    }
}
