package io.github.anugrah55.muk

/** Correct only narrow app, guidance and music phrases. Never rewrite a recipient, draft, code or decision. */
object SpokenCommand {
    // Some English engines drop the opening verb and final plural. A bare page
    // name may only navigate to that page. Never infer a setting change.
    private val page = Regex("""(?i)^(?:(?:open|show|go to) (?:the )?)?(sound|display|bluetooth|wi[ -]?fi|battery|storage|notifications?) settings?[.!]?$""")
    private val genre = Regex("""(?i)\b(?:lo|low)\s+(?:fi|five)\b(?=\s+(?:study|chill|beats?|music|songs?|hip hop|playlist)\b)""")
    private val search = Regex("""(?i)^(?:please )?(?:open )?you\s?tube(?: and)? (?:search(?: for)?|find|look up) """)
    private val app = Regex("""(?i)^((?:please )?(?:open|launch) (?:the )?)what['’]?s (?:app|up)(?: app)?[.!]?$""")
    private val adjust = Regex("""(?i)^((?:where|how) (?:do|can|should) i )just ((?:the |my )?(?:screen )?(?:brightness|volume)(?: slider)?[.!?]?)$""")
    private val clock = Regex("""(?i)^(?:(?:please|could you|can you) )*(?:set|start|create|add) (?:an? |the )?(?:alarm|timer)\b""")
    private val meridiem = Regex("""(?i)\b(?:[ap]\.?\s?m\.?|morning|evening)\b""")
    private val fragment = Regex("""(?i)^(?:(?:i just|just|adjust|set|change|turn|the|my|screen|display|phone)\s+)*(?:brightness|volume|notifications?|mode|an? alarm|timer)[.!?]?$""")

    fun clean(raw: String): String {
        val text = raw.trim()
        page.matchEntire(text)?.let { return "Open " + it.groupValues[1] + " settings" }
        adjust.matchEntire(text)?.let { return it.groupValues[1] + "adjust " + it.groupValues[2] }
        app.matchEntire(text)?.let { return it.groupValues[1] + "WhatsApp" }
        if (!search.containsMatchIn(text) || FastPath.parse(text)?.tool != "youtube" ||
            text.any { it in "'\"“”" }) return text
        return genre.replace(text,"lo-fi")
    }

    enum class Route { RUN, EDIT, REPEAT, STOP }

    /** Only an explicit choice to review transcripts opens the keyboard. A completed
     * command goes straight into the same gated executor used for typed tasks. */
    fun route(text: String, question: Boolean, confidence: Float?, review: Boolean, names: VoiceNames): Route {
        if (VoiceDecision.stop(text)) return Route.STOP
        if (Guard.secretText(text)) return Route.RUN // immediate local handoff
        if (review) return Route.EDIT
        if (needsReview(text,question,null)) return Route.REPEAT
        val local = FastPath.parse(text,names = names)
        if (local?.tool == "whatsapp") return Route.RUN // user checks the real contact and draft at the gate
        if (Regex("""(?i)^(?:please )?(?:send|message|text)\s+""").containsMatchIn(text) &&
            !text.contains("email",true) && !text.contains("sms",true) &&
            (MessageCommand.requested(text) || !names.empty && text.split(" ").size <= 6)) return Route.REPEAT
        // Some engines supply a zero confidence score even for an exact, complete
        // local launch. Avoid a second tap for these or for read-only questions.
        if (confidence != null && confidence >= 0f && confidence < 0.5f &&
            Guard.mode(text) == Mode.ACT && local == null && TaskSequence.split(text).size == 1 &&
            !text.contains("brightness",true) && !text.contains(" mode",true) &&
            Arithmetic.parse(text) == null) return Route.REPEAT
        return Route.RUN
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
