package it.studio2.data

import android.content.Context
import android.net.Uri
import android.util.LruCache
import it.studio2.data.db.AppDatabase
import it.studio2.data.db.PagesCodec
import it.studio2.data.db.PdfEntity
import it.studio2.pdf.PdfTextExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Gestione PDF — import (copia in storage interno + parsing pdfbox in background),
 * elenco, pagine, eliminazione. Porting di app.py (api_upload_pdf + parse).
 */
class PdfRepository(
    private val context: Context,
    private val db: AppDatabase,
) {
    private val dao get() = db.pdfDao()

    /**
     * Cache in-memory delle pagine decompresse (chiave = id PDF).
     * Evita di decomprimere + parsare l'intero documento a ogni turno di chat
     * o valutazione: il testo viene decompresso una sola volta per PDF.
     */
    private val pagesCache = object : LruCache<String, List<String>>(16) {
        override fun sizeOf(key: String, value: List<String>): Int = 1
    }

    fun observeAll(): Flow<List<PdfEntity>> = dao.observeAll()

    suspend fun getAll(): List<PdfEntity> = dao.getAll()

    suspend fun getById(id: String): PdfEntity? = dao.getById(id)

    suspend fun getByName(name: String): PdfEntity? = dao.getByName(name)

    fun getPages(pdf: PdfEntity): List<String> {
        pagesCache.get(pdf.id)?.let { return it }
        val pages = PagesCodec.decompress(pdf.pages)
        // Cache solo i PDF già pronti: quelli in "processing" hanno pagine vuote.
        if (pdf.status == "ready" && pages.isNotEmpty()) {
            pagesCache.put(pdf.id, pages)
        }
        return pages
    }

    /** Invalida la cache delle pagine di un PDF (dopo parsing o modifica). */
    fun invalidatePages(pdfId: String) = pagesCache.remove(pdfId)

    /** Svuota completamente la cache delle pagine (dopo un import di backup). */
    fun invalidateAll() = pagesCache.evictAll()

    /**
     * Copia il PDF selezionato (SAF) nello storage interno e avvia il parsing.
     * Ritorna l'entità appena creata (status "processing").
     */
    suspend fun importPdf(uri: Uri, displayName: String): PdfEntity = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val safeName = displayName
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "document.pdf" }

        val target = File(context.filesDir, "pdfs").apply { mkdirs() }
        val destFile = File(target, "$id-$safeName")

        context.contentResolver.openInputStream(uri)?.use { input ->
            destFile.outputStream().use { output -> input.copyTo(output) }
        } ?: throw IllegalStateException("Impossibile aprire il file selezionato")

        val entity = PdfEntity(
            id = id,
            name = safeName,
            status = "processing",
            savedAt = java.time.Instant.now().toString(),
            fileUri = destFile.absolutePath,
        )
        dao.upsert(entity)
        entity
    }

    /** Parsing del PDF e salvataggio pagine (da lanciare in background). */
    suspend fun parsePdf(entity: PdfEntity) = withContext(Dispatchers.IO) {
        try {
            val file = File(entity.fileUri ?: throw IllegalStateException("File mancante"))
            val pages = PdfTextExtractor.extractPages(context, file)
            val compressed = PagesCodec.compress(pages)
            dao.updateParsed(entity.id, "ready", pages.size, compressed)
            // Pre-carica le pagine appena parse in cache: il primo accesso dall'UI
            // (guida studio / chat) non deve più decomprimere sulla UI thread.
            if (pages.isNotEmpty()) pagesCache.put(entity.id, pages)
        } catch (e: Exception) {
            dao.updateParsed(entity.id, "error", 0, "[]")
            invalidatePages(entity.id)
        }
    }

    suspend fun delete(id: String) {
        val pdf = dao.getById(id) ?: return
        val pdfName = pdf.name
        invalidatePages(id)

        // 1. Elimina il file PDF dal disco
        pdf.fileUri?.let { runCatching { File(it).delete() } }

        // 2. Elimina tutto il contenuto correlato (cascata completa)
        db.sessionDao().deleteForPdf(pdfName)          // sessioni + punti deboli (derivati)
        db.chapterDao().deleteForPdf(pdfName)          // capitoli
        db.studiedRangeDao().deleteForPdf(pdfName)     // intervalli studiati
        db.flashcardDao().deleteAttemptsForPdf(pdfName) // tentativi flashcard
        db.flashcardDao().deleteForPdf(pdfName)        // flashcard
        db.resolvedConceptDao().deleteForPdf(pdfName)  // concetti risolti

        // 3. Elimina il PDF dal database
        dao.deleteById(id)
    }

    fun getTextForRange(pdf: PdfEntity, pageRange: String, separator: String = "\n\n"): String {
        val pages = getPages(pdf)
        val parts = pageRange.split("-")
        if (parts.size != 2) return ""
        val start = parts[0].trim().toIntOrNull() ?: return ""
        val end = parts[1].trim().toIntOrNull() ?: return ""
        val startIdx = (start - 1).coerceAtLeast(0)
        val endIdx = end.coerceAtMost(pages.size)
        if (startIdx >= endIdx) return ""
        return pages.subList(startIdx, endIdx).joinToString(separator)
    }
}
