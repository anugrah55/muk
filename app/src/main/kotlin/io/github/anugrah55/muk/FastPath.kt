package io.github.anugrah55.muk

import java.util.Locale

/** Narrow matches for a single explicit request. Unrecognised or compound requests go to the planner. */
object FastPath {
    private val alarm = Regex("""(?i)^(?:set|create|add)(?: an?| the)? alarm(?: for| at)? (?:tomorrow(?: at)? )?(\d{1,2})(?::(\d{2}))?\s*([ap]\.?m\.?)?( tomorrow)?$""")
    private val timer = Regex("""(?i)^(?:set|start|create)(?: a)? (?:timer(?: for)? )?(\d+)[ -]?(second|minute|hour|sec|min|hr)s?(?: timer)?$""")
    private val contact = Regex("""(?i)^(?:send|message|text)\s+(.{1,60}?)\s+['"“‘](.{1,1200})['"”’](?:\s+(?:on|via|using)\s+whats\s?app)?$""")
    private val contactFirst = Regex("""(?i)^(?:whats\s?app|send a whats\s?app message to)\s+(.+?)(?:\s*:\s*|\s+['"“‘])(.+?)['"”’]?$""")
    private val search = Regex("""(?i)^(?:open )?(youtube|(?:the )?(?:google )?play store|(?:google )?maps)(?:(?: and)?(?: search(?: for)?| find| look up)| for) (.+)$""")
    private val searchLast = Regex("""(?i)^(?:search(?: for)?|find|look up) (.+) (?:on|in) (youtube|(?:the )?(?:google )?play store|(?:google )?maps)$""")
    private val setting = Regex("""(?i)^(?:open|show|go to|take me to)(?: the)? (wi-?fi|wi fi|bluetooth|display|sound|network|apps|notifications?|battery|storage|date|location|accessibility)(?: settings| page)?$""")
    private val appSettings = Regex("""(?i)^(?:open|show|go to) (.+?) (notification settings|app info|app settings)$""")
    private val app = Regex("""(?i)^(?:open|launch|start) (?:the )?([\p{L}\p{N} ._-]{1,52}?)(?: app)?$""")
    private val dial = Regex("""(?i)^(?:dial|call|open (?:the )?dialer (?:for|with)) (\+?[0-9 ()-]{3,22})$""")
    private val compound = Regex("""(?i)\b(?:and then|then|afterwards|and (?:send|set|open|tap|scroll|delete|turn|enable|disable|sign|download|install|go|type|buy|call|pay|share|calculate))\b""")

    fun parse(task: String, instructions: String = ""): Act? {
        if (Guard.mode(task) != Mode.ACT || Guard.secretText(task)) return null
        val text = task.trim().replace(Regex("(?i)^(please |could you |can you )+"), "").trimEnd('.', '!', '?')
        val lower = text.lowercase(Locale.ROOT)
        val msg = contact.matchEntire(text) ?: contactFirst.matchEntire(text)
        if (msg != null && (lower.replace(" ", "").contains("whatsapp") ||
                instructions.contains("use whatsapp", true))) {
            var target = msg.groupValues[1].trim()
            val alias = Regex("(?i)(?:^|[.,;\\n]\\s*)" + Regex.escape(target) + " is saved as ([^.,;\\n]+)")
                .find(instructions)
            if (alias != null) target = alias.groupValues[1].trim()
            return Act("whatsapp", "contact" to target, "message" to msg.groupValues[2])
        }
        if (compound.containsMatchIn(text)) return null
        alarm.matchEntire(text)?.let { m ->
            val raw = m.groupValues[1].toInt()
            val min = m.groupValues[2].toIntOrNull() ?: 0
            val whenAm = m.groupValues[3].lowercase(Locale.ROOT)
            if (min > 59 || whenAm.isNotBlank() && raw !in 1..12 || raw !in 0..23) return null
            if (whenAm.isEmpty() && m.groupValues[2].isEmpty() && raw in 1..12) return null
            val hour = if (whenAm.isBlank()) raw else raw % 12 + if (whenAm.startsWith("p")) 12 else 0
            return Act("alarm", "hour" to hour, "minute" to min, "tomorrow" to ("tomorrow" in lower))
        }
        timer.matchEntire(text)?.let {
            val unit = when (it.groupValues[2].lowercase().first()) { 'm' -> 60; 'h' -> 3600; else -> 1 }
            val amount = it.groupValues[1].toIntOrNull() ?: return null
            if ("timer" in lower && amount in 1..(86400 / unit)) return Act("timer", "seconds" to amount * unit)
        }
        fun query(site: String, phrase: String) = Act(when {
            site.contains("youtube",true) -> "youtube"
            site.contains("maps",true) -> "maps"
            else -> "play_store"
        }, "query" to phrase.trim())
        search.matchEntire(text)?.let { return query(it.groupValues[1], it.groupValues[2]) }
        searchLast.matchEntire(text)?.let { return query(it.groupValues[2], it.groupValues[1]) }
        setting.matchEntire(text)?.let {
            val page = Apps.normalize(it.groupValues[1]).let { word -> if (word == "notification") "notifications" else word }
            return Act("settings", "page" to page)
        }
        appSettings.matchEntire(text)?.let {
            val page = if (it.groupValues[2].startsWith("notif",true)) "app_notifications" else "app_info"
            return Act("settings", "page" to page, "app" to it.groupValues[1])
        }
        dial.matchEntire(text)?.let { return Act("dial", "number" to it.groupValues[1]) }
        if (lower in listOf("open settings", "open the settings", "open phone settings", "go to settings"))
            return Act("settings", "page" to "main")
        if (lower in listOf("go home", "go to home screen", "go to the home screen")) return Act("home")
        if (lower in listOf("go back", "back")) return Act("back")
        if (lower in listOf("open quick settings", "show quick settings")) return Act("quick_settings")
        if (lower in listOf("open recent apps","show recent apps","open recents")) return Act("recents")
        if (lower.contains(" and ") || lower.contains(" search ") || lower.contains(" for ")) return null
        app.matchEntire(text)?.let { return Act("open_app", "name" to it.groupValues[1].trim()) }
        return null
    }
}
