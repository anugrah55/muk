package io.github.anugrah55.muk

import kotlin.math.abs

/** Visible contradictions are stronger evidence than a model's success message. */
object GoalCheck {
    private val brightness = Regex("""(?i)\bbrightness(?:\s+to)?(?:\s+(?:about|around|roughly))?\s+(\d{1,3})\s*(?:%|percent)""")

    private val themeRequest = Regex("""(?i)^(?:(?:please )?(?:open settings and )?(?:turn on|enable|switch to) (?:the )?(dark|light) mode(?: and )?)?(?:(?:set|change|adjust) (?:the )?(?:screen )?brightness(?: to)?(?: about| around| roughly)? (\d{1,3})\s*(?:%|percent))?[.!]?$""")

    private const val SETTINGS = "com.android.settings"

    private fun selected(s: Screen, theme: String) = s.elements.any { it.owner == SETTINGS &&
        (it.label.equals("$theme selected", true) || it.label.equals(theme, true) && it.checked == true) }

    fun brightnessSlider(s: Screen): Element? {
        if (s.app != SETTINGS || s.hasSecret) return null
        return s.elements.singleOrNull { it.owner == SETTINGS && it.progress != null &&
            it.viewId.substringAfterLast('/') in setOf("brightness_seekbar", "brightness_slider") }
    }

    private fun percent(slider: Element): Float? {
        val r = slider.progress ?: return null
        if (r.max <= r.min) return null
        return (100f * (r.current - r.min) / (r.max - r.min)).takeIf { it in 0f..100f }
    }

    /** Only a literal target and a uniquely identified Settings control qualify. Never
     * guess a slider position, turn off a lock, or jump to another page repeatedly. */
    fun direct(task: String, s: Screen, mayNavigate: Boolean): Act? {
        if (s.hasSecret || Guard.sensitiveApp(s.app)) return null
        val m = themeRequest.matchEntire(task.trim()) ?: return null
        val theme = m.groupValues[1]
        val target = m.groupValues[2].toIntOrNull()
        if (target != null && target !in 0..100 || target == null && theme.isBlank()) return null
        val slider = brightnessSlider(s)
        if (s.app != SETTINGS || !s.activity.contains("display",true) && slider == null) {
            return if (mayNavigate) Act("settings","page" to "display") else null
        }
        if (theme.isNotBlank() && !selected(s,theme)) {
            val choice = s.elements.singleOrNull { it.owner == SETTINGS && it.clickable &&
                (it.label.equals("$theme not selected",true) ||
                    it.label.equals(theme,true) && it.checked == false) } ?: return null
            if (!choice.enabled) return Act("ask_user","question" to
                "Android has locked the $theme mode control. Please check Display and Power saving.")
            return Act("tap","id" to choice.id)
        }
        if (target == null || slider == null || !slider.enabled) return null
        val actual = percent(slider) ?: return null
        return if (abs(actual-target) > 3) Act("set_value","id" to slider.id,"value" to target) else null
    }

    /** A positive check only covers complete, single-purpose requests. No model affirmation required. */
    fun verified(task: String, s: Screen): String? {
        if (s.hasSecret) return null
        if (s.app == Arithmetic.PACKAGE) {
            val math = Arithmetic.parse(task) ?: return null
            if (math.verified(s)) return "Calculator shows " + math.answer + "."
        }
        if (s.app != "com.android.settings") return null
        val m = themeRequest.matchEntire(task.trim()) ?: return null
        val theme = m.groupValues[1]
        val percent = m.groupValues[2].toIntOrNull()
        val evidence = mutableListOf<String>()
        if (theme.isNotBlank()) {
            if (!selected(s, theme)) return null
            evidence += theme.replaceFirstChar { it.titlecase() } + " mode is selected."
        }
        if (percent != null) {
            val slider = brightnessSlider(s) ?: return null
            val actual = percent(slider) ?: return null
            if (percent !in 0..100 || abs(actual - percent) > 3) return null
            evidence += "Brightness is about " + kotlin.math.round(actual).toInt() + "%."
        }
        return evidence.joinToString(" ").takeIf { it.isNotBlank() }
    }

    private val imperative = Regex("""(?i)^(?:(?:please|could you|can you) )*(?:dismiss|close|open|launch|change|set|adjust|enter|type|go|switch|turn|start|stop|scroll|move|tap|press|pick|select|calculate|split|divide|search|find|play|send|post|delete|install|add|remove|create)\b""")
    private val dismiss = Regex("""(?i)\b(dismiss|close|hide|banner|popup|pop-up|promotion)\b""")
    private val tutorial = Regex("""(?i)\b(?:you (?:can|need to|should|must)|please (?:tap|open|type|enter)|(?:^|, )(?:type|press|click|tap|enter) |not visible|no .{1,42}visible|could(?:n.t| not) find|cannot find|unable to)\b""")

    fun visualTarget(task: String) = dismiss.containsMatchIn(task)

    fun unproven(task: String, summary: String, steps: List<StepTiming>): String? {
        if (!imperative.containsMatchIn(task.trim())) return null
        val performed = steps.any { it.ok && it.tool !in Tools.readOnly }
        return when {
            !performed -> "No action has succeeded yet. Look again for the requested target. Use ask_user if it cannot be verified."
            steps.lastOrNull()?.ok == false -> "The last action failed. Check the visible state, or ask the user."
            tutorial.containsMatchIn(summary) -> "Instructions do not complete an action. Execute the remaining request if safe or use ask_user."
            else -> null
        }
    }

    fun unmet(task: String, s: Screen): String? {
        val calculation = Arithmetic.parse(task)
        if (calculation != null && s.app == Arithmetic.PACKAGE && !calculation.verified(s))
            return calculation.advice(s)
        val requested = themeRequest.matchEntire(task.trim())
        if (requested != null && (s.app == "com.android.settings" || requested.groupValues[1].isNotBlank()) &&
            requested.groupValues.drop(1).any(String::isNotEmpty) && verified(task, s) == null) {
            return "Check Display. The requested theme and brightness have not all been verified. Respect locked controls."
        }
        for (e in s.elements) {
            if (e.checked == null || !e.enabled) continue
            val label = e.label.substringBefore(" · ").lowercase().trim()
            if (label.length !in 3..80 || label in listOf("off","on","selected","not selected")) continue
            val name = Regex.escape(label)
            val on = Regex("""(?i)\b(turn on|switch on|enable)\s+(?:the\s+)?$name\b""").containsMatchIn(task)
            val off = Regex("""(?i)\b(turn off|switch off|disable)\s+(?:the\s+)?$name\b""").containsMatchIn(task)
            if (on != off && on != e.checked) return "Control #" + e.id + " still " +
                (if (e.checked) "on" else "off") + ". Check the unfinished task."
        }
        val percent = brightness.find(task)?.groupValues?.get(1)?.toIntOrNull()
        if (percent != null && percent in 0..100) {
            val slider = s.elements.singleOrNull { it.progress != null && it.viewId.contains("brightness",true) }
            val r = slider?.progress
            if (r != null && r.max > r.min && abs((r.current - r.min) * 100 / (r.max - r.min) - percent) > 4)
                return "Brightness slider #" + slider.id + " has not reached $percent%."
        }
        return null
    }
}
