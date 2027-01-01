package it.studio2.audio

/**
 * Costruisce il prompt di contesto per Whisper.
 *
 * Groq/Whisper accetta un prompt breve (~224 token). Un prompt troppo lungo
 * viene troncato in modo arbitrario oppure rifiutato dall'API; 780 caratteri
 * sono il limite sicuro verificato con `whisper-large-v3-turbo` e includono
 * titolo + termini tecnici della prima pagina senza superare il limite.
 */
object SttPrompt {

    const val MAX_PROMPT_CHARS = 780

    /**
     * Normalizza gli spazi e taglia il testo all'ultima parola completa entro
     * [MAX_PROMPT_CHARS]. Evitare tagli a metà parola è importante: una sillaba
     * finale incompleta confonde Whisper e peggiora la trascrizione.
     */
    fun clamp(raw: String): String {
        val clean = raw.replace(Regex("\\s+"), " ").trim()
        if (clean.length <= MAX_PROMPT_CHARS) return clean
        val cut = clean.take(MAX_PROMPT_CHARS)
        val boundary = cut.lastIndexOf(' ')
        val trimmed = if (boundary > MAX_PROMPT_CHARS / 2) cut.substring(0, boundary) else cut
        return trimmed.trimEnd()
    }
}
