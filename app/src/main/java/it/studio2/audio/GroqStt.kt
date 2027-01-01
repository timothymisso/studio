package it.studio2.audio

import it.studio2.net.Http
import it.studio2.net.readResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * STT Groq Whisper large-v3 — porting fedele di groq_stt.py.
 */
object GroqStt {

    private const val GROQ_API_URL = "https://api.groq.com/openai/v1/audio/transcriptions"
    const val MODEL_AUTO = "auto"
    const val MODEL_TURBO = "whisper-large-v3-turbo"
    const val MODEL_LARGE_V3 = "whisper-large-v3"

    private val http get() = Http.client

    class GroqException(message: String, val userMessage: String) : Exception(message)

    /**
     * Con un prompt di contesto `whisper-large-v3-turbo` è il modello più
     * accurato; senza prompt è migliore `whisper-large-v3`. La modalità auto
     * sceglie quindi in base alla presenza del contesto.
     */
    fun resolveModel(setting: String, prompt: String): String = when (setting) {
        MODEL_TURBO, MODEL_LARGE_V3 -> setting
        else -> if (prompt.isNotBlank()) MODEL_TURBO else MODEL_LARGE_V3
    }

    suspend fun transcribe(
        audioBytes: ByteArray,
        apiKey: String,
        filename: String = "audio.wav",
        language: String = "it",
        model: String = MODEL_AUTO,
        prompt: String = "",
    ): String = withContext(Dispatchers.IO) {
        // Content-type in base all'estensione (il registratore produce WAV).
        val mime = if (filename.endsWith(".webm", ignoreCase = true)) "audio/webm"
        else if (filename.endsWith(".mp3", ignoreCase = true)) "audio/mpeg"
        else if (filename.endsWith(".wav", ignoreCase = true)) "audio/wav"
        else "audio/mp4"

        val promptToUse = SttPrompt.clamp(prompt)
        val filePart = MultipartBody.Part.createFormData(
            "file",
            filename,
            audioBytes.toRequestBody(mime.toMediaType()),
        )
        val bodyBuilder = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addPart(filePart)
            .addFormDataPart("model", resolveModel(model, promptToUse))
            .addFormDataPart("language", language)
            .addFormDataPart("temperature", "0")
        if (promptToUse.isNotBlank()) bodyBuilder.addFormDataPart("prompt", promptToUse)
        val body = bodyBuilder.build()

        val request = Request.Builder()
            .url(GROQ_API_URL)
            // Le chiavi incollate da password manager possono includere spazi o newline.
            .header("Authorization", "Bearer ${apiKey.trim()}")
            .post(body)
            .build()

        http.newCall(request).readResponse { resp ->
            if (!resp.isSuccessful) {
                val detail = resp.body?.string()?.take(300) ?: ""
                val hint = when (resp.code) {
                    401, 403 -> "Groq rifiuta la chiave API (HTTP ${resp.code}). Controlla la chiave salvata."
                    413 -> "Audio troppo lungo o pesante per Groq. Registra una frase più breve."
                    429 -> "Limite Groq raggiunto. Attendi qualche secondo e riprova."
                    in 500..599 -> "Servizio Groq temporaneamente non disponibile (HTTP ${resp.code}). Riprova tra poco."
                    else -> "Groq ha rifiutato la richiesta (HTTP ${resp.code})."
                }
                throw GroqException("Groq HTTP ${resp.code}: $detail", hint)
            }
            val text = resp.body?.string() ?: ""
            Json.parseToJsonElement(text).jsonObject["text"]?.jsonPrimitive?.content ?: ""
        }
    }
}
