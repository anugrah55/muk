package io.github.anugrah55.muk

import kotlin.math.abs

/** Visible contradictions are stronger evidence than a model's success message. */
object GoalCheck {
    private val brightness = Regex("""(?i)\bbrightness(?:\s+to)?(?:\s+(?:about|around|roughly))?\s+(\d{1,3})\s*(?:%|percent)""")

    private val themeRequest = Regex("""(?i)^(?:(?:please )?(?:open settings and )?(?:turn on|enable|switch to) (?:the )?(dark|light) mode(?: and )?)?(?:(?:set|change|adjust) (?:the )?(?:screen )?brightness(?: to)?(?: about| around| roughly)? (\d{1,3})\s*(?:%|percent))?[.!]?$""")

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
            val selected = s.elements.any { it.owner == s.app &&
                (it.label.equals("$theme selected",true) ||
                    it.label.equals(theme,true) && it.checked == true) }
            if (!selected) return null
            evidence += theme.replaceFirstChar { it.titlecase() } + " mode is selected."
        }
        if (percent != null) {
            val slider = s.elements.singleOrNull { it.owner == s.app && it.progress != null &&
                it.viewId.contains("brightness",true) }?.progress ?: return null
            if (slider.max <= slider.min || percent !in 0..100) return null
            val actual = 100f * (slider.current - slider.min) / (slider.max - slider.min)
            if (!actual.isFinite() || abs(actual-percent) > 3) return null
            evidence += "Brightness is about " + kotlin.math.round(actual).toInt() + "%."
        }
        return evidence.joinToString(" ").takeIf { it.isNotBlank() }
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
