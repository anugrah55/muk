package io.github.anugrah55.muk

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSource
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlin.time.TimeSource

data class Prompt(val system: String, val user: String, val jpegBase64: String? = null, val privateScreen: Boolean = false) {
    val estimate get() = (system.length + user.length) / 3 + 512 + if (jpegBase64 != null) 2048 else 0
}

class ModelFailure(val explanation: String, val status: Int = 0, val retryMs: Long = 0) : Exception(explanation)
class ModelTiming(val provider: String, val image: Boolean = false) {
    var sentAt = 0L
    @Volatile var firstMs: Long? = null
    @Volatile var totalMs = 0L
    @Volatile var tokens: Int? = null
    var actions = 0
    var status = "starting"
}

class ChatClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false)
        .connectTimeout(4, TimeUnit.SECONDS).readTimeout(13, TimeUnit.SECONDS)
        .callTimeout(24, TimeUnit.SECONDS).build()
) {
    fun warm(p: Provider): Call {
        // No key, cookies, user content or model request. Reuse the same TLS connection.
        val req = Request.Builder().url(p.base.trimEnd('/') + "/").head().build()
        return http.newCall(req).also { call ->
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = Unit
                override fun onResponse(call: Call, response: Response) = response.close()
            })
        }
    }

    private fun payload(p: Provider, q: Prompt): JSONObject {
        val content: Any = if (q.jpegBase64 == null) q.user else JSONArray()
            .put(JSONObject().put("type", "text").put("text", q.user))
            .put(JSONObject().put("type", "image_url").put("image_url",
                JSONObject().put("url", "data:image/jpeg;base64," + q.jpegBase64)))
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", q.system))
            .put(JSONObject().put("role", "user").put("content", content))
        return JSONObject().put("model", p.model).put("messages", messages).put("stream", true)
            .put("max_tokens", 512).apply {
                if (p.id == "groq" && p.model.startsWith("qwen/")) put("reasoning_effort", "none")
                if (p.id == "router") {
                    put("provider", JSONObject().put("data_collection", "deny")
                        .put("max_price", JSONObject().put("prompt", 0).put("completion", 0)))
                }
            }
    }

    fun request(p: Provider, key: String, q: Prompt) = Request.Builder()
        .url(p.endpoint).header("Authorization", "Bearer $key")
        .header("Accept", "text/event-stream").header("Cache-Control", "no-store")
        .post(payload(p, q).toString().toRequestBody("application/json".toMediaType())).build()

    /** The reader runs on OkHttp's dispatcher. Cancelling the consuming coroutine closes the socket. */
    suspend fun consume(request: Request, timing: ModelTiming, perform: suspend (Act) -> Boolean) {
        coroutineContext.ensureActive()
        val packets = Channel<Act>(4)
        val call = http.newCall(request)
        val clock = TimeSource.Monotonic.markNow()
        fun elapsed() = clock.elapsedNow().inWholeMilliseconds
        val decoder = StreamDecoder()
        val callback = object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                timing.totalMs = elapsed()
                packets.close(ModelFailure("Network error (" + e.javaClass.simpleName + ")"))
            }
            override fun onResponse(call: Call, response: Response) {
                var error: ModelFailure? = null
                try {
                    response.use {
                        if (!it.isSuccessful) {
                            val delay = if (it.code == 429)
                                (it.header("Retry-After")?.toDoubleOrNull()?.times(1000)?.toLong() ?: 60_000L)
                                    .coerceIn(1000, 86_400_000)
                            else 0L
                            throw ModelFailure("HTTP " + it.code, it.code, delay)
                        }
                        fun decode(obj: JSONObject) {
                            if (obj.has("error")) throw ModelFailure("Provider rejected the stream")
                            val usage = obj.optJSONObject("usage") ?: obj.optJSONObject("x_groq")?.optJSONObject("usage")
                            if (usage != null) timing.tokens = usage.optInt("total_tokens").takeIf { t -> t > 0 }
                            val choice = obj.optJSONArray("choices")?.optJSONObject(0) ?: return
                            val delta = choice.optJSONObject("delta") ?: choice.optJSONObject("message") ?: return
                            if (delta.isNull("content")) return
                            val piece = delta.optString("content")
                            if (piece.isEmpty()) return
                            if (timing.firstMs == null) timing.firstMs = elapsed()
                            decoder.append(piece) { action -> packets.trySend(action) }
                        }
                        parse(it.body.source(), ::decode)
                    }
                } catch (e: ModelFailure) { error = e }
                catch (_: Exception) { error = ModelFailure("Invalid or interrupted reply") }
                finally {
                    timing.totalMs = elapsed()
                    packets.close(error)
                }
            }
        }
        try {
            call.enqueue(callback)
            for (a in packets) {
                coroutineContext.ensureActive()
                timing.actions++
                if (!perform(a) || timing.actions >= 4) break
            }
            if (timing.actions == 0) throw ModelFailure("No usable action returned")
        } finally {
            call.cancel()
            packets.cancel()
            if (timing.totalMs == 0L) timing.totalMs = elapsed()
        }
    }

    private fun parse(source: BufferedSource, decode: (JSONObject) -> Unit) {
        val plain = StringBuilder()
        var streamed = false
        var lines = 0
        while (!source.exhausted()) {
            if (++lines > 8192 || plain.length > 131072) throw ModelFailure("Reply too large")
            val line = source.readUtf8LineStrictCompat()
            if (line.startsWith("data:")) {
                streamed = true
                val data = line.removePrefix("data:").trim()
                if (data == "[DONE]") break
                if (data.isNotBlank()) decode(JSONObject(data))
            } else if (!streamed && !line.startsWith(":") && !line.startsWith("event:")) {
                plain.append(line)
            }
        }
        if (!streamed && plain.isNotBlank()) decode(JSONObject(plain.toString()))
    }

    private fun BufferedSource.readUtf8LineStrictCompat(): String {
        if (indexOf('\n'.code.toByte(), 0, 131073) < 0 && buffer.size > 131072) throw ModelFailure("Reply too large")
        return readUtf8Line().orEmpty()
    }
}
