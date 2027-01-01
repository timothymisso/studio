package it.studio2

import it.studio2.ai.AiClient
import it.studio2.audio.LocalWhisper
import it.studio2.data.db.ProviderEntity
import it.studio2.net.readResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit

class RegressionTest {
    @Test(timeout = 2000)
    fun invalidChunkDoesNotLoopOrReadPastEnd() {
        for (size in listOf(-8, -1, Int.MAX_VALUE)) {
            val wav = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).putInt(16, size)
            assertThrows(IllegalArgumentException::class.java) { LocalWhisper.pcmFromWav(wav.array()) }
        }
    }

    @Test
    fun retryRechecksCooldownAndStopsWhenAllKeysAreLimited() = runBlocking {
        MockWebServer().use { server ->
            repeat(3) { server.enqueue(MockResponse().setResponseCode(429)) }
            val provider = ProviderEntity(
                "p", "test", endpoint = server.url("/").toString(),
                apiKeys = """["one","two"]""", createdAt = "",
            )
            val drained = mutableSetOf<String>()
            val client = AiClient({ provider }, { drained.toSet() }, { _, key -> drained.add(key) })
            val error = runCatching { client.callLlm("test") }.exceptionOrNull()
            assertTrue(error is AiClient.AiException)
            assertEquals(2, server.requestCount)
            assertEquals("Bearer one", server.takeRequest().getHeader("Authorization"))
            assertEquals("Bearer two", server.takeRequest().getHeader("Authorization"))
            assertEquals(setOf("one", "two"), drained)
        }
    }

    @Test
    fun geminiUsesHeaderAndReturnsText() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"candidates":[{"content":{"parts":[{"text":"ok"}]}}]}"""))
            val provider = ProviderEntity(
                "p", "Gemini", endpoint = server.url("/google").toString(),
                apiKeys = """["secret"]""", createdAt = "",
            )
            assertEquals("ok", AiClient({ provider }).callLlm("test"))
            val request = server.takeRequest()
            assertEquals("secret", request.getHeader("x-goog-api-key"))
            assertTrue(request.requestUrl!!.query == null)
        }
    }

    @Test
    fun cancellationInterruptsBodyRead() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("text").setBodyDelay(4, TimeUnit.SECONDS))
            val reading = CompletableDeferred<Unit>()
            val request = Request.Builder().url(server.url("/")).build()
            val call = OkHttpClient().newCall(request)
            val job = launch {
                call.readResponse {
                    reading.complete(Unit)
                    it.body?.string()
                }
            }
            withTimeout(2000) {
                reading.await()
                job.cancelAndJoin()
            }
            assertTrue(call.isCanceled())
        }
    }
}
