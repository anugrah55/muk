package io.github.anugrah55.muk

/** Correct only narrow app, guidance and music phrases. Never rewrite a recipient, draft, code or decision. */
object SpokenCommand {
    private val genre = Regex("""(?i)\b(?:lo|low)\s+(?:fi|five)\b(?=\s+(?:study|chill|beats?|music|songs?|hip hop|playlist)\b)""")
    private val search = Regex("""(?i)^(?:please )?(?:open )?you\s?tube(?: and)? (?:search(?: for)?|find|look up) """)
    private val app = Regex("""(?i)^((?:please )?(?:open|launch) (?:the )?)what['’]?s (?:app|up)(?: app)?[.!]?$""")
    private val adjust = Regex("""(?i)^((?:where|how) (?:do|can|should) i )just ((?:the |my )?(?:screen )?(?:brightness|volume)(?: slider)?[.!?]?)$""")
    private val clock = Regex("""(?i)^(?:(?:please|could you|can you) )*(?:set|start|create|add) (?:an? |the )?(?:alarm|timer)\b""")
    private val meridiem = Regex("""(?i)\b(?:[ap]\.?\s?m\.?|morning|evening)\b""")
    private val fragment = Regex("""(?i)^(?:(?:i just|just|adjust|set|change|turn|the|my|screen|display|phone)\s+)*(?:brightness|volume|notifications?|mode|an? alarm|timer)[.!?]?$""")

    fun clean(raw: String): String {
        val text = raw.trim()
        adjust.matchEntire(text)?.let { return it.groupValues[1] + "adjust " + it.groupValues[2] }
        app.matchEntire(text)?.let { return it.groupValues[1] + "WhatsApp" }
        if (!search.containsMatchIn(text) || FastPath.parse(text)?.tool != "youtube" ||
            text.any { it in "'\"“”" }) return text
        return genre.replace(text,"lo-fi")
    }

    fun needsReview(text: String, startedAsQuestion: Boolean, confidence: Float?): Boolean {
        if (Guard.secretText(text)) return false // The executor hands off without displaying or typing the secret.
        if (confidence != null && confidence >= 0f && confidence < 0.5f) return true
        if (startedAsQuestion && Guard.mode(text) == Mode.ACT) return true
        if (clock.containsMatchIn(text)) {
            val command = FastPath.parse(text) ?: return true
            if (command.tool == "alarm" && command.num("hour") in 1..12 && !meridiem.containsMatchIn(text)) return true
        }
        return fragment.matches(text)
    }
}
