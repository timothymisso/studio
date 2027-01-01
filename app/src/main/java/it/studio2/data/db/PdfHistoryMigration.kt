package it.studio2.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.util.UUID

/** Il nome rimane nei dati storici per compatibilità con i backup JSON v1/v2. */
internal object PdfHistoryMigration : Migration(3, 4) {
    private val tables = listOf("sessions", "chapters", "studied_ranges", "flashcards", "resolved_concepts")

    override fun migrate(db: SupportSQLiteDatabase) {
        for (table in tables) {
            db.execSQL("ALTER TABLE $table ADD COLUMN pdf_id TEXT REFERENCES pdfs(id) ON DELETE CASCADE")
            db.execSQL("CREATE INDEX index_${table}_pdf_id ON $table(pdf_id)")
        }
        linkLegacyHistory(db)
        // Il cooldown è temporaneo. La vecchia tabella usava la chiave API come PK.
        db.execSQL("DROP TABLE IF EXISTS api_key_states")
    }

    /** Da chiamare nella stessa transazione della migrazione o del ripristino legacy. */
    fun linkLegacyHistory(db: SupportSQLiteDatabase) {
        // Senza un documento corrispondente le righe restano esportabili con pdf_id NULL.
        for (table in tables) {
            db.execSQL("""
                UPDATE $table SET pdf_id = (SELECT MIN(id) FROM pdfs WHERE name = $table.pdf_name)
                WHERE pdf_id IS NULL
            """)
        }
        val duplicates = mutableListOf<Pair<String, String>>()
        db.query("""
            SELECT p.id, MIN(other.id) FROM pdfs p JOIN pdfs other ON p.name = other.name
            GROUP BY p.id HAVING p.id <> MIN(other.id)
        """).use { rows ->
            while (rows.moveToNext()) duplicates.add(rows.getString(0) to rows.getString(1))
        }
        // Ciascun omonimo vede lo stesso storico di prima, ora modificabile indipendentemente.
        for ((target, source) in duplicates) copyHistory(db, source, target)
    }

    private fun copyHistory(db: SupportSQLiteDatabase, source: String, target: String) {
        val prefix = UUID.randomUUID().toString() + "-"
        val columns = mapOf(
            "sessions" to "page_range, score, summary, correct, missing, inaccurate, suggestions, weak_point_details, created_at",
            "chapters" to "name, from_page, to_page",
            "studied_ranges" to "page_range, score, studied_at",
        )
        for ((table, fields) in columns) {
            db.execSQL("""
                INSERT INTO $table (id, pdf_id, pdf_name, $fields)
                SELECT ? || id, ?, pdf_name, $fields FROM $table WHERE pdf_id = ?
            """, arrayOf(prefix, target, source))
        }
        db.execSQL("""
            INSERT INTO resolved_concepts (pdf_id, pdf_name, concept_key, resolved_at)
            SELECT ?, pdf_name, concept_key, resolved_at FROM resolved_concepts WHERE pdf_id = ?
        """, arrayOf(target, source))

        val cards = mutableListOf<Long>()
        db.query("SELECT id FROM flashcards WHERE pdf_id = ?", arrayOf(source)).use { rows ->
            while (rows.moveToNext()) cards.add(rows.getLong(0))
        }
        for (id in cards) {
            db.execSQL("""
                INSERT INTO flashcards (pdf_id, pdf_name, concept, question, answer, excerpt, page_range,
                                        source_session_id, weak_point_type, created_at)
                SELECT ?, pdf_name, concept, question, answer, excerpt, page_range,
                       CASE WHEN source_session_id = '' THEN '' ELSE ? || source_session_id END,
                       weak_point_type, created_at FROM flashcards WHERE id = ?
            """, arrayOf(target, prefix, id))
            val newId = db.query("SELECT last_insert_rowid()").use {
                check(it.moveToFirst())
                it.getLong(0)
            }
            db.execSQL("""
                INSERT INTO flashcard_attempts (flashcard_id, user_answer, score, is_correct, ai_feedback, created_at)
                SELECT ?, user_answer, score, is_correct, ai_feedback, created_at
                FROM flashcard_attempts WHERE flashcard_id = ?
            """, arrayOf(newId, id))
        }
    }
}
