package it.studio2.audio

import it.studio2.net.Http
import it.studio2.net.readResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.net.URLEncoder

/**
 * TTS gTTS — porting di gtts_tts.py.
 *
 * gTTS (Python) chiama l'endpoint non ufficiale di Google Translate TTS:
 * `https://translate.google.com/translate_tts`. Qui replica la stessa chiamata
 * e restituisce i byte MP3. La velocità 1.2× viene applicata in riproduzione
 * (TtsPlayer con Media3) invece di processare l'audio — stesso effetto percettivo.
 *
 * Google rifiuta le richieste con testo oltre ~200 caratteri (HTTP 400/404),
 * quindi il testo viene spezzato in chunk (come fa la libreria gTTS Python) e
 * i frame MP3 risultanti vengono concatenati in un unico stream.
 */
object GttsTts {

    private const val TTS_URL = "https://translate.google.com/translate_tts"
    private const val MAX_CHUNK = 190

    private val http get() = Http.client

    class TtsException(message: String) : Exception(message)

    suspend fun synthesize(text: String, lang: String = "it"): ByteArray = withContext(Dispatchers.IO) {
        if (text.isBlank()) throw TtsException("Testo vuoto")
        val out = ByteArrayOutputStream()
        for (chunk in splitIntoChunks(text)) {
            out.write(synthesizeChunk(chunk, lang))
        }
        out.toByteArray()
    }

    private suspend fun synthesizeChunk(text: String, lang: String): ByteArray {
        val encoded = URLEncoder.encode(text, "UTF-8")
        val url = "$TTS_URL?ie=UTF-8&q=$encoded&tl=$lang&client=tw-ob"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14)")
            .header("Referer", "https://translate.google.com/")
            .build()
        return http.newCall(request).readResponse { resp ->
            if (!resp.isSuccessful) throw TtsException("gTTS HTTP ${resp.code}")
            val bytes = resp.body?.bytes() ?: throw TtsException("gTTS: risposta vuota")
            if (bytes.size < 100) throw TtsException("gTTS: audio non valido")
            bytes
        }
    }

    /** Spezza il testo in chunk ≤ MAX_CHUNK, cercando di non spezzare a metà frase/parola. */
    private fun splitIntoChunks(text: String, maxLen: Int = MAX_CHUNK): List<String> {
        val sentences = text
            .split(Regex("(?<=[.!?…;:])\\s+|\\n+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val chunks = mutableListOf<String>()
        val current = StringBuilder()
        for (s in sentences) {
            if (s.length > maxLen) {
                if (current.isNotBlank()) {
                    chunks.add(current.toString().trim())
                    current.setLength(0)
                }
                chunks.addAll(splitLong(s, maxLen))
            } else if (current.length + s.length + 1 > maxLen) {
                chunks.add(current.toString().trim())
                current.setLength(0)
                current.append(s)
            } else {
                if (current.isNotBlank()) current.append(" ")
                current.append(s)
            }
        }
        if (current.isNotBlank()) chunks.add(current.toString().trim())
        if (chunks.isEmpty()) chunks.add(text.take(maxLen))
        return chunks
    }

    /** Spezza una frase lunga su spazi, o brutalmente a caratteri se una parola supera il limite. */
    private fun splitLong(s: String, maxLen: Int): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        for (w in s.split(" ")) {
            if (w.length > maxLen) {
                if (cur.isNotEmpty()) { out.add(cur.toString()); cur.setLength(0) }
                var i = 0
                while (i < w.length) {
                    out.add(w.substring(i, minOf(i + maxLen, w.length)))
                    i += maxLen
                }
            } else if (cur.isEmpty()) {
                cur.append(w)
            } else if (cur.length + 1 + w.length <= maxLen) {
                cur.append(" ").append(w)
            } else {
                out.add(cur.toString())
                cur.setLength(0)
                cur.append(w)
            }
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }
}
