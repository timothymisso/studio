package it.studio2.data

import it.studio2.ai.AiClient
import it.studio2.ai.Flashcards
import it.studio2.data.db.AppDatabase
import it.studio2.data.db.PdfEntity
import it.studio2.data.db.FlashcardAttemptEntity
import it.studio2.data.db.FlashcardEntity
import it.studio2.util.TextSimilarity

/**
 * Flashcard: generazione (LLM), dedup, tentativi. Porting di
 * generate_flashcards + deduplicate_flashcards_by_content di ai_client.py
 * e delle query flashcard di database.py.
 */
class FlashcardRepository(
    private val db: AppDatabase,
    private val ai: AiClient,
) {
    private val dao get() = db.flashcardDao()

    suspend fun getForPdf(pdfId: String): List<FlashcardEntity> = dao.getForPdf(pdfId)

    suspend fun getAll(): List<FlashcardEntity> = dao.getAll()

    suspend fun getByConcepts(pdfId: String, concepts: List<String>): List<FlashcardEntity> =
        dao.getByConcepts(pdfId, concepts)

    suspend fun countForPdf(pdfId: String): Int = dao.countForPdf(pdfId)

    suspend fun deleteForConcepts(pdfId: String, concepts: List<String>) =
        dao.deleteForConcepts(pdfId, concepts)

    suspend fun deleteById(id: Int) = dao.deleteById(id)

    /**
     * Genera flashcard per i concetti NUOVI (dedup server-side come in app.py).
     * Ritorna (flashcard salvate, concetti saltati per dedup).
     */
    suspend fun generateForConcepts(
        pdf: PdfEntity,
        items: List<Flashcards.ConceptItem>,
        excerpts: Map<String, String>,
        pageRange: String,
        weakPoints: List<StudyRepository.WeakPoint>,
    ): Pair<List<FlashcardEntity>, Int> {
        // Costruzione candidati (max 5 per gruppo pagina), ordinati: inaccurate prima,
        // poi ricorrenze — come api_flashcards_generate.
        val candidates: List<Flashcards.ConceptItem> = if (items.isNotEmpty()) {
            items.take(5)
        } else if (weakPoints.isNotEmpty()) {
            weakPoints
                .sortedWith(compareBy<StudyRepository.WeakPoint> { it.type != "inaccurate" }
                    .thenByDescending { it.sessionsCount })
                .take(5)
                .map { wp ->
                    Flashcards.ConceptItem(
                        concept = wp.concept,
                        type = wp.type,
                        pageRange = wp.pageRange ?: pageRange,
                        sourceSessionId = wp.sourceSessionIds.firstOrNull() ?: "",
                    )
                }
        } else {
            emptyList()
        }
        if (candidates.isEmpty()) return emptyList<FlashcardEntity>() to 0

        // Dedup: filtra i concetti già coperti da flashcard esistenti
        val existing = dao.getForPdf(pdf.id).filter {
            pageRange.isBlank() || it.pageRange == pageRange
        }
        val existingConcepts = existing.map { it.concept.lowercase() }.toSet()
        val newCandidates = candidates.filter { it.concept.lowercase() !in existingConcepts }
        val skipped = candidates.size - newCandidates.size
        if (newCandidates.isEmpty()) return existing to skipped

        // Genera con l'AI (parallelizzato), poi salva
        val generated = Flashcards.generate(ai, newCandidates, excerpts, pdf.name)
        val saved = mutableListOf<FlashcardEntity>()
        for ((item, card) in generated) {
            val conceptKey = card.concept.trim().lowercase()
            val entity = FlashcardEntity(
                pdfId = pdf.id,
                pdfName = pdf.name,
                concept = card.concept,
                question = card.question,
                answer = card.answer,
                excerpt = excerpts[conceptKey] ?: "",
                pageRange = item.pageRange,
                sourceSessionId = item.sourceSessionId,
                weakPointType = item.type,
                createdAt = java.time.Instant.now().toString(),
            )
            val id = dao.insert(entity)
            saved.add(entity.copy(id = Math.toIntExact(id)))
        }
        return saved to skipped
    }

    suspend fun saveAttempt(flashcardId: Int, userAnswer: String, score: Int, isCorrect: Boolean, feedback: String) {
        dao.insertAttempt(
            FlashcardAttemptEntity(
                flashcardId = flashcardId,
                userAnswer = userAnswer,
                score = score,
                isCorrect = if (isCorrect) 1 else 0,
                aiFeedback = feedback,
                createdAt = java.time.Instant.now().toString(),
            )
        )
    }

    suspend fun getAttempts(flashcardId: Int) = dao.getAttempts(flashcardId)

    /** Porting di is_duplicate_flashcard_content / flashcard_content_similarity. */
    fun contentSimilar(a: String, b: String): Boolean {
        val na = TextSimilarity.normalizeFlashcardText(a)
        val nb = TextSimilarity.normalizeFlashcardText(b)
        if (na.isNotEmpty() && nb.isNotEmpty() && TextSimilarity.ratio(na, nb) >= 0.75f) return true
        val ta = TextSimilarity.tokens(a)
        val tb = TextSimilarity.tokens(b)
        if (ta.isEmpty() || tb.isEmpty()) return false
        val shared = ta.intersect(tb)
        if (shared.size >= 3) return true
        if (shared.size == 2 && (ta.size <= 4 || tb.size <= 4)) return true
        return false
    }
}
