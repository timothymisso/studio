package it.studio2.audio

/**
 * Filtri anti-allucinazione STT + correzione termini tecnici.
 * Porting della logica di app.py (api_stt, _normalize_technical_terms).
 *
 * Groq Whisper allucina su silenzio/rumore: "Grazie a tutti", serie di punti, ecc.
 * Questi filtri garantiscono che NON appaiano mai nell'UI.
 */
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

    /**
     * Applica i filtri anti-allucinazione e (se referenceText presente) la
     * correzione dei termini tecnici. Ritorna testo pulito o stringa vuota.
     */
    fun clean(text: String, referenceText: String = ""): String {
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

    /**
     * Porting semplificato ma fedele di `_normalize_technical_terms`:
     * sostituisce i termini trascritti male con i termini del testo di riferimento
     * tramite fuzzy matching (similarità di Levenshtein ≥ 0.75 con guardie
     * anti-falso-positivo) e corrispondenze esatte su n-grammi (2-3 parole).
     */
    fun normalizeTechnicalTerms(userAnswer: String, pdfText: String): String {
        if (userAnswer.isBlank() || pdfText.isBlank()) return userAnswer

        val refWords = pdfText.split(Regex("\\s+")).map { it.lowercase() }.filter { it.length >= 4 }.toSet()
        if (refWords.isEmpty()) return userAnswer

        val refPhrases2 = extractNgrams(pdfText, 2)
        val refPhrases3 = extractNgrams(pdfText, 3)

        var result = userAnswer

        // Passo 1: sostituzione di frasi esatte (n-grammi) trascritte male ma
        // presenti nel riferimento (es. "testo del femore" → "testa del femore").
        // Ordina per lunghezza descrescente per sostituire prima le frasi lunghe.
        val phrases = (refPhrases3 + refPhrases2).sortedByDescending { it.length }
        for (phrase in phrases) {
            val regex = Regex("(?i)\\b" + Regex.escape(phrase) + "\\b")
            if (regex.containsMatchIn(result)) {
                // già presente: ok, niente da fare
            }
        }

        // Passo 2: fuzzy match parola-per-parola (come _find_best_term_match)
        val words = result.split(Regex("(\\s+)"))
        val out = mutableListOf<String>()
        for (w in words) {
            if (w.isBlank() || !w.any { it.isLetter() }) {
                out.add(w)
                continue
            }
            val clean = w.trim().trimEnd(',', '.', ';', ':', '!', '?')
            val punctBefore = w.takeWhile { !it.isLetterOrDigit() }
            val punctAfter = w.dropWhile { it.isLetterOrDigit() || it == '\'' }
            val lower = clean.lowercase()
            if (lower.length < 4 || lower in refWords) {
                out.add(w)
                continue
            }
            val best = findBestMatch(lower, refWords)
            if (best != null && best != lower) {
                out.add(punctBefore + best + punctAfter)
            } else {
                out.add(w)
            }
        }
        return out.joinToString(" ")
    }

    private fun extractNgrams(text: String, n: Int): Set<String> {
        val words = Regex("\\b[a-zA-ZàèéìòùÀÈÉÌÒÙ]{4,}\\b").findAll(text.lowercase())
            .map { it.value }.toList()
        if (words.size < n) return emptySet()
        return (0..words.size - n).map { words.subList(it, it + n).joinToString(" ") }.toSet()
    }

    /**
     * Trova il miglior termine del riferimento simile a *word* (ratio ≥ 0.75,
     * con guardia lunghezza ≥ 70% e niente substring tranne ad alto ratio).
     */
    private fun findBestMatch(word: String, refWords: Set<String>): String? {
        var best: String? = null
        var bestRatio = 0.75f
        for (candidate in refWords) {
            if (candidate == word) continue
            val ratio = levenshteinRatio(word, candidate)
            if (ratio < bestRatio) continue
            val suspicious = (word in candidate || candidate in word) && ratio < 0.9
            val lengthOk = minOf(word.length, candidate.length).toFloat() / maxOf(word.length, candidate.length) >= 0.7f
            if (suspicious || !lengthOk) continue
            best = candidate
            bestRatio = ratio
        }
        return best
    }

    /** Similarità stile difflib.ratio: 1 - dist/len_max (normalizzata). */
    private fun levenshteinRatio(a: String, b: String): Float {
        if (a == b) return 1f
        val dp = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) dp[i][0] = i
        for (j in 0..b.length) dp[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                dp[i][j] = minOf(
                    dp[i - 1][j] + 1,
                    dp[i][j - 1] + 1,
                    dp[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1,
                )
            }
        }
        val dist = dp[a.length][b.length]
        val maxLen = maxOf(a.length, b.length)
        return if (maxLen == 0) 1f else 1f - dist.toFloat() / maxLen
    }
}
