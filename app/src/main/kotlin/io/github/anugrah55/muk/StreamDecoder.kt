package io.github.anugrah55.muk

import org.json.JSONObject

/**
 * Delimit complete JSON objects independently of token and packet boundaries.
 * Only complete top-level actions or an actions array are executable.
 */
class StreamDecoder {
    private val buffer = StringBuilder()
    private var quoted = false
    private var escaped = false
    private var depth = 0
    private var start = -1
    private var count = 0
    private var wrapped = false
    private var nested = -1

    fun append(s: String, emit: (Act) -> Unit) {
        for (c in s) {
            check(buffer.length < 32768) { "Response exceeded the action limit" }
            buffer.append(c)
            if (quoted) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') quoted = false
                continue
            }
            when (c) {
                '"' -> quoted = true
                '{' -> {
                    depth++
                    if (depth == 1) {
                        start = buffer.lastIndex
                        wrapped = false
                    } else if (depth == 2) {
                        val prefix = buffer.substring(start, buffer.lastIndex)
                        if (!wrapped) wrapped = prefix.matches(Regex("""\{\s*"actions"\s*:\s*\[\s*"""))
                        require(wrapped)
                        nested = buffer.lastIndex
                    } else error("Nested arguments are unsupported")
                }
                '}' -> {
                    require(depth > 0)
                    val index = if (depth == 2) nested else start
                    if (depth == 2 || !wrapped) {
                        val obj = JSONObject(buffer.substring(index))
                        val action = Tools.parse(obj)
                        if (++count <= 4) emit(action)
                    }
                    depth--
                }
            }
        }
    }
}
