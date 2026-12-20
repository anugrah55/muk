package io.github.anugrah55.muk

/** Coordinates are display pixels. Model gestures use a separate 0–1000 grid. */
data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val x get() = (left + right) / 2
    val y get() = (top + bottom) / 2
    val width get() = right - left
    val height get() = bottom - top
    fun contains(x: Int, y: Int) = x in left until right && y in top until bottom
    override fun toString() = "$left,$top,$right,$bottom"
}

data class Range(val min: Float, val max: Float, val current: Float)

data class Element(
    val id: Int, val role: String, val label: String, val viewId: String, val bounds: Box,
    val clickable: Boolean = false, val editable: Boolean = false, val scrollable: Boolean = false,
    val checked: Boolean? = null, val focused: Boolean = false, val progress: Range? = null,
    val enabled: Boolean = true, val secret: Boolean = false, val context: String = "",
    val owner: String = "", val window: Int = -1
) {
    val identity get() = listOf(owner, role, viewId, label, context)
    fun line() = buildString {
        append("$id $role")
        if (viewId.isNotBlank()) append("#" + viewId.substringAfterLast('/'))
        if (label.isNotBlank()) append(" " + label.replace('\n', ' '))
        if (clickable) append(" [tap]")
        if (editable) append(" [edit]")
        if (scrollable) append(" [scroll]")
        if (checked != null) append(if (checked) " [on]" else " [off]")
        if (focused) append(" [focus]")
        if (!enabled) append(" [disabled]")
        if (secret) append(" [private]")
        if (progress != null) append(" [${progress.current}/${progress.max}]")
        append(" @$bounds")
    }
}

data class Screen(
    val app: String, val activity: String, val elements: List<Element>,
    val width: Int, val height: Int, val privateWindow: Boolean = false, val complete: Boolean = true
) {
    fun element(id: Int?) = elements.firstOrNull { it.id == id }
    val fingerprint by lazy { listOf(app, activity, elements).hashCode() }
    val hasSecret get() = privateWindow || elements.any { it.secret }
    val poor get() = elements.count { it.label.isNotEmpty() || it.editable || it.progress != null } < 3
    fun compact(maxChars: Int = 5200) = buildString {
        appendLine("$app $activity ${width}x$height")
        for (e in elements) {
            val line = e.line()
            if (length + line.length > maxChars) {
                appendLine("…")
                break
            }
            appendLine(line)
        }
    }
}

/** Redact before text reaches any log or planner, including the debug dump. */
object Redact {
    private val code = Regex("""(?i)\b(otp|passcode|verification code|one.time (?:code|password)|cvv|password|pin)\b""")
    private val number = Regex("""(?<!\p{N})(?:\p{N}[\s._-]?){13,19}(?!\p{N})""")
    private val hidden = Regex("""\p{Cf}""")
    private val key = Regex("""(?:gsk_|AIza|AQ\.|sk-(?:or-)?)[A-Za-z0-9_-]{12,}""")
    fun privateText(s: String): Boolean {
        val clean = s.replace(hidden, "")
        return code.containsMatchIn(clean) || number.containsMatchIn(clean) || key.containsMatchIn(clean)
    }
    fun safe(s: String) = if (privateText(s)) "[private]" else s.replace(Regex("""\s+"""), " ").trim()
}
