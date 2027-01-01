package it.studio2.ai

import it.studio2.data.db.ProviderEntity
import it.studio2.net.Http
import it.studio2.net.readResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.atomic.AtomicInteger

/**
 * Client AI multi-provider — porting di ai_client.py.
 *
 * - Dispatch: endpoint contenente "googleapis"/"google" → Gemini REST,
 *   altrimenti OpenAI-compatible (/chat/completions).
 * - Retry (3 tentativi) con rotazione round-robin delle API key.
 * - Attivo fino a 120 s per chiamata (come il server).
 */
class AiClient(
    private val getSelectedProvider: suspend () -> ProviderEntity?,
    private val getDrainedKeys: suspend (providerId: String) -> Set<String> = { emptySet() },
    private val markKeyDrained: suspend (providerId: String, key: String) -> Unit = { _, _ -> },
    private val markKeyHealthy: suspend (providerId: String, key: String) -> Unit = { _, _ -> },
) {
    private val http get() = Http.client

    private val keyIndex = AtomicInteger(0)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    class AiException(message: String) : Exception(message)

    suspend fun callLlm(prompt: String, temperature: Double = 0.4): String = withContext(Dispatchers.IO) {
        val provider = getSelectedProvider()
            ?: throw AiException("Nessun provider AI selezionato. Apri Impostazioni → Provider.")
        val endpoint = (provider.endpoint ?: "").lowercase()
        val isOauth = endpoint.contains("openai-oauth") || endpoint.contains(":10531")
        val keys = parseKeys(provider.apiKeys)
        // Senza chiave e senza proxy OAuth: fallisci subito con un messaggio chiaro,
        // invece di riprovare inutilmente 3 volte.
        if (keys.isEmpty() && !isOauth) {
            throw AiException(
                "Nessuna chiave API configurata per '${provider.name}'. Aggiungila in Impostazioni → Provider AI."
            )
        }
        var lastError: Exception? = null
        for (attempt in 1..3) {
            ensureActive()
            val key = nextKey(keys, getDrainedKeys(provider.id))
            try {
                val result = if (endpoint.contains("googleapis") || endpoint.contains("google")) {
                    callGemini(provider, prompt, key, temperature)
                } else {
                    callOpenAiCompatible(provider, prompt, key, temperature)
                }
                // La chiave ha funzionato: la "ricarica" (azzerra il cooldown).
                markKeyHealthy(provider.id, key)
                return@withContext result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                lastError = e
                // Quota/rate-limit esaurita: "scarica" la chiave (cooldown) e passa alla successiva.
                if (isQuotaError(e)) {
                    markKeyDrained(provider.id, key)
                }
            }
        }
        throw AiException("Chiamata AI fallita dopo 3 tentativi: ${lastError?.message}")
    }

    private fun nextKey(keys: List<String>, drained: Set<String>): String {
        if (keys.isEmpty()) return "local" // proxy OAuth
        val usable = keys.filterNot { it in drained }
        if (usable.isEmpty()) throw AiException("Limite raggiunto per tutte le chiavi API. Riprova tra poco.")
        return usable[Math.floorMod(keyIndex.getAndIncrement(), usable.size)]
    }

    /** True se l'errore indica quota/rate-limit esaurita (chiave da "scaricare"). */
    private fun isQuotaError(e: Exception): Boolean {
        val msg = e.message?.lowercase() ?: return false
        return msg.contains("429") ||
            msg.contains("quota") ||
            msg.contains("rate_limit") ||
            msg.contains("resource_exhausted") ||
            msg.contains("insufficient_quota")
    }

    /** Messaggio utente pulito, senza il body JSON grezzo, ma con la parola chiave per isQuotaError. */
    private fun httpErrorMessage(code: Int, bodyLower: String): String {
        val quota = bodyLower.contains("quota") ||
            bodyLower.contains("rate_limit") ||
            bodyLower.contains("429") ||
            bodyLower.contains("resource_exhausted")
        return if (quota) {
            "Quota o limite raggiunto per questa chiave API (HTTP $code)."
        } else {
            "Errore del provider AI (HTTP $code)."
        }
    }

    private suspend fun callGemini(provider: ProviderEntity, prompt: String, key: String, temperature: Double): String {
        val model = provider.model.ifBlank { "gemini-2.0-flash" }
        val url = "${provider.endpoint.trimEnd('/')}/models/$model:generateContent"
        val body = buildJsonObject {
            put("contents", JsonArray(listOf(buildJsonObject {
                put("parts", JsonArray(listOf(buildJsonObject { put("text", prompt) })))
            })))
            put("generationConfig", buildJsonObject {
                put("temperature", temperature)
            })
        }
        return http.newCall(
            Request.Builder()
                .url(url)
                .header("x-goog-api-key", key)
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
        ).readResponse { r ->
            if (!r.isSuccessful) {
                val code = r.code
                val body = r.body?.string()?.lowercase() ?: ""
                throw AiException(httpErrorMessage(code, body))
            }
            val root = json.parseToJsonElement(r.body?.string() ?: throw AiException("Risposta vuota")).jsonObject
            val candidates = root["candidates"]?.jsonArray ?: throw AiException("Gemini: nessun candidate")
            if (candidates.isEmpty()) throw AiException("Gemini: risposta vuota")
            val text = candidates[0].jsonObject["content"]?.jsonObject?.get("parts")
                ?.jsonArray?.firstOrNull()?.jsonObject?.get("text")?.jsonPrimitive?.content
            text ?: throw AiException("Gemini: testo non trovato")
        }
    }

    private suspend fun callOpenAiCompatible(provider: ProviderEntity, prompt: String, key: String, temperature: Double): String {
        val endpoint = provider.endpoint.trimEnd('/')
        val model = provider.model.ifBlank { "gpt-3.5-turbo" }
        val url = "$endpoint/chat/completions"
        val body = buildJsonObject {
            put("model", model)
            put("messages", JsonArray(listOf(buildJsonObject {
                put("role", "user")
                put("content", prompt)
            })))
            put("temperature", temperature)
        }
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $key")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return http.newCall(request).readResponse { r ->
            if (!r.isSuccessful) {
                val code = r.code
                val body = r.body?.string()?.lowercase() ?: ""
                throw AiException(httpErrorMessage(code, body))
            }
            val root = json.parseToJsonElement(r.body?.string() ?: throw AiException("Risposta vuota")).jsonObject
            val content = root["choices"]?.jsonArray?.firstOrNull()
                ?.jsonObject?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.content
            content ?: throw AiException("API: contenuto non trovato")
        }
    }

    companion object {
        fun parseKeys(raw: String): List<String> = try {
            Json.parseToJsonElement(raw.ifBlank { "[]" }).jsonArray
                .mapNotNull { (it as? JsonPrimitive)?.content }
                .filter { it.isNotBlank() }
        } catch (e: Exception) {
            emptyList()
        }
    }
}
