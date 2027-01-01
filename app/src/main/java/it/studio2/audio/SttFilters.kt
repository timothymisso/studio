package it.studio2.audio

/** Filtri anti-allucinazione per le trascrizioni vocali. */
object SttFilters {

    private val HARD_BLOCKLIST = setOf(
        ".", "..", "...",
        "grazie", "grazie a tutti", "grazie a tutti voi",
        "grazie mille", "ti ringrazio", "ringrazio",
    )

    private val PREFIXES = listOf(
        "grazie.", "grazie a tutti.", "grazie a tutti voi.",
        "grazie mille.", "ti ringrazio.", "ringrazio.",
    )

    private val PUNCT_ONLY = Regex("^[.,!?;:\\-_—()\\[\\]{}\"'«»\\s]*$")

    fun clean(text: String): String {
        var result = text.trim()

        // 1. Hard blocklist (testo identico a un'allucinazione nota)
        if (result.lowercase().trim() in HARD_BLOCKLIST) return ""

        // 2. Solo punteggiatura
        if (result.isNotEmpty() && PUNCT_ONLY.matches(result.trim())) return ""

        // 3. Rimozione prefissi allucinati impilati ("Grazie. Grazie a tutti. ...")
        var changed = true
        while (changed) {
            changed = false
            val lower = result.lowercase().trim()
            for (prefix in PREFIXES) {
                if (lower.startsWith(prefix)) {
                    result = result.substring(prefix.length).trim()
                    changed = true
                    break
                }
            }
        }
        if (result.isEmpty()) return ""

        // A paraphrase or a short command need not share words with the PDF.
        return result
    }

    /** Rimuove il comando vocale "stop" (o sinonimi) dalla fine del testo trascritto. */
    fun stripStopCommand(text: String): String =
        text.replace(
            Regex("""(?:\s|^)(?:stop professore|fine risposta|ho finito|basta|stop)[.,;:!?…]*\s*$""", RegexOption.IGNORE_CASE),
            "",
        ).trim()
}
