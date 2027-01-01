package it.studio2.data

import android.content.Context
import androidx.room.withTransaction
import it.studio2.data.db.AppDatabase
import it.studio2.data.db.ChapterEntity
import it.studio2.data.db.FlashcardAttemptEntity
import it.studio2.data.db.FlashcardEntity
import it.studio2.data.db.PdfEntity
import it.studio2.data.db.PdfHistoryMigration
import it.studio2.data.db.ProviderEntity
import it.studio2.data.db.ResolvedConceptEntity
import it.studio2.data.db.SessionEntity
import it.studio2.data.db.SettingEntity
import it.studio2.data.db.StudiedRangeEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** ZIP con manifest e PDF separati. Accetta anche i precedenti backup JSON. */
@OptIn(ExperimentalSerializationApi::class)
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
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val pdfsDir get() = File(context.filesDir, "pdfs")
    private val lock = Mutex()

    private suspend fun snapshot() = db.withTransaction {
        Backup(
            version = 3,
            exportedAt = java.time.Instant.now().toString(),
            pdfs = db.pdfDao().getAll(),
            sessions = db.sessionDao().getAll(),
            chapters = db.chapterDao().getAll(),
            studiedRanges = db.studiedRangeDao().getAll(),
            providers = db.providerDao().getAll().map {
                it.copy(apiKeys = SecretCipher.decryptOrPlain(it.apiKeys))
            },
            flashcards = db.flashcardDao().getAll(),
            flashcardAttempts = db.flashcardDao().getAllAttempts(),
            resolvedConcepts = db.resolvedConceptDao().getAll(),
            settings = db.settingDao().getAll().map {
                if (it.key == "groq_api_key") it.copy(value = SecretCipher.decryptOrPlain(it.value)) else it
            },
        )
    }

    suspend fun export(output: OutputStream) = withContext(Dispatchers.IO) {
        lock.withLock {
            val backup = snapshot()
            val files = backup.pdfs.map { pdf -> pdf.fileUri?.let(::File) }
            val manifest = backup.copy(pdfs = backup.pdfs.mapIndexed { index, pdf ->
                pdf.copy(fileUri = files[index]?.let { "pdfs/$index.pdf" })
            })
            ZipOutputStream(output.buffered()).use { zip ->
                zip.putNextEntry(ZipEntry("studio.json"))
                json.encodeToStream(manifest, zip)
                zip.closeEntry()
                files.forEachIndexed { index, file ->
                    if (file != null) {
                        check(file.parentFile == pdfsDir && file.isFile && file.length() > 0) { "PDF mancante: ${backup.pdfs[index].name}" }
                        zip.putNextEntry(ZipEntry("pdfs/$index.pdf"))
                        file.inputStream().use { it.copyChecked(zip) }
                        zip.closeEntry()
                    }
                }
            }
        }
    }

    private suspend fun InputStream.copyChecked(output: OutputStream) {
        val buffer = ByteArray(64 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = read(buffer)
            if (count < 0) break
            output.write(buffer, 0, count)
        }
    }

    suspend fun import(input: InputStream) = withContext(Dispatchers.IO) {
        lock.withLock {
            val files = mutableMapOf<String, File>()
            var committed = false
            try {
                check(pdfsDir.isDirectory || pdfsDir.mkdirs()) { "Cartella PDF non scrivibile" }
                val stream = input.buffered()
                stream.mark(1)
                val zipped = stream.read() == 'P'.code
                stream.reset()
                val backup = if (zipped) readZip(stream, files) else readLegacy(stream, files)
                require(backup.pdfs.map { it.id }.distinct().size == backup.pdfs.size) { "ID PDF duplicati" }
                currentCoroutineContext().ensureActive()
                // Da qui fino al commit e alla pulizia nessuna cancellazione può eliminare file già in uso.
                withContext(NonCancellable) {
                    val obsolete = db.withTransaction {
                        val old = db.pdfDao().getAll().associate { it.id to it.fileUri?.let(::File) }
                        val pdfs = backup.pdfs.map { pdf ->
                            val file = files[pdf.id] ?: old[pdf.id]?.takeIf {
                                !zipped && it.parentFile == pdfsDir && it.isFile
                            }
                            pdf.copy(fileUri = file?.absolutePath)
                        }
                        restore(backup, pdfs)
                        old.values.filterNotNull().toSet() - pdfs.mapNotNull { it.fileUri?.let(::File) }.toSet()
                    }
                    committed = true
                    obsolete.filter { it.parentFile == pdfsDir }.forEach { it.delete() }
                }
            } finally {
                if (!committed) files.values.forEach { it.delete() }
            }
        }
    }

    private suspend fun readZip(input: InputStream, files: MutableMap<String, File>): Backup {
        ZipInputStream(input).use { zip ->
            require(zip.nextEntry?.name == "studio.json") { "Archivio Studio non valido" }
            val backup = json.decodeFromStream<Backup>(zip)
            require(backup.version == 3 && backup.exportedAt.isNotBlank()) { "Versione backup non valida" }
            backup.pdfs.forEachIndexed { index, pdf ->
                if (pdf.fileUri != null) {
                    require(pdf.fileUri == "pdfs/$index.pdf" && zip.nextEntry?.name == pdf.fileUri) {
                        "PDF mancante nel backup: ${pdf.name}"
                    }
                    saveFile(pdf.id, zip, files)
                }
            }
            require(zip.nextEntry == null) { "Contenuto inatteso nel backup" }
            return backup
        }
    }

    private suspend fun readLegacy(input: InputStream, files: MutableMap<String, File>): Backup {
        val backup = json.decodeFromStream<Backup>(input)
        require(backup.version in 1..2 && (backup.exportedAt.isNotBlank() || backup.pdfs.isNotEmpty())) {
            "Backup JSON non valido"
        }
        val ids = backup.pdfs.map { it.id }.toSet()
        for (pdf in backup.pdfFiles) {
            require(pdf.pdfId in ids) { "PDF sconosciuto nel backup" }
            Base64.getDecoder().wrap(pdf.dataBase64.byteInputStream()).use { saveFile(pdf.pdfId, it, files) }
        }
        return backup
    }

    // File nuovi, già nella destinazione finale. I percorsi del backup non vengono mai aperti.
    private suspend fun saveFile(id: String, input: InputStream, files: MutableMap<String, File>) {
        require(id !in files) { "File PDF duplicato" }
        val file = File.createTempFile("restored-", ".pdf", pdfsDir)
        files[id] = file
        file.outputStream().use { input.copyChecked(it) }
        require(file.length() > 0) { "PDF vuoto nel backup" }
    }

    private suspend fun restore(backup: Backup, pdfs: List<PdfEntity>) {
        // Svuota tutte le tabelle (prima le dipendenti, per evitare vincoli).
        db.flashcardDao().deleteAllAttempts()
        db.flashcardDao().deleteAll()
        db.studiedRangeDao().deleteAll()
        db.resolvedConceptDao().deleteAll()
        db.sessionDao().deleteAll()
        db.chapterDao().deleteAll()
        db.pdfDao().getAll().forEach { db.pdfDao().deleteById(it.id) }
        db.providerDao().getAll().forEach { db.providerDao().deleteById(it.id) }
        db.settingDao().deleteAll()

        // Reinserisce (ricifrando i segreti sul dispositivo corrente).
        pdfs.forEach { db.pdfDao().upsert(it) }
        backup.sessions.forEach { db.sessionDao().insert(it) }
        backup.chapters.forEach { db.chapterDao().upsertAll(listOf(it)) }
        backup.studiedRanges.forEach { db.studiedRangeDao().upsert(it) }
        val selected = backup.providers.firstOrNull { it.isSelected == 1 }
        backup.providers.forEach { provider ->
            db.providerDao().upsert(provider.copy(
                apiKeys = SecretCipher.encrypt(provider.apiKeys),
                isSelected = if (provider.id == selected?.id) 1 else 0,
            ))
        }
        backup.flashcards.forEach { db.flashcardDao().insert(it) }
        backup.flashcardAttempts.forEach { db.flashcardDao().insertAttempt(it) }
        backup.resolvedConcepts.forEach { db.resolvedConceptDao().insert(it) }
        backup.settings.forEach {
            db.settingDao().save(
                if (it.key == "groq_api_key") it.copy(value = SecretCipher.encrypt(it.value)) else it
            )
        }
        if (backup.version < 3) PdfHistoryMigration.linkLegacyHistory(db.openHelper.writableDatabase)
    }
}
