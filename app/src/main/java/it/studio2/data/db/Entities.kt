package it.studio2.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

// ═══════════════════════════════════════════════════════════════════════════
// Entità Room — specchio dello schema SQLite della web app (database.py)
// Senza user_id: app single-user. Senza tabella users.
// ═══════════════════════════════════════════════════════════════════════════

@Entity(tableName = "pdfs")
@Serializable
data class PdfEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "total_pages") val totalPages: Int = 0,
    // Pagine compresse "gzip:" + hex (stesso formato del server) — vedi PagesCodec
    val pages: String = "[]",
    val status: String = "processing",
    @ColumnInfo(name = "saved_at") val savedAt: String,
    // Percorso della copia nello storage interno
    @ColumnInfo(name = "file_uri") val fileUri: String? = null,
)

@Entity(
    tableName = "sessions",
    foreignKeys = [ForeignKey(
        entity = PdfEntity::class, parentColumns = ["id"], childColumns = ["pdf_id"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("pdf_id")],
)
@Serializable
data class SessionEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "pdf_name") val pdfName: String,
    @ColumnInfo(name = "page_range") val pageRange: String = "",
    val score: Int = 0,
    val summary: String = "",
    val correct: String = "[]",
    val missing: String = "[]",
    val inaccurate: String = "[]",
    val suggestions: String = "[]",
    @ColumnInfo(name = "weak_point_details") val weakPointDetails: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "pdf_id") val pdfId: String? = null,
)

@Entity(
    tableName = "chapters",
    foreignKeys = [ForeignKey(
        entity = PdfEntity::class, parentColumns = ["id"], childColumns = ["pdf_id"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("pdf_id")],
)
@Serializable
data class ChapterEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "pdf_name") val pdfName: String,
    val name: String,
    @ColumnInfo(name = "from_page") val fromPage: Int,
    @ColumnInfo(name = "to_page") val toPage: Int,
    @ColumnInfo(name = "pdf_id") val pdfId: String? = null,
)

@Entity(
    tableName = "studied_ranges",
    foreignKeys = [ForeignKey(
        entity = PdfEntity::class, parentColumns = ["id"], childColumns = ["pdf_id"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("pdf_id")],
)
@Serializable
data class StudiedRangeEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "pdf_name") val pdfName: String,
    @ColumnInfo(name = "page_range") val pageRange: String,
    val score: Int = 0,
    @ColumnInfo(name = "studied_at") val studiedAt: String,
    @ColumnInfo(name = "pdf_id") val pdfId: String? = null,
)

@Entity(tableName = "providers")
@Serializable
data class ProviderEntity(
    @PrimaryKey val id: String,
    val name: String,
    val endpoint: String = "",
    val model: String = "",
    // Lista chiavi API come JSON string (["gsk_...", ...])
    @ColumnInfo(name = "api_keys") val apiKeys: String = "[]",
    @ColumnInfo(name = "is_active") val isActive: Int = 1,
    @ColumnInfo(name = "is_selected") val isSelected: Int = 0,
    @ColumnInfo(name = "created_at") val createdAt: String,
)

@Entity(
    tableName = "flashcards",
    foreignKeys = [ForeignKey(
        entity = PdfEntity::class, parentColumns = ["id"], childColumns = ["pdf_id"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("pdf_id")],
)
@Serializable
data class FlashcardEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    @ColumnInfo(name = "pdf_name") val pdfName: String,
    val concept: String,
    val question: String,
    val answer: String,
    val excerpt: String = "",
    @ColumnInfo(name = "page_range") val pageRange: String = "",
    @ColumnInfo(name = "source_session_id") val sourceSessionId: String = "",
    @ColumnInfo(name = "weak_point_type") val weakPointType: String = "",
    @ColumnInfo(name = "created_at") val createdAt: String = "",
    @ColumnInfo(name = "pdf_id") val pdfId: String? = null,
)

@Entity(tableName = "flashcard_attempts")
@Serializable
data class FlashcardAttemptEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    @ColumnInfo(name = "flashcard_id") val flashcardId: Int,
    @ColumnInfo(name = "user_answer") val userAnswer: String,
    val score: Int = 0,
    @ColumnInfo(name = "is_correct") val isCorrect: Int = 0,
    @ColumnInfo(name = "ai_feedback") val aiFeedback: String = "",
    @ColumnInfo(name = "created_at") val createdAt: String = "",
)

@Entity(
    tableName = "resolved_concepts",
    foreignKeys = [ForeignKey(
        entity = PdfEntity::class, parentColumns = ["id"], childColumns = ["pdf_id"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("pdf_id")],
)
@Serializable
data class ResolvedConceptEntity(
    @ColumnInfo(name = "pdf_name") val pdfName: String,
    @ColumnInfo(name = "concept_key") val conceptKey: String,
    @ColumnInfo(name = "resolved_at") val resolvedAt: String = "",
    @ColumnInfo(name = "pdf_id") val pdfId: String? = null,
) {
    @PrimaryKey(autoGenerate = true)
    var id: Int = 0
}

@Entity(tableName = "settings")
@Serializable
data class SettingEntity(
    @PrimaryKey val key: String,
    val value: String,
)
