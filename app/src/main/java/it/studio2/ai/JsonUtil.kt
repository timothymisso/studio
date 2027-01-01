package it.studio2.ai

import kotlinx.serialization.json.Json

/**
 * Utilità JSON — porting di `_parse_json_response` di ai_client.py.
 *
 * I modelli LLM spesso rispondono con testo attorno al JSON (fence ```json,
 * prefissi, ecc.). Estrarre l'oggetto bilanciato con le parentesi graffe è il
 * metodo più robusto, poi si tenta il decode con kotlinx.
 */
object JsonUtil {

    val lenientJson: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        coerceInputValues = true
    }

    /** Estrae il primo oggetto JSON bilanciato {...} dal testo grezzo. */
    fun extractJsonObject(raw: String): String? {
        val start = raw.indexOf('{')
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until raw.length) {
            val c = raw[i]
            when {
                escaped -> escaped = false
                c == '\\' && inString -> escaped = true
                c == '"' -> inString = !inString
                !inString && c == '{' -> depth++
                !inString && c == '}' -> {
                    depth--
                    if (depth == 0) return raw.substring(start, i + 1)
                }
            }
        }
        return null
    }

    inline fun <reified T> parseLenient(raw: String): T? {
        val obj = extractJsonObject(raw) ?: return null
        return try {
            lenientJson.decodeFromString<T>(obj)
        } catch (e: Exception) {
            null
        }
    }
}
