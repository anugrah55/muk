package io.github.anugrah55.muk

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

/** Intercept every request before DNS. These tests use no real keys, sockets or free quota. */
class FallbackTest {
    private val providers = object : ProviderSource {
        override fun active() = Catalog.defaults
        override fun key(p: Provider) = "test-" + p.id
    }
    private val budgets = mutableMapOf<String,String>()
    private val storage = object : BudgetStorage {
        override fun get(key: String) = budgets[key]
        override fun set(key: String, data: String) { budgets[key] = data }
    }
    private var now = 1_797_800_000_000L
    private val quota = Quota(storage) { now }
    private val hosts = mutableListOf<String>()
    private val auth = mutableListOf<String?>()
    private val success = """{"choices":[{"message":{"content":"{\"tool\":\"done\",\"summary\":\"ok\"}"}}]}"""

    private fun brain(respond: (String) -> Pair<Int,String>): Brain {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val host = request.url.host
            hosts.add(host)
            auth += request.header("Authorization")
            val (code,body) = respond(host)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code)
                .addHeader("Retry-After","17").message("fixture").body(body.toResponseBody()).build()
        }.build()
        return Brain(providers,quota,ChatClient(http)) { now }
    }

    @Test fun rateLimitFallsThroughWithoutWaitingOrReusingAKey() = runBlocking {
        val brain = brain { if (hosts.size == 1) 429 to "" else 200 to success }
        val attempts = mutableListOf<ModelTiming>()
        val actions = mutableListOf<Act>()
        withTimeout(2000L) { brain.plan(Prompt("rules","public"),attempts=attempts) { actions.add(it); false } }
        assertEquals(listOf("groq","gemini"),attempts.map { it.provider })
        assertEquals(listOf("HTTP 429","ok"),attempts.map { it.status })
        assertEquals(listOf("Bearer test-groq","Bearer test-gemini"),auth)
        assertEquals("ok",actions.single()["summary"])
        assertEquals(1,quota.today(Catalog.defaults[0]))
        assertEquals(1,quota.today(Catalog.defaults[1]))
        assertNull(quota.reserve(Catalog.defaults.first(),10))
        now += 17_001
        assertNotNull(quota.reserve(Catalog.defaults.first(),10))
    }

    @Test fun privateFallbackNeverSuppliesContentToGemini() = runBlocking {
        val brain = brain { if (hosts.size == 1) 429 to "" else 200 to success }
        val attempts = mutableListOf<ModelTiming>()
        brain.plan(Prompt("rules","private",privateScreen=true),attempts=attempts) { false }
        assertEquals(listOf("api.groq.com","openrouter.ai"),hosts)
        assertEquals(0,quota.today(Catalog.defaults[1]))
    }

    @Test fun partialActionBeforeStreamErrorCannotRestartOnAnotherHost() = runBlocking {
        val data = "data: " + success + "\n\ndata: {\"error\":{}}\n\n"
        val brain = brain { 200 to data }
        val attempts = mutableListOf<ModelTiming>()
        var performed = 0
        brain.plan(Prompt("rules","public"),attempts=attempts) { performed++; true }
        assertEquals(1,performed)
        assertEquals(listOf("api.groq.com"),hosts)
        assertEquals("Provider rejected the stream",attempts.single().status)
    }
}
