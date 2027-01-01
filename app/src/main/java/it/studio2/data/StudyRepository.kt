package it.studio2.data

import androidx.room.withTransaction
import it.studio2.data.db.AppDatabase
import it.studio2.data.db.ChapterEntity
import it.studio2.data.db.PdfEntity
import it.studio2.data.db.SessionEntity
import it.studio2.data.db.StudiedRangeEntity
import it.studio2.util.TextSimilarity
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID

/**
 * Studio: sessioni, capitoli, studied ranges, heatmap, weak points.
 * Porting di database.py (save_session, get_heatmap, get_weak_points) e
 * app.py (_local_text_excerpts).
 */
class StudyRepository(private val db: AppDatabase) {

    private val sessionDao get() = db.sessionDao()
    private val chapterDao get() = db.chapterDao()
    private val rangeDao get() = db.studiedRangeDao()

    // ── Sessioni ────────────────────────────────────────────────────────────

    suspend fun saveSession(
        pdf: PdfEntity,
        pageRange: String,
        score: Int,
        summary: String,
        correct: List<String>,
        missing: List<String>,
        inaccurate: List<String>,
        suggestions: List<String>,
        weakPointDetails: String? = null,
    ): SessionEntity = db.withTransaction {
        val session = SessionEntity(
            id = UUID.randomUUID().toString(),
            pdfName = pdf.name,
            pdfId = pdf.id,
            pageRange = pageRange,
            score = score.coerceIn(0, 100),
            summary = summary,
            correct = jsonList(correct),
            missing = jsonList(missing),
            inaccurate = jsonList(inaccurate),
            suggestions = jsonList(suggestions),
            weakPointDetails = weakPointDetails,
            createdAt = java.time.Instant.now().toString(),
        )
        sessionDao.insert(session)
        if (pageRange.isNotBlank()) {
            rangeDao.upsert(
                StudiedRangeEntity(
                    id = UUID.randomUUID().toString(),
                    pdfName = pdf.name,
                    pdfId = pdf.id,
                    pageRange = pageRange,
                    score = score.coerceIn(0, 100),
                    studiedAt = java.time.Instant.now().toString(),
                )
            )
        }
        session
    }

    suspend fun getSessions(pdfId: String): List<SessionEntity> = sessionDao.getForPdf(pdfId)

    data class SessionInfo(
        val session: SessionEntity,
        val correct: List<String>,
        val missing: List<String>,
        val inaccurate: List<String>,
        val suggestions: List<String>,
    )

    suspend fun getSessionInfos(pdfId: String): List<SessionInfo> =
        sessionDao.getForPdf(pdfId).map { it.toInfo() }

    suspend fun getAllSessionInfos(): List<SessionInfo> =
        sessionDao.getAll().map { it.toInfo() }

    private fun SessionEntity.toInfo() = SessionInfo(
        session = this,
        correct = parseList(correct),
        missing = parseList(missing),
        inaccurate = parseList(inaccurate),
        suggestions = parseList(suggestions),
    )

    suspend fun getAllSessions(): List<SessionEntity> = sessionDao.getAll()

    suspend fun deleteSession(id: String) = sessionDao.deleteById(id)

    suspend fun deleteAllSessions() = sessionDao.deleteAll()

    // ── Capitoli ────────────────────────────────────────────────────────────

    suspend fun saveChapters(pdf: PdfEntity, chapters: List<Triple<String, Int, Int>>) = db.withTransaction {
        chapterDao.deleteForPdf(pdf.id)
        val entities = chapters.map { (name, from, to) ->
            ChapterEntity(UUID.randomUUID().toString(), pdf.name, name, from, to, pdf.id)
        }
        chapterDao.upsertAll(entities)
    }

    suspend fun getChapters(pdfId: String): List<ChapterEntity> = chapterDao.getForPdf(pdfId)

    suspend fun deleteChapter(id: String) = chapterDao.deleteById(id)

    suspend fun getStudiedRanges(pdfId: String) = rangeDao.getForPdf(pdfId)

    // ── Concetti risolti (porting di /api/concepts/resolve) ────────────────

    suspend fun getResolvedConcepts(pdfId: String): List<String> =
        db.resolvedConceptDao().getForPdf(pdfId).map { it.conceptKey }

    suspend fun resolveConcept(pdf: PdfEntity, concept: String) {
        db.resolvedConceptDao().insert(
            it.studio2.data.db.ResolvedConceptEntity(
                pdfName = pdf.name,
                pdfId = pdf.id,
                conceptKey = concept.trim().lowercase(),
                resolvedAt = java.time.Instant.now().toString(),
            )
        )
    }

    suspend fun unresolveConcept(pdfId: String, concept: String) {
        db.resolvedConceptDao().delete(pdfId, concept.trim().lowercase())
    }

    // ── Heatmap ─────────────────────────────────────────────────────────────

    data class HeatmapCell(val page: Int, val score: Int?)

    fun getHeatmap(totalPages: Int, sessions: List<SessionEntity>): List<HeatmapCell> {
        val pageScores = mutableMapOf<Int, MutableList<Int>>()
        for (s in sessions) {
            if (s.pageRange.isBlank()) continue
            val parts = s.pageRange.split("-")
            if (parts.size != 2) continue
            val start = parts[0].toIntOrNull() ?: continue
            val end = parts[1].toIntOrNull() ?: continue
            for (p in start..end) {
                pageScores.getOrPut(p) { mutableListOf() }.add(s.score)
            }
        }
        return (1..totalPages).map { p ->
            val scores = pageScores[p]
            HeatmapCell(p, scores?.let { it.sum() / it.size })
        }
    }

    // ── Weak points ──────────────────────────────────────────────────────────

    data class WeakPoint(
        val concept: String,
        val type: String,          // "missing" | "inaccurate"
        val sessionsCount: Int,
        val pageRange: String?,
        val sourceSessionIds: List<String>,
    )

    fun getWeakPoints(
        sessions: List<SessionEntity>,
        recentOnly: Boolean = true,
        maxSessions: Int = 200,
    ): List<WeakPoint> {
        var list = sessions
        if (recentOnly && list.size > maxSessions) {
            list = list.sortedByDescending { it.createdAt }.take(maxSessions)
        }

        // Accumuliamo in strutture mutabili locali.
        data class Acc(
            var concept: String,
            var type: String,
            var sessionsCount: Int = 0,
            var pageRange: String? = null,
            val sourceSessionIds: MutableList<String> = mutableListOf(),
        )
        val acc = HashMap<String, Acc>()
        for (s in list) {
            val missing = parseList(s.missing)
            val inaccurate = parseList(s.inaccurate)
            for (topic in missing) {
                val key = topic.trim().lowercase()
                val a = acc.getOrPut(key) { Acc(topic.trim(), "missing") }
                a.sessionsCount++
                a.pageRange = mergeRanges(a.pageRange, s.pageRange)
                if (s.id !in a.sourceSessionIds) a.sourceSessionIds.add(s.id)
            }
            for (topic in inaccurate) {
                val key = topic.trim().lowercase()
                val a = acc.getOrPut(key) { Acc(topic.trim(), "inaccurate") }
                a.sessionsCount++
                a.pageRange = mergeRanges(a.pageRange, s.pageRange)
                if (s.id !in a.sourceSessionIds) a.sourceSessionIds.add(s.id)
            }
        }
        return acc.values
            .sortedByDescending { it.sessionsCount }
            .map { WeakPoint(it.concept, it.type, it.sessionsCount, it.pageRange, it.sourceSessionIds.toList()) }
            .let { deduplicateByContent(it) }
    }

    /** Porting di deduplicate_weak_points_by_content (similarità concettuale). */
    private fun deduplicateByContent(list: List<WeakPoint>): List<WeakPoint> {
        val result = mutableListOf<WeakPoint>()
        for (wp in list) {
            val existing = result.firstOrNull { conceptsSimilar(it.concept, wp.concept) }
            if (existing == null) {
                result.add(wp)
            } else {
                // merge: tiene il concetto più lungo, somma i conteggi
                val merged = existing.copy(
                    concept = if (existing.concept.length >= wp.concept.length) existing.concept else wp.concept,
                    sessionsCount = existing.sessionsCount + wp.sessionsCount,
                    pageRange = mergeRanges(existing.pageRange, wp.pageRange),
                    sourceSessionIds = (existing.sourceSessionIds + wp.sourceSessionIds).distinct(),
                )
                result[result.indexOf(existing)] = merged
            }
        }
        return result.sortedByDescending { it.sessionsCount }
    }

    private fun conceptsSimilar(a: String, b: String): Boolean {
        if (TextSimilarity.tokenJaccard(a, b) >= 0.38f) return true
        val na = TextSimilarity.normalizeFlashcardText(a)
        val nb = TextSimilarity.normalizeFlashcardText(b)
        if (na.isNotEmpty() && nb.isNotEmpty() && TextSimilarity.ratio(na, nb) >= 0.72f) return true
        val shared = TextSimilarity.tokens(a).intersect(TextSimilarity.tokens(b)).size
        if (shared >= 2) {
            val shorter = if (na.length <= nb.length) na else nb
            if (shorter.isNotEmpty()) {
                val overlap = TextSimilarity.tokens(a).intersect(TextSimilarity.tokens(b)).size
                    .toFloat() / TextSimilarity.tokens(shorter).size
                if (overlap >= 0.55f) return true
            }
        }
        return false
    }

    // ── Excerpt locali (porting di _local_text_excerpts) ────────────────────

    data class ConceptExcerpt(
        val concept: String,
        val excerpt: String,
        val userWrote: String,
        val type: String,
    )

    fun localExcerpts(
        concepts: List<Pair<String, String>>, // (concept, type)
        referenceText: String,
        userRecall: String,
    ): List<ConceptExcerpt> {
        if (concepts.isEmpty() || referenceText.isBlank()) return emptyList()
        val chunks = Regex("(?<=[.!?…])\\s+|\\n{2,}").split(referenceText)
            .map { it.trim() }.filter { it.isNotEmpty() }
            .ifEmpty { listOf(referenceText.take(500)) }

        return concepts.mapNotNull { (concept, type) ->
            val ctoks = TextSimilarity.tokens(concept)
            var best = ""
            var bestScore = -1.0f
            for (chunk in chunks) {
                val chToks = TextSimilarity.tokens(chunk)
                if (chToks.isEmpty()) continue
                val overlap = if (ctoks.isNotEmpty())
                    ctoks.intersect(chToks).size.toFloat() / ctoks.size
                else 0f
                val score = overlap - (chunk.length / 100000f)
                if (score > bestScore) {
                    bestScore = score
                    best = chunk
                }
            }
            var userWrote = ""
            if (type == "inaccurate" && userRecall.isNotBlank()) {
                val bestSentence = Regex("(?<=[.!?…])\\s+").split(userRecall)
                    .map { it.trim() }.filter { it.isNotEmpty() }
                    .maxByOrNull { sent ->
                        ctoks.intersect(TextSimilarity.tokens(sent)).size
                    } ?: ""
                val overlap = ctoks.intersect(TextSimilarity.tokens(bestSentence)).size
                if (overlap >= 2) userWrote = bestSentence.take(300)
            }
            ConceptExcerpt(concept, best.take(600), userWrote, type)
        }
    }

    private fun parseList(json: String): List<String> = try {
        Json.parseToJsonElement(json).jsonArray
            .mapNotNull { (it as? JsonPrimitive)?.content }
    } catch (e: Exception) {
        emptyList()
    }

    private fun mergeRanges(existing: String?, newRange: String?): String? {
        if (newRange.isNullOrBlank()) return existing
        if (existing == null) return newRange
        val ex = existing.split("-").mapNotNull { it.trim().toIntOrNull() }
        val nw = newRange.split("-").mapNotNull { it.trim().toIntOrNull() }
        if (ex.size != 2 || nw.size != 2) return newRange
        return "${minOf(ex[0], nw[0])}-${maxOf(ex[1], nw[1])}"
    }

    companion object {
        fun jsonList(items: List<String>): String = Json.encodeToString(items)
    }
}
