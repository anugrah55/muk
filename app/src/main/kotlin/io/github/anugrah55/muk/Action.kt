package io.github.anugrah55.muk

import org.json.JSONArray
import org.json.JSONObject

/** A closed, flat vocabulary shared by the panel, streaming decoder and saved tasks. */
data class Act(val tool: String, val args: Map<String, String> = emptyMap()) {
    constructor(tool: String, vararg pairs: Pair<String, Any>) :
        this(tool, pairs.associate { it.first to it.second.toString() })

    operator fun get(key: String) = args[key].orEmpty()
    fun num(key: String) = get(key).toIntOrNull() ?: error("Expected an integer for $key")
    val id get() = get("id").toIntOrNull()
    val usesElement get() = id != null
    fun retarget(id: Int) = copy(args = args + ("id" to id.toString()))
    fun json(): JSONObject = JSONObject().put("tool", tool).also { obj ->
        args.forEach { (k, v) ->
            obj.put(k, when {
                k in Tools.integers && v != "screen" -> v.toInt()
                k == "tomorrow" -> v.toBooleanStrict()
                else -> v
            })
        }
    }
    fun description(target: Element?) = label() + when (tool) {
        "youtube", "maps", "play_store" -> " · “" + get("query") + "”"
        "alarm" -> if (get("tomorrow").toBoolean()) " tomorrow" else " at the next occurrence"
        "timer" -> " · " + get("seconds") + " seconds"
        "settings" -> get("app").takeIf(String::isNotBlank)?.let { " · $it" }.orEmpty()
        "scroll" -> " · " + get("dir")
        "wait" -> " · " + get("ms") + " ms"
        "type" -> " · “" + get("text") + "”"
        else -> target?.label?.takeIf(String::isNotEmpty)?.let { " · " + it.take(120) }.orEmpty()
    }
    fun label() = when (tool) {
        "open_app" -> "Opening " + get("name")
        "settings" -> "Opening " + get("page").replace('_', ' ')
        "alarm" -> "Setting alarm for %02d:%02d".format(num("hour"), num("minute"))
        "timer" -> "Setting timer"
        "youtube" -> "Searching YouTube"
        "play_store" -> "Searching Play Store"
        "maps" -> "Opening Maps"
        "dial" -> "Opening dialer"
        "whatsapp" -> "Opening WhatsApp"
        "highlight" -> "Showing a control"
        "set_value" -> "Adjusting to " + get("value") + "%"
        "type" -> "Entering text"
        "done" -> "Done"
        "ask_user" -> "Waiting for you"
        else -> tool.replace('_', ' ').replaceFirstChar { it.titlecase() } + (id?.let { " #$it" } ?: "")
    }
}

object Tools {
    // Optional fields end in ?. No tool accepts an arbitrary intent, URI, shell command or package.
    val formats = linkedMapOf(
        "tap" to "id", "tap_xy" to "x y", "long_press" to "id", "type" to "id text",
        "submit" to "id", "set_value" to "id value", "scroll" to "id dir",
        "swipe" to "x1 y1 x2 y2", "back" to "", "home" to "", "recents" to "",
        "notifications" to "", "quick_settings" to "", "open_app" to "name",
        "wait" to "ms", "highlight" to "id note", "ask_user" to "question", "done" to "summary",
        "settings" to "page app?", "alarm" to "hour minute tomorrow? label?",
        "timer" to "seconds label?", "youtube" to "query", "play_store" to "query",
        "whatsapp" to "contact message", "dial" to "number", "maps" to "query",
        "screenshot" to ""
    )
    val integers = setOf("id", "x", "y", "x1", "y1", "x2", "y2", "value", "ms", "hour", "minute", "seconds")
    val pages = listOf("main", "display", "wifi", "bluetooth", "sound", "network", "battery",
        "apps", "app_info", "app_notifications", "notifications", "accessibility", "location", "date", "storage")
    val directions = listOf("up", "down", "left", "right")
    val readOnly = setOf("highlight", "ask_user", "done", "screenshot", "wait")
    val navigation = setOf("open_app", "settings", "alarm", "timer", "youtube", "play_store",
        "maps", "dial", "whatsapp", "home", "back", "recents", "notifications", "quick_settings")
    val shortcuts = setOf("settings", "alarm", "timer", "youtube", "play_store", "whatsapp", "dial", "maps")
    val signature get() = formats.entries.joinToString(" ") { (k, v) -> k + "(" + v.replace(' ', ',') + ")" }
    fun fields(tool: String) = formats.getValue(tool).split(" ").filter(String::isNotEmpty)

    fun parse(obj: JSONObject): Act {
        val tool = obj.getString("tool")
        require(tool in formats) { "Unknown action" }
        val args = obj.keys().asSequence().filter { it != "tool" }.associateWith { key ->
            val v = obj.get(key)
            require(v is String || v is Number && key in integers || v is Boolean && key == "tomorrow")
            v.toString()
        }
        return checked(Act(tool, args))
    }

    fun checked(a: Act): Act {
        val spec = fields(a.tool)
        val names = spec.map { it.removeSuffix("?") }
        require(a.args.keys.all { it in names })
        require(spec.filterNot { it.endsWith('?') }.all { a[it].isNotBlank() })
        for ((k, v) in a.args) {
            require(v.length in 1..2000 && v.none { it == '\u0000' })
            when (k) {
                "id" -> if (a.tool != "scroll" || v != "screen") require(a.num(k) in 1..300)
                "x", "y", "x1", "x2", "y1", "y2" -> require(a.num(k) in 0..1000)
                "value" -> require(a.num(k) in 0..100)
                "hour" -> require(a.num(k) in 0..23)
                "minute" -> require(a.num(k) in 0..59)
                "seconds" -> require(a.num(k) in 1..86400)
                "ms" -> require(a.num(k) in 1..5000)
                "tomorrow" -> v.toBooleanStrict()
                "page" -> require(v in pages)
                "dir" -> require(v in directions)
                "number" -> require(v.matches(Regex("""\+?[0-9 ()-]{3,22}""")))
            }
        }
        if (a.tool == "settings" && a["page"] in listOf("app_notifications", "app_info")) require(a["app"].isNotBlank())
        return a
    }

    fun schema(): JSONObject = JSONObject().put("oneOf", JSONArray(formats.keys.map { tool ->
        val spec = fields(tool)
        val properties = JSONObject().put("tool", JSONObject().put("const", tool))
        for (field in spec) {
            val k = field.removeSuffix("?")
            val type = when (k) {
                in integers -> "integer"
                "tomorrow" -> "boolean"
                else -> "string"
            }
            val shape = JSONObject().put("type", type)
            val range = when (k) {
                "id" -> 1..300
                "hour" -> 0..23
                "minute" -> 0..59
                "seconds" -> 1..86400
                "ms" -> 1..5000
                "value" -> 0..100
                in integers -> 0..1000
                else -> null
            }
            if (range != null) shape.put("minimum", range.first).put("maximum", range.last)
            if (type == "string") shape.put("minLength", 1).put("maxLength", 2000)
            if (k == "page") shape.put("enum", JSONArray(pages))
            if (k == "dir") shape.put("enum", JSONArray(directions))
            if (k == "id" && tool == "scroll") properties.put(k, JSONObject().put("oneOf",
                JSONArray().put(shape).put(JSONObject().put("const", "screen"))))
            else properties.put(k, shape)
        }
        JSONObject().put("type", "object").put("properties", properties)
            .put("required", JSONArray(listOf("tool") + spec.filterNot { it.endsWith('?') }))
            .put("additionalProperties", false)
    }))
}
