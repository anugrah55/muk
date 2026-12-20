package io.github.anugrah55.muk

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale

private fun digest(s: String) = MessageDigest.getInstance("SHA-256")
    .digest(s.toByteArray()).joinToString("") { (it.toInt() and 255).toString(16).padStart(2,'0') }

private fun normal(s: String) = s.trim().lowercase(Locale.ROOT)
    .replace(Regex("""\s+"""), " ").trimEnd('.', '!', '?')

/** A fresh literal supplies every private slot. No old contact, number, message or search is substituted. */
data class TaskPattern(val id: String, val title: String, val app: String, val localTool: String) {
    companion object {
        fun create(o: RunOptions, screen: Screen, literal: Act?): TaskPattern {
            val route = literal?.tool.orEmpty()
            val title = when (route) {
                "whatsapp" -> "WhatsApp · contact and message"
                "dial" -> "Dialer · phone number"
                "alarm" -> "Clock · alarm time"
                "timer" -> "Clock · timer duration"
                "youtube" -> "YouTube · search"
                "play_store" -> "Play Store · search"
                "maps" -> "Maps · search"
                else -> o.task.trim()
            }
            val app = when (route) {
                "whatsapp", "dial", "youtube", "play_store", "maps" -> route
                "alarm", "timer" -> "clock"
                "open_app" -> normal(literal!!["name"])
                "settings" -> "settings/" + literal!!["page"] + "/" + normal(literal["app"])
                else -> screen.app
            }
            val key = JSONArray(listOf(o.mode.name, app, route, normal(title), o.preferences)).toString()
            return TaskPattern(digest(key), title.take(160), app, route)
        }
    }
}

/** A complete text observation, including control states but excluding motion, IDs and coordinates. */
fun Screen.contentKey(): String {
    val fields = JSONArray()
    for (e in elements) fields.put(JSONArray(listOf(e.owner, e.role, e.viewId, e.label, e.enabled,
        e.clickable, e.editable, e.scrollable, e.checked.toString(), e.progress?.current?.toString().orEmpty())))
    return digest(JSONArray(listOf(app, fields)).toString())
}

data class Target(
    val pkg: String, val viewId: String, val role: String, val label: String, val checked: String,
    val slider: Boolean
) {
    fun matches(e: Element) = e.enabled && !e.secret && e.owner == pkg && e.role == role &&
        (viewId.isEmpty() || viewId == e.viewId) && (if (slider) e.progress != null else label == e.label) &&
        e.checked.toString() == checked

    fun json() = JSONObject().put("pkg",pkg).put("view",viewId).put("role",role)
        .put("label",label).put("checked",checked).put("slider",slider)

    companion object {
        fun from(e: Element, tool: String): Target? {
            val slider = tool == "set_value" && e.viewId.isNotBlank() && e.progress != null
            if (e.viewId.isBlank() && e.label.isBlank() || e.secret) return null
            return Target(e.owner, e.viewId, e.role, if (slider) "" else e.label,
                e.checked.toString(), slider)
        }
        fun parse(v: JSONObject) = Target(v.getString("pkg"), v.getString("view"), v.getString("role"),
            v.getString("label"), v.getString("checked"), v.getBoolean("slider"))
    }
}

data class SavedStep(val app: String, val action: Act, val target: Target?) {
    fun resolve(screen: Screen): Act? {
        if (screen.app != app || screen.hasSecret || Guard.sensitiveApp(screen.app)) return null
        if (target == null) return runCatching { Tools.checked(action) }.getOrNull()
        val e = screen.elements.singleOrNull(target::matches) ?: return null
        return runCatching { Tools.checked(action.retarget(e.id)) }.getOrNull()
    }

    fun json() = JSONObject().put("app", app).put("action", action.json()).put("target", target?.json())

    companion object {
        fun remember(s: Screen, a: Act): SavedStep? {
            if (s.app.isBlank() || s.hasSecret || Guard.privatePackage(s.app) ||
                a.tool in setOf("tap_xy", "swipe", "type", "submit", "whatsapp", "dial", "timer", "alarm") ||
                a.tool == "scroll" && a.id == null) return null
            val target = if (a.usesElement) Target.from(s.element(a.id) ?: return null, a.tool) ?: return null else null
            if (target != null && s.elements.count(target::matches) != 1) return null
            return SavedStep(s.app, a.copy(args = a.args - "id"), target)
        }
        fun parse(v: JSONObject): SavedStep {
            val target = v.optJSONObject("target")?.let(Target::parse)
            val obj = v.getJSONObject("action")
            if (target != null) obj.put("id", 1)
            val a = Tools.parse(obj)
            require((target != null) == a.usesElement)
            return SavedStep(v.getString("app"), a.copy(args = a.args - "id"), target)
        }
    }
}

data class Recipe(
    val pattern: TaskPattern, val steps: List<SavedStep>,
    val finalKey: String = "", val answer: String = ""
) {
    fun json() = JSONObject().put("id",pattern.id).put("title",pattern.title).put("app",pattern.app)
        .put("local",pattern.localTool).put("steps",JSONArray(steps.map(SavedStep::json)))
        .put("end",finalKey).put("answer",answer)

    /** Parameterized shortcut records contain the tool name. Arguments are parsed from this task. */
    fun bind(literal: Act?) = literal?.takeIf { it.tool == pattern.localTool && steps.isEmpty() }

    companion object {
        fun parse(v: JSONObject): Recipe {
            val pattern = TaskPattern(v.getString("id"),v.getString("title"),v.getString("app"),v.getString("local"))
            val array = v.getJSONArray("steps")
            require(array.length() <= 25)
            return Recipe(pattern,(0 until array.length()).map { SavedStep.parse(array.getJSONObject(it)) },
                v.getString("end"),v.getString("answer"))
        }
    }
}

class Recording {
    private val steps = mutableListOf<SavedStep>()
    private var usable = true
    var last: Screen? = null
    fun note(screen: Screen, a: Act) {
        val step = SavedStep.remember(screen, a)
        if (step != null) steps.add(step) else usable = false
    }
    fun recipe(pattern: TaskPattern, report: RunReport): Recipe? {
        if (report.replay || report.options.previewAlarm || report.options.cloud) return null
        if (pattern.localTool.isNotEmpty() && (report.status in setOf("confirmed","done") ||
                report.options.eval && report.status == "gate")) return Recipe(pattern, emptyList())
        if (!usable || report.status != "done" || report.steps.any { !it.ok } || report.gates > 0 ||
            Guard.privatePackage(pattern.app) || Guard.personal(pattern.title) || Guard.secretText(report.summary)) return null
        val screen = last ?: return null
        if (screen.hasSecret || Guard.privatePackage(screen.app)) return null
        val reading = report.options.mode != Mode.ACT
        if (reading && !screen.complete) return null
        if (steps.lastOrNull()?.action?.tool == "highlight") return Recipe(pattern, steps.toList(), screen.contentKey())
        if (reading && (report.images > 0 || screen.poor || screen.elements.any { Guard.personal(it.label) })) return null
        if (!reading && steps.isEmpty()) return null
        return Recipe(pattern, steps.toList(), screen.contentKey(), if (reading) report.summary else "")
    }
}
