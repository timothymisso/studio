package it.studio2.ai

/** Page references are absolute PDF numbers. No model calls or embedding service. */
object Passages {
    private val words = Regex("""\p{L}{5,}""")

    fun select(text: String, query: String, start: Int = 1, seed: Int = 0): String {
        if (text.isBlank()) return ""
        val pages = text.split('\u000C')
        if (text.length + 20L * pages.size <= 16000)
            return pages.mapIndexed { i, page -> "[p. " + (start+i) + "]\n" + page }.joinToString("\n")
        val terms = words.findAll(query.lowercase()).map { it.value }.distinct().take(40).toSet()
        data class Hit(val page: Int, val offset: Int, val score: Int)
        val hits = mutableListOf<Hit>()
        val frequencies = mutableMapOf<String, Int>()
        val matches = mutableListOf<Set<String>>()
        for ((i,page) in pages.withIndex()) {
            for (offset in page.indices step 2600) {
                val part = page.substring(offset, minOf(offset+3000,page.length))
                if (part.isBlank()) continue
                val found = if (terms.isEmpty()) emptySet() else
                    words.findAll(part.lowercase()).map { it.value }.filter { it in terms }.toSet()
                for (term in found) frequencies[term] = (frequencies[term] ?: 0)+1
                matches.add(found)
                hits.add(Hit(i, offset, 0))
            }
        }
        if (hits.isEmpty()) return ""
        val ranked = hits.mapIndexed { i,h ->
            h.copy(score = matches[i].sumOf { 100000 / frequencies.getValue(it) })
        }.filter { it.score > 0 }.sortedByDescending { it.score }
        val selected = ranked.take(4).toMutableList()
        // Reserve space for a related question or a new section of the book.
        for (i in hits.indices) {
            if (selected.size >= 5) break
            val h = hits[Math.floorMod(seed + i * maxOf(1,hits.size / 5) + i/5, hits.size)]
            if (selected.none { it.page == h.page && it.offset == h.offset }) selected.add(h)
        }
        return selected.joinToString("\n") { h ->
            "[p. " + (start+h.page) + "]\n" + pages[h.page].drop(h.offset).take(3000)
        }
    }
}
