package io.github.anugrah55.muk

/** Split only sequential instructions supplied by the user. Never split the contents
 * of quoted text, screen text, a web search, or a model response into new tasks. */
object TaskSequence {
    const val MAX_STEPS = 25
    private val connector = Regex(
        """(?i)(?:\s*[,;.!]\s+|\s+)(?:(and then|then|after that|next|finally|and)\s*,?\s+)?(?=(?:please )?(?:open|launch|start|go|set|change|adjust|turn|enable|disable|switch|scroll|tap|press|click|swipe|select|find|show|search|look up|type|write|calculate|compute|work out|split|divide|dial|call|send|message|text|play|read|describe|summari[sz]e|highlight|tell me|what|where|how|check|wait)\b)"""
    )
    private val condition = Regex("""(?i)\b(?:if|unless|provided that|except|until|without|before|don't|do not|never|instead of|only when|otherwise|either|whether)\b""")
    private val content = Regex("""(?i)^(?:please )?(?:type|write|enter|search|find|look up|send|message|text|whatsapp)\b""")
    private val search = Regex("""(?i)\b(?:search for|look up|find)\s+""")
    private val appSearch = Regex("""(?i)^(?:please )?open (?:the )?(?:youtube|(?:google )?maps|(?:google )?play store)$""")
    private val topic = Regex("""(?i)^(?:search(?: for)?|find|look up)\b""")
    private val scopedAction = Regex("""(?i)^(?:please )?(?:open|launch|start|go|set|change|adjust|turn|enable|disable|switch|scroll|tap|press|click|swipe|select|find|show|search|look up|type|write|calculate|compute|work out|split|divide|dial|call|send|message|text|play|check|wait)\b""")
    private val compoundDisplay = Regex("""(?i)^(?:please )?(?:open settings and )?(?:turn on|enable|switch to) (?:the )?(?:dark|light) mode$""")
    private val brightness = Regex("""(?i)^(?:set|adjust|change) (?:the )?(?:screen )?brightness\b""")
    private val continuation = Regex("""(?i)^(?:and then|then|after that|next|finally|and)\b""")

    private val previousResult = Regex("""(?i)^send (?:the |that |this )?(?:result|answer|amount|total) to (.{1,60}?) (?:via|on|using) whats\s?app[.!?]?$""")

    /** The only implicit data transfer is a locally computed, verified number.
     * An unverified result never becomes a message, even during a replay. */
    fun bindResult(request: String, verified: String?): String? {
        val ref = previousResult.matchEntire(request.trim()) ?: return request
        if (verified == null || !verified.matches(Regex("""-?\d{1,12}(?:\.\d{1,10})?"""))) return null
        return "Send " + ref.groupValues[1] + " '" + verified + "' on WhatsApp"
    }

    fun split(task: String): List<String> {
        val text = task.trim()
        val unchanged = listOf(text)
        if (Guard.mode(text) != Mode.ACT || !scopedAction.containsMatchIn(text) ||
            condition.containsMatchIn(text) || Guard.secretText(text)) return unchanged
        val quoted = BooleanArray(text.length)
        var close = '\u0000'
        for ((i,c) in text.withIndex()) {
            val apostrophe = c in "'’" && text.getOrNull(i-1)?.isLetterOrDigit() == true &&
                text.getOrNull(i+1)?.isLetterOrDigit() == true
            if (close != '\u0000') {
                quoted[i] = true
                if (c == close && !apostrophe && text.getOrNull(i-1) != '\\') close = '\u0000'
            } else if (!apostrophe) {
                close = when (c) {
                    '"', '\u0027' -> c
                    '“' -> '”'
                    '‘' -> '’'
                    else -> '\u0000'
                }
            }
        }
        if (close != '\u0000') return unchanged
        val pieces = mutableListOf<String>()
        var start = 0
        for (m in connector.findAll(text)) {
            val end = m.range.last + 1
            if (quoted[m.range.first] || m.range.first <= start) continue
            val link = m.groupValues[1].lowercase()
            if (link.isEmpty() && m.value.isBlank()) continue
            val part = text.substring(start,m.range.first).trim()
            val tail = text.substring(end)
            if (part.isEmpty() || continuation.containsMatchIn(tail)) continue
            if (appSearch.matches(part) && topic.containsMatchIn(tail)) continue
            if (link == "and" && ((part.equals("open settings",true) && tail.startsWith("turn on",true)) ||
                    compoundDisplay.matches(part) && brightness.containsMatchIn(tail))) continue
            // Do not mine new commands from an unquoted message, text field or search.
            val quotedEnd = part.last() in "\"'”’"
            if (!quotedEnd && (content.containsMatchIn(part) || search.containsMatchIn(part))) {
                if (!part.endsWith(" on WhatsApp",true) &&
                    !(link in setOf("then","and then","after that","finally","next") &&
                        FastPath.parse(part)?.tool in setOf("youtube","maps","play_store"))) continue
            }
            if (Guard.mode(part) != Mode.ACT) return unchanged
            pieces += part
            start = end
        }
        if (pieces.isEmpty()) return unchanged
        val last = text.substring(start).trim()
        if (last.isEmpty()) return unchanged
        return pieces + last
    }
}

data class PartTiming(val index: Int, val status: String, val steps: Int, val requests: Int,
                      val durationMs: Long, val replayed: Boolean)
