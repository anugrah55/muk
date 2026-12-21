package io.github.anugrah55.muk

import java.util.Locale

/** User-supplied spoken names stay separate from custom instructions sent to a provider.
 * Only an exact alias rewrites the recipient. Close spellings are picker suggestions. */
class VoiceNames private constructor(private val entries: Map<String,String>) {
    val hints = entries.keys.toList()
    val text = entries.entries.joinToString("\n") { it.key + " = " + it.value }
    val empty get() = entries.isEmpty()
    private val choices = RecipientIndex(entries.keys.mapIndexed { i, name -> Recipient(name,i.toString()) })

    fun exact(name: String): String? = entries.entries.firstOrNull {
        name.trim().equals(it.key,true)
    }?.value

    fun isSavedName(text: String) = entries.values.any { it.equals(text.trim(),true) }

    fun nearby(heard: String): List<String> {
        if (empty || heard.length < 3 || entries.values.any { it.equals(heard,true) }) return emptyList()
        return choices.suggestions(heard).mapNotNull { entries[it.name] }.distinct()
    }

    companion object {
        val NONE = VoiceNames(emptyMap())
        fun parse(text: String): VoiceNames {
            val entries = linkedMapOf<String,String>()
            val unique = mutableSetOf<String>()
            for (line in text.lineSequence().filter(String::isNotBlank)) {
                val pair = line.split('=').map(String::trim)
                require(pair.size == 2 && RecipientIndex.hints(pair[0]).singleOrNull() == pair[0] &&
                    pair[1].length in 1..80 && pair[1].any(Char::isLetter) && !Guard.secretText(pair[1]) &&
                    pair[1].none { it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' })
                require(unique.add(pair[0].lowercase(Locale.ROOT)) && entries.size < 32)
                entries[pair[0]] = pair[1]
            }
            return VoiceNames(entries)
        }
    }
}
