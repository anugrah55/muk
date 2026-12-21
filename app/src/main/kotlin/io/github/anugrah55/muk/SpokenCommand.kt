package io.github.anugrah55.muk

/** Only adjust a known music-search homophone. Never rewrite a recipient, draft, code or decision. */
object SpokenCommand {
    private val genre = Regex("""(?i)\b(?:lo|low)\s+(?:fi|five)\b(?=\s+(?:study|chill|beats?|music|songs?|hip hop|playlist)\b)""")
    private val search = Regex("""(?i)^(?:please )?(?:open )?you\s?tube(?: and)? (?:search(?: for)?|find|look up) """)
    private val app = Regex("""(?i)^((?:please )?(?:open|launch) (?:the )?)what['’]?s (?:app|up)(?: app)?[.!]?$""")
    private val fragment = Regex("""(?i)^(?:(?:i just|just|adjust|set|change|turn|the|my|screen|display|phone)\s+)*(?:brightness|volume|notifications?|mode|an? alarm|timer)[.!?]?$""")

    fun clean(raw: String): String {
        val text = raw.trim()
        app.matchEntire(text)?.let { return it.groupValues[1] + "WhatsApp" }
        if (!search.containsMatchIn(text) || FastPath.parse(text)?.tool != "youtube" ||
            text.any { it in "'\"“”" }) return text
        return genre.replace(text,"lo-fi")
    }

    fun needsReview(text: String, startedAsQuestion: Boolean, confidence: Float?): Boolean {
        if (Guard.secretText(text)) return false // The executor hands off without displaying or typing the secret.
        if (confidence != null && confidence >= 0f && confidence < 0.5f) return true
        if (startedAsQuestion && Guard.mode(text) == Mode.ACT) return true
        return fragment.matches(text)
    }
}
