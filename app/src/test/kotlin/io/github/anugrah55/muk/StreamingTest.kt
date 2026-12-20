package io.github.anugrah55.muk

import kotlinx.coroutines.*
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.TimeUnit

class StreamingTest {
    @Test fun emitsFirstObjectBeforeNextToken() {
        val list = mutableListOf<Act>()
        val parser = StreamDecoder()
        parser.append("""[{"tool":"tap","id":2""", list::add)
        assertTrue(list.isEmpty())
        parser.append("},", list::add)
        assertEquals("tap", list.single().tool)
        parser.append("""{"tool":"done","summary":"quote \" } { 👍"}]""", list::add)
        assertEquals("quote \" } { 👍", list.last()["summary"])
    }
    @Test fun objectWrapperAndFourActionCap() {
        val list = mutableListOf<Act>()
        val items = (1..9).joinToString(",") { """{"tool":"back"}""" }
        val parser = StreamDecoder()
        ("""{"actions":[$items]}""").forEach { parser.append(it.toString(), list::add) }
        assertEquals(4, list.size)
    }
    @Test fun statusAndBackoff() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse.Builder().code(429).addHeader("Retry-After", "5").build())
            server.start()
            val e = runCatching {
                ChatClient().consume(Request.Builder().url(server.url("/")).build(), ModelTiming("fake")) { true }
            }.exceptionOrNull() as ModelFailure
            assertEquals(429, e.status)
            assertEquals(5000L, e.retryMs)
        }
    }
    @Test fun firstGatedToolStopsTheStream() = runBlocking {
        MockWebServer().use { server ->
            val data = listOf("""{"tool":"tap","id":5}""","""{"tool":"home"}""").joinToString("\n\n") {
                "data: " + org.json.JSONObject().put("choices",org.json.JSONArray().put(
                    org.json.JSONObject().put("delta",org.json.JSONObject().put("content",it))))
            }
            server.enqueue(MockResponse.Builder().body(data + "\n\ndata: [DONE]\n\n").build())
            server.start()
            val actual = mutableListOf<Act>()
            val timing = ModelTiming("fake")
            ChatClient().consume(Request.Builder().url(server.url("/")).build(), timing) { actual.add(it); false }
            assertEquals("tap", actual.single().tool)
            assertNotNull(timing.firstMs)
        }
    }

    @Test fun cancelsBlockedNetworkRead() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse.Builder().body("slow").bodyDelay(1400,TimeUnit.MILLISECONDS).build())
            server.start()
            val start = System.nanoTime()
            val job = launch(Dispatchers.Default) {
                ChatClient().consume(Request.Builder().url(server.url("/")).build(), ModelTiming("test")) { true }
            }
            assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
            job.cancelAndJoin()
            assertTrue((System.nanoTime() - start) / 1_000_000 < 1000)
        }
    }
}
