package it.studio2.data

import android.content.Context
import android.util.Base64
import androidx.room.withTransaction
import it.studio2.data.db.ApiKeyStateEntity
import it.studio2.data.db.AppDatabase
import it.studio2.data.db.ChapterEntity
import it.studio2.data.db.FlashcardAttemptEntity
import it.studio2.data.db.FlashcardEntity
import it.studio2.data.db.PdfEntity
import it.studio2.data.db.ProviderEntity
import it.studio2.data.db.ResolvedConceptEntity
import it.studio2.data.db.SessionEntity
import it.studio2.data.db.SettingEntity
import it.studio2.data.db.StudiedRangeEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Backup / ripristino dell'intero database e dei file PDF in un singolo file JSON.
 * (Piano §5.6 — export/import per backup e trasferimento dispositivo.)
 */
class BackupRepository(
    private val context: Context,
    private val db: AppDatabase,
) {

    @Serializable
    data class BackupPdfFile(
        val pdfId: String,
        val fileName: String,
        val dataBase64: String,
    )

    @Serializable
    data class Backup(
        val version: Int = 2,
        val exportedAt: String = "",
        val pdfs: List<PdfEntity> = emptyList(),
        val pdfFiles: List<BackupPdfFile> = emptyList(),
        val sessions: List<SessionEntity> = emptyList(),
        val chapters: List<ChapterEntity> = emptyList(),
        val studiedRanges: List<StudiedRangeEntity> = emptyList(),
        val providers: List<ProviderEntity> = emptyList(),
        val flashcards: List<FlashcardEntity> = emptyList(),
        val flashcardAttempts: List<FlashcardAttemptEntity> = emptyList(),
        val resolvedConcepts: List<ResolvedConceptEntity> = emptyList(),
        val settings: List<SettingEntity> = emptyList(),
        val apiKeyStates: List<ApiKeyStateEntity> = emptyList(),
    )

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    private val pdfsDir get() = File(context.filesDir, "pdfs")

    suspend fun export(): String = withContext(Dispatchers.IO) {
        val pdfs = db.pdfDao().getAll()
        val backup = Backup(
            exportedAt = java.time.Instant.now().toString(),
            pdfs = pdfs,
            pdfFiles = pdfs.mapNotNull { pdf ->
                val file = pdf.fileUri?.let(::File)?.takeIf { it.isFile } ?: return@mapNotNull null
                BackupPdfFile(
                    pdfId = pdf.id,
                    fileName = file.name,
                    dataBase64 = Base64.encodeToString(file.readBytes(), Base64.NO_WRAP),
                )
            },
            sessions = db.sessionDao().getAll(),
            chapters = db.chapterDao().getAll(),
            studiedRanges = db.studiedRangeDao().getAll(),
            // Le chiavi vengono decifrate in modo che il JSON resti portabile
            // su un altro dispositivo (la chiave Keystore è device-specific).
            providers = db.providerDao().getAll().map {
                it.copy(apiKeys = SecretCipher.decryptOrPlain(it.apiKeys))
            },
            flashcards = db.flashcardDao().getAll(),
            flashcardAttempts = db.flashcardDao().getAllAttempts(),
            resolvedConcepts = db.resolvedConceptDao().getAll(),
            settings = db.settingDao().getAll().map {
                if (it.key == "groq_api_key") it.copy(value = SecretCipher.decryptOrPlain(it.value)) else it
            },
            apiKeyStates = db.apiKeyStateDao().getAll(),
        )
        json.encodeToString(backup)
    }

    suspend fun import(jsonText: String) = withContext(Dispatchers.IO) {
        val backup = json.decodeFromString<Backup>(jsonText)

        // I file vengono prima scritti in una cartella di staging: se la decodifica
        // o la transazione falliscono, i dati e i PDF esistenti restano intatti.
        val stagingDir = File(context.filesDir, "pdfs_import_staging")
        if (stagingDir.exists()) stagingDir.deleteRecursively()
        stagingDir.mkdirs()

        var transactionDone = false
        try {
            val restoredNames = mutableMapOf<String, String>()
            backup.pdfFiles.forEach { pdfFile ->
                val safeName = File(pdfFile.fileName).name.ifBlank {
                    "${pdfFile.pdfId}-document.pdf"
                }
                val bytes = Base64.decode(pdfFile.dataBase64, Base64.DEFAULT)
                File(stagingDir, safeName).writeBytes(bytes)
                restoredNames[pdfFile.pdfId] = safeName
            }

            db.withTransaction {
                // Svuota tutte le tabelle (prima le dipendenti, per evitare vincoli).
                db.flashcardDao().deleteAllAttempts()
                db.flashcardDao().deleteAll()
                db.studiedRangeDao().deleteAll()
                db.resolvedConceptDao().deleteAll()
                db.sessionDao().deleteAll()
                db.chapterDao().deleteAll()
                db.pdfDao().getAll().forEach { db.pdfDao().deleteById(it.id) }
                db.providerDao().getAll().forEach { db.providerDao().deleteById(it.id) }
                db.apiKeyStateDao().deleteAll()
                db.settingDao().deleteAll()

                // Reinserisce (ricifrando i segreti sul dispositivo corrente).
                backup.pdfs.forEach { pdf ->
                    val restoredName = restoredNames[pdf.id]
                    val fileUri = when {
                        restoredName != null -> File(pdfsDir, restoredName).absolutePath
                        // Backup precedente senza file: mantiene il percorso solo se esiste ancora.
                        else -> pdf.fileUri?.takeIf { File(it).isFile }
                    }
                    db.pdfDao().upsert(pdf.copy(fileUri = fileUri))
                }
                backup.sessions.forEach { db.sessionDao().insert(it) }
                backup.chapters.forEach { db.chapterDao().upsertAll(listOf(it)) }
                backup.studiedRanges.forEach { db.studiedRangeDao().upsert(it) }
                backup.providers.forEach {
                    db.providerDao().upsert(it.copy(apiKeys = SecretCipher.encrypt(it.apiKeys) ?: it.apiKeys))
                }
                backup.flashcards.forEach { db.flashcardDao().insert(it) }
                backup.flashcardAttempts.forEach { db.flashcardDao().insertAttempt(it) }
                backup.resolvedConcepts.forEach { db.resolvedConceptDao().insert(it) }
                backup.settings.forEach {
                    db.settingDao().save(
                        if (it.key == "groq_api_key") it.copy(value = SecretCipher.encrypt(it.value) ?: it.value) else it
                    )
                }
                backup.apiKeyStates.forEach { db.apiKeyStateDao().upsert(it) }
            }
            transactionDone = true

            // Transazione riuscita: sostituisce i file PDF nella cartella definitiva.
            val keptNames = backup.pdfs.mapNotNull { pdf ->
                if (pdf.id in restoredNames) return@mapNotNull null
                pdf.fileUri?.let(::File)
                    ?.takeIf { it.isFile && it.parentFile?.canonicalPath == pdfsDir.canonicalPath }
                    ?.name
            }.toSet()
            pdfsDir.mkdirs()
            pdfsDir.listFiles()?.forEach { file ->
                if (file.name !in keptNames) file.delete()
            }
            stagingDir.listFiles()?.forEach { file ->
                val target = File(pdfsDir, file.name)
                if (target.exists()) target.delete()
                file.renameTo(target)
            }
            stagingDir.deleteRecursively()
        } finally {
            // Se la transazione non è partita/è fallita, i vecchi PDF sono ancora al
            // loro posto e lo staging si può eliminare. Se è già stata confermata,
            // lo staging resta solo in caso di errore nello spostamento dei file.
            if (!transactionDone) stagingDir.deleteRecursively()
        }
    }
}
