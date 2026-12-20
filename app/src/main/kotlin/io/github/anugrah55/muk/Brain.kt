package io.github.anugrah55.muk

import kotlinx.coroutines.*
import kotlin.coroutines.coroutineContext

class Brain(private val providers: ProviderSource, private val quota: Quota,
            private val client: ChatClient = ChatClient(), private val clock: () -> Long = ::now) {
    fun warm() = Routing.candidates(providers.active(), false, false)
        .firstOrNull { quota.blocked(it, 1) == null }?.let(client::warm)

    suspend fun plan(
        prompt: Prompt, only: Provider? = null, attempts: MutableList<ModelTiming>,
        perform: suspend (Act) -> Boolean
    ) {
        val routes = Routing.candidates(only?.let { listOf(it) } ?: providers.active(),
            prompt.jpegBase64 != null, prompt.privateScreen)
        if (routes.isEmpty()) throw ModelFailure("No eligible free provider. Check your keys, privacy and image settings.")
        var reason = "Local limit reached. Try again later or use another free provider."
        for (p in routes) {
            coroutineContext.ensureActive()
            val key = withContext(Dispatchers.IO) { runCatching { providers.key(p) }.getOrNull() }
            if (key.isNullOrBlank()) {
                reason = "Re-enter the " + p.name + " key."
                continue
            }
            val request = withContext(Dispatchers.Default) { client.request(p, key, prompt) }
            val reserve = quota.reserve(p, prompt.estimate)
            if (reserve == null) {
                val block = quota.blocked(p, prompt.estimate) ?: "Local limit reached."
                DebugHooks.event(p.id + " · " + block)
                reason = p.name + " · " + block
                continue
            }
            val timing = ModelTiming(p.id, prompt.jpegBase64 != null).apply { sentAt = clock() }
            attempts += timing
            var cooldown = 0L
            try {
                client.consume(request, timing, perform)
                timing.status = "ok"
                return
            } catch (e: ModelFailure) {
                reason = p.name + " · " + e.explanation
                timing.status = e.explanation
                cooldown = e.retryMs
                // After any action an alternate completion could repeat it. Observe again instead.
                if (timing.actions > 0) return
            } catch (e: CancellationException) {
                timing.status = "cancelled"
                throw e
            } finally {
                quota.finish(reserve, timing.tokens, cooldown)
            }
        }
        throw ModelFailure(reason)
    }

    suspend fun test(p: Provider): String {
        val attempts = mutableListOf<ModelTiming>()
        return try {
            plan(Prompt("Reply with a single JSON object and nothing else.",
                """Return exactly {"tool":"done","summary":"ready"}"""), p, attempts) {
                it.tool == "done"
            }
            val t = attempts.last()
            "Connected · first token " + (t.firstMs ?: 0) + " ms · total " + t.totalMs + " ms"
        } catch (e: ModelFailure) { e.explanation }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { "Connection failed. Check the key, endpoint and model." }
    }
}
