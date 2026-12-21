package io.github.anugrah55.muk

/** A generic settings switch has the same resource ID for every app. Bind it to the
 * requested app title and its current state before showing any advice. */
object Guide {
    private val question = Regex(
        """(?i)\b(?:turn|switch)\s+(on|off)\s+(?:the\s+)?([\p{L}\p{N} ._-]{1,48}?)\s+notifications?\s*[?.!]*$"""
    )
    private const val SETTINGS = "com.android.settings"

    fun waitingForSettings(task: String, s: Screen): Boolean {
        if (s.app != SETTINGS || s.hasSecret) return false
        val match = question.find(task.trim()) ?: return false
        val name = match.groupValues[2].trim()
        return (s.activity.contains("AppNotification",true) ||
            s.elements.any { it.owner == SETTINGS && it.label.equals(name,true) }) &&
            mainSwitch(s,name) == null
    }

    private fun mainSwitch(s: Screen, app: String): Element? {
        if (s.app != SETTINGS || s.hasSecret ||
            s.elements.none { it.owner == SETTINGS && it.label.equals(app,true) }) return null
        return s.elements.singleOrNull {
            it.owner == SETTINGS && it.checked != null &&
                (it.label.substringBefore(" · ").equals("Allow notifications",true) ||
                    it.viewId.endsWith("/switch_widget") && s.activity.contains("AppNotification"))
        }
    }

    /** No app launch and no upload of an unrelated screen when the user wants directions. */
    fun directions(task: String, s: Screen): Act? {
        val m = question.find(task.trim()) ?: return null
        val app = m.groupValues[2].trim()
        if (mainSwitch(s,app) != null) return null
        val path = "Open Settings → Apps → " + app + " → Notifications. Set Allow notifications to " +
            m.groupValues[1].lowercase() + "."
        val target = when {
            s.app == SETTINGS && s.elements.any { it.label.equals(app,true) } &&
                s.activity.contains("ApplicationDetails",true) -> "Notifications"
            s.app == SETTINGS && s.elements.any { it.label.equals("Settings",true) } -> "Apps"
            s.app.contains("launcher") -> "Settings"
            else -> null
        }
        val e = s.elements.singleOrNull { it.label.equals(target,true) && it.enabled && it.owner == s.app }
        return if (e != null && !s.hasSecret) Act("highlight","id" to e.id,"note" to path)
            else Act("done","summary" to path)
    }

    private val brightness = Regex("""(?i)^(?:(?:where|how) (?:do|can|should) i (?:adjust|set|change|find)|where is|highlight|show me) (?:the |my )?(?:screen )?brightness(?: slider)?[?!.]?$""")

    fun direct(task: String, s: Screen): Act? {
        if (s.hasSecret) return null
        if (brightness.matches(task.trim())) {
            val slider = GoalCheck.brightnessSlider(s) ?: return null
            val note = if (slider.enabled) "Drag this brightness slider left to dim the screen or right to brighten it."
                else "This brightness slider is currently locked."
            return Act("highlight","id" to slider.id,"note" to note)
        }
        return notification(task, s)
    }

    fun verify(task: String, s: Screen, proposed: Act): Act {
        if (proposed.tool !in setOf("highlight","done","ask_user")) return proposed
        return notification(task, s) ?: directions(task, s) ?: proposed
    }

    private fun notification(task: String, s: Screen): Act? {
        val m = question.find(task.trim()) ?: return null
        val app = m.groupValues[2].trim()
        val toggle = mainSwitch(s,app) ?: return null
        val desired = m.groupValues[1].lowercase()
        val state = if (toggle.checked == true) "on" else "off"
        val note = when {
            state == desired -> "$app notifications are already $state. Leave this switch as it is."
            !toggle.enabled -> "Allow notifications is locked. $app notifications are currently $state."
            else -> "Tap Allow notifications to turn $app notifications $desired. They’re currently $state."
        }
        return Act("highlight","id" to toggle.id,"note" to note)
    }
}
