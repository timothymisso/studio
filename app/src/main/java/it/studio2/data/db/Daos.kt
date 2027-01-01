package it.studio2.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

// ═══════════════════════════════════════════════════════════════════════════
// DAO Room — specchio delle query di database.py
// ═══════════════════════════════════════════════════════════════════════════

@Dao
interface PdfDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(pdf: PdfEntity)

    @Query("SELECT * FROM pdfs ORDER BY saved_at DESC")
    fun observeAll(): Flow<List<PdfEntity>>

    @Query("SELECT * FROM pdfs ORDER BY saved_at DESC")
    suspend fun getAll(): List<PdfEntity>

    @Query("SELECT * FROM pdfs WHERE id = :id")
    suspend fun getById(id: String): PdfEntity?

    @Query("SELECT * FROM pdfs WHERE name = :name LIMIT 1")
    suspend fun getByName(name: String): PdfEntity?

    @Query("UPDATE pdfs SET status = :status, total_pages = :totalPages, pages = :pages WHERE id = :id")
    suspend fun updateParsed(id: String, status: String, totalPages: Int, pages: String)

    @Query("DELETE FROM pdfs WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT COUNT(*) FROM pdfs")
    suspend fun count(): Int
}

@Dao
interface SessionDao {
    @Insert
    suspend fun insert(session: SessionEntity)

    @Query("SELECT * FROM sessions WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): SessionEntity?

    @Query("SELECT * FROM sessions WHERE pdf_name = :pdfName ORDER BY created_at DESC")
    suspend fun getForPdf(pdfName: String): List<SessionEntity>

    @Query("SELECT * FROM sessions ORDER BY created_at DESC")
    suspend fun getAll(): List<SessionEntity>

    @Query("SELECT COUNT(*) FROM sessions WHERE pdf_name = :pdfName")
    suspend fun countForPdf(pdfName: String): Int

    @Query("SELECT * FROM sessions WHERE pdf_name = :pdfName ORDER BY created_at DESC LIMIT :limit")
    suspend fun getForPdfLimit(pdfName: String, limit: Int): List<SessionEntity>

    @Query("DELETE FROM sessions WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM sessions WHERE pdf_name = :pdfName")
    suspend fun deleteForPdf(pdfName: String)

    @Query("DELETE FROM sessions")
    suspend fun deleteAll()
}

@Dao
interface ChapterDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(chapters: List<ChapterEntity>)

    @Query("SELECT * FROM chapters WHERE pdf_name = :pdfName ORDER BY from_page")
    suspend fun getForPdf(pdfName: String): List<ChapterEntity>

    @Query("SELECT * FROM chapters ORDER BY from_page")
    suspend fun getAll(): List<ChapterEntity>

    @Query("DELETE FROM chapters WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM chapters WHERE pdf_name = :pdfName")
    suspend fun deleteForPdf(pdfName: String)

    @Query("DELETE FROM chapters")
    suspend fun deleteAll()
}

@Dao
interface StudiedRangeDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(range: StudiedRangeEntity)

    @Query("SELECT * FROM studied_ranges WHERE pdf_name = :pdfName ORDER BY studied_at")
    suspend fun getForPdf(pdfName: String): List<StudiedRangeEntity>

    @Query("SELECT * FROM studied_ranges ORDER BY studied_at")
    suspend fun getAll(): List<StudiedRangeEntity>

    @Query("DELETE FROM studied_ranges WHERE pdf_name = :pdfName")
    suspend fun deleteForPdf(pdfName: String)

    @Query("DELETE FROM studied_ranges")
    suspend fun deleteAll()
}

@Dao
interface ProviderDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(provider: ProviderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(providers: List<ProviderEntity>)

    @Query("SELECT * FROM providers ORDER BY created_at")
    suspend fun getAll(): List<ProviderEntity>

    @Query("SELECT * FROM providers WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ProviderEntity?

    @Query("SELECT * FROM providers WHERE is_selected = 1 LIMIT 1")
    suspend fun getSelected(): ProviderEntity?

    @Query("UPDATE providers SET is_selected = 0")
    suspend fun clearSelection()

    @Query("UPDATE providers SET is_selected = 1 WHERE id = :id")
    suspend fun select(id: String)

    @Query("DELETE FROM providers WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT COUNT(*) FROM providers")
    suspend fun count(): Int
}

@Dao
interface FlashcardDao {
    @Insert
    suspend fun insert(flashcard: FlashcardEntity): Long

    @Insert
    suspend fun insertAll(flashcards: List<FlashcardEntity>)

    @Query("SELECT * FROM flashcards WHERE pdf_name = :pdfName ORDER BY created_at DESC")
    suspend fun getForPdf(pdfName: String): List<FlashcardEntity>

    @Query("SELECT * FROM flashcards WHERE pdf_name = :pdfName AND concept IN (:concepts)")
    suspend fun getByConcepts(pdfName: String, concepts: List<String>): List<FlashcardEntity>

    @Query("SELECT * FROM flashcards ORDER BY created_at DESC")
    suspend fun getAll(): List<FlashcardEntity>

    @Query("SELECT COUNT(*) FROM flashcards WHERE pdf_name = :pdfName")
    suspend fun countForPdf(pdfName: String): Int

    @Query("DELETE FROM flashcards WHERE pdf_name = :pdfName AND concept IN (:concepts)")
    suspend fun deleteForConcepts(pdfName: String, concepts: List<String>)

    @Query("DELETE FROM flashcards WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM flashcards WHERE pdf_name = :pdfName")
    suspend fun deleteForPdf(pdfName: String)

    @Query("DELETE FROM flashcards")
    suspend fun deleteAll()

    @Query("DELETE FROM flashcard_attempts WHERE flashcard_id IN (SELECT id FROM flashcards WHERE pdf_name = :pdfName)")
    suspend fun deleteAttemptsForPdf(pdfName: String)

    @Insert
    suspend fun insertAttempt(attempt: FlashcardAttemptEntity)

    @Query("SELECT * FROM flashcard_attempts WHERE flashcard_id = :flashcardId ORDER BY created_at DESC")
    suspend fun getAttempts(flashcardId: Int): List<FlashcardAttemptEntity>

    @Query("SELECT * FROM flashcard_attempts ORDER BY created_at DESC")
    suspend fun getAllAttempts(): List<FlashcardAttemptEntity>

    @Query("DELETE FROM flashcard_attempts")
    suspend fun deleteAllAttempts()
}

@Dao
interface ResolvedConceptDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(concept: ResolvedConceptEntity)

    @Query("SELECT * FROM resolved_concepts WHERE pdf_name = :pdfName")
    suspend fun getForPdf(pdfName: String): List<ResolvedConceptEntity>

    @Query("SELECT * FROM resolved_concepts")
    suspend fun getAll(): List<ResolvedConceptEntity>

    @Query("DELETE FROM resolved_concepts WHERE pdf_name = :pdfName AND concept_key = :conceptKey")
    suspend fun delete(pdfName: String, conceptKey: String)

    @Query("DELETE FROM resolved_concepts WHERE pdf_name = :pdfName")
    suspend fun deleteForPdf(pdfName: String)

    @Query("DELETE FROM resolved_concepts")
    suspend fun deleteAll()
}

@Dao
interface SettingDao {
    @Query("SELECT * FROM settings WHERE key = :key LIMIT 1")
    suspend fun get(key: String): SettingEntity?

    @Query("SELECT * FROM settings")
    suspend fun getAll(): List<SettingEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(setting: SettingEntity)

    @Query("DELETE FROM settings WHERE key = :key")
    suspend fun delete(key: String)

    @Query("DELETE FROM settings")
    suspend fun deleteAll()
}

@Dao
interface ApiKeyStateDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: ApiKeyStateEntity)

    @Query("SELECT * FROM api_key_states WHERE provider_id = :providerId")
    suspend fun getForProvider(providerId: String): List<ApiKeyStateEntity>

    @Query("SELECT * FROM api_key_states")
    suspend fun getAll(): List<ApiKeyStateEntity>

    @Query("DELETE FROM api_key_states WHERE provider_id = :providerId")
    suspend fun deleteForProvider(providerId: String)

    @Query("DELETE FROM api_key_states")
    suspend fun deleteAll()
}
