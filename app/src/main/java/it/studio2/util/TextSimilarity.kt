package it.studio2.util

/**
 * Similarità testuale — porting delle funzioni di database.py usate per
 * dedup di weak points e flashcard (normalize_flashcard_text, token Jaccard,
 * SequenceMatcher.ratio, ecc.).
 */
object TextSimilarity {

    /** Stile difflib.SequenceMatcher.ratio(): 2*M / (len(a)+len(b)). */
    fun ratio(a: String, b: String): Float {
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
        return 1f - dist.toFloat() / maxOf(a.length, b.length)
    }

    /** Porting di normalize_flashcard_text: minuscolo, accentati normalizzati, token uniti. */
    fun normalizeFlashcardText(text: String): String {
        var t = text.lowercase()
            .replace("à", "a").replace("è", "e").replace("é", "e")
            .replace("ì", "i").replace("ò", "o").replace("ù", "u")
        t = Regex("[^a-z0-9]+").replace(t, " ")
        return t.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.sorted().joinToString(" ")
    }

    fun tokens(text: String, minLen: Int = 3): Set<String> {
        return Regex("[a-zàèéìòù0-9]{${minLen},}").findAll(text.lowercase()).map { it.value }.toSet()
    }

    fun tokenJaccard(a: String, b: String): Float {
        val ta = tokens(a)
        val tb = tokens(b)
        if (ta.isEmpty() || tb.isEmpty()) return 0f
        val inter = ta.intersect(tb).size
        val union = ta.union(tb).size
        return inter.toFloat() / union
    }
}
