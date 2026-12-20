package io.github.anugrah55.muk

import kotlin.math.abs

/** Visible contradictions are stronger evidence than a model's success message. */
object GoalCheck {
    private val brightness = Regex("""(?i)\bbrightness(?:\s+to)?(?:\s+(?:about|around|roughly))?\s+(\d{1,3})\s*(?:%|percent)""")

    fun unmet(task: String, s: Screen): String? {
        val calculation = Arithmetic.parse(task)
        if (calculation != null && s.app == Arithmetic.PACKAGE && !calculation.verified(s))
            return calculation.advice(s)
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
