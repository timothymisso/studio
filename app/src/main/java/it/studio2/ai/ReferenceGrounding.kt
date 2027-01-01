package it.studio2.ai

import it.studio2.util.TextSimilarity

/**
 * Correzione deterministica della trascrizione contro il testo di riferimento.
 *
 * Nel flusso "Ripeti a memoria" lo studente sta ripetendo un testo noto (il
 * brano di PDF selezionato), quindi il riferimento contiene quasi tutte le
 * parole corrette. Whisper può storpiare un termine tecnico ("cavi" invece di
 * "capi", "grave" invece di "grado", "cardiagini" invece di "cartilaginee").
 *
 * Questo passaggio sostituisce una parola della trascrizione solo quando:
 *   - è lunga almeno 4 lettere e non è una parola protetta (numeri, direzioni,
 *     negazioni),
 *   - NON compare nel riferimento,
 *   - esiste nel riferimento una parola molto simile ortograficamente
 *     (rapporto SequenceMatcher >= [minSimilarity]) di lunghezza comparabile.
 *
 * È gratis (nessuna chiamata AI), deterministica e conservativa: i casi
 * ambigui vengono lasciati alla correzione LLM (SttCorrection) che usa una
 * soglia più permissiva.
 */
object ReferenceGrounding {

    private val referenceWord = Regex("""\p{L}{4,}""")
    private val token = Regex("""\p{L}+""")

    private val protected = setOf(
        "non", "mai", "senza", "nessun", "nessuna", "né", "no", "uno", "una",
        "due", "tre", "quattro", "cinque", "sei", "sette", "otto", "nove",
        "dieci", "destra", "sinistra", "superiore", "inferiore", "anteriore",
        "posteriore", "mediale", "laterale",
    )

    fun correct(transcript: String, reference: String, minSimilarity: Float = 0.62f): String {
        if (reference.isBlank()) return transcript
        val refWords = referenceWord.findAll(reference.lowercase()).map { it.value }.toSet()
        if (refWords.isEmpty()) return transcript
        val candidates = refWords.filter { it !in protected }

        return token.replace(transcript) { m ->
            val original = m.value
            val lower = original.lowercase()
            if (lower.length < 4 || lower in protected || lower in refWords) return@replace original

            var best: String? = null
            var bestScore = 0f
            for (candidate in candidates) {
                if (kotlin.math.abs(candidate.length - lower.length) > 3) continue
                val score = TextSimilarity.ratio(lower, candidate)
                if (score > bestScore) {
                    bestScore = score
                    best = candidate
                }
            }

            val replacement = best
            if (replacement == null || bestScore < minSimilarity) original
            else if (original.firstOrNull()?.isUpperCase() == true)
                replacement[0].uppercaseChar() + replacement.substring(1)
            else replacement
        }
    }
}
