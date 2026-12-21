package io.github.anugrah55.muk

/** Parse WhatsApp requests locally so a misspelled name never needs a cloud lookup.
 * Quotation marks and "saying" are useful when the name has several words.
 */
object MessageCommand {
    private val service = Regex("""(?i)\s+(?:on|via|using)\s+whats\s?app\s*[.!?]*$""")
    private val start = Regex("""(?i)^(?:send|message|text)\s+(.+)$""")
    private val explicit = Regex("""(?i)^(?:whats\s?app|send a whats\s?app message to)\s+(.+)$""")
    private val quoted = Regex("""^(.{1,60}?)\s+['"“‘](.{1,1200})['"”’]$""")
    private val saying = Regex("""(?i)^(?:a message to )?(.{1,60}?)\s+saying\s+(.{1,1200})$""")
    private val to = Regex("""(?i)^(.{1,1200})\s+to\s+(.{1,60})$""")
    private val colon = Regex("""^(.{1,60}?)\s*:\s*(.{1,1200})$""")
    private val single = Regex("""^([\p{L}\p{M}.'’-]{1,60})\s+(.{1,1200})$""")
    private val name = Regex("""[\p{L}\p{M}\p{N} ._'’()+-]{1,60}""")
    private val incomplete = Regex("""(?i)^(?:a|an|the|a message|a text|a whats\s?app message|it|to|message|my|this|that|something|money|file|photo|video|location)$""")
    private val separator = Regex("""(?i)\s+(?:and then|then|afterwards)\s+""")

    fun requested(task: String): Boolean {
        val text = task.trim().replace(Regex("(?i)^(please |could you |can you )+"), "")
        return service.containsMatchIn(text) && start.matches(text) || explicit.matches(text)
    }

    private fun unquote(value: String): String {
        if (value.length >= 2 && value.first() in "'\"“‘" && value.last() in "'\"”’") return value.drop(1).dropLast(1)
        return value
    }

    fun parse(text: String, instructions: String, names: VoiceNames): Act? {
        val prefix = explicit.matchEntire(text)
        val suffix = service.find(text)
        val fallback = instructions.contains("use whatsapp", true)
        if (prefix == null && suffix == null && !fallback && names.empty) return null
        val body = prefix?.groupValues?.get(1)
            ?: start.matchEntire(text.substring(0, suffix?.range?.first ?: text.length))?.groupValues?.get(1)
            ?: return null
        val literal = quoted.matchEntire(body)
        if (literal == null && separator.containsMatchIn(body)) return null
        val named = literal ?: saying.matchEntire(body) ?: colon.matchEntire(body)
        val reversed = if (named == null && prefix == null) to.matchEntire(body) else null
        if (prefix != null && named == null) return null
        val split = named ?: reversed ?: single.matchEntire(body) ?: return null
        val raw = split.groupValues[if (reversed != null) 2 else 1].trim()
        val draft = if (literal != null) literal.groupValues[2] else
            unquote(split.groupValues[if (reversed != null) 1 else 2].trim())
        if (raw.isBlank() || draft.isBlank() || draft.length > 1200) return null
        if (literal == null && (!name.matches(raw) || incomplete.matches(raw) ||
                reversed != null && incomplete.matches(draft))) return null
        val local = names.exact(raw)
        if (prefix == null && suffix == null && !fallback && local == null && names.nearby(raw).isEmpty()) return null
        val alias = local ?: Regex("(?i)(?:^|[.,;\\n]\\s*)" + Regex.escape(raw) + " is saved as ([^.,;\\n]+)")
            .find(instructions)?.groupValues?.get(1)?.trim()
        return Act("whatsapp","contact" to (alias ?: raw),"message" to draft)
    }
}
