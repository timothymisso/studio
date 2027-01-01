package it.studio2.data

import android.content.Context
import android.net.Uri
import android.util.LruCache
import androidx.room.withTransaction
import it.studio2.data.db.AppDatabase
import it.studio2.data.db.PagesCodec
import it.studio2.data.db.PdfEntity
import it.studio2.pdf.PdfTextExtractor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Gestione PDF — import (copia in storage interno + parsing PDFium in background),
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
    private data class CachedPages(val path: String?, val pages: List<String>)
    private val pagesCache = LruCache<String, CachedPages>(16)

    fun observeAll(): Flow<List<PdfEntity>> = dao.observeAll()

    suspend fun getAll(): List<PdfEntity> = dao.getAll()

    suspend fun getById(id: String): PdfEntity? = dao.getById(id)

    suspend fun getByName(name: String): PdfEntity? = dao.getByName(name)

    fun getPages(pdf: PdfEntity): List<String> {
        pagesCache.get(pdf.id)?.takeIf { it.path == pdf.fileUri }?.let { return it.pages }
        val pages = PagesCodec.decompress(pdf.pages)
        // Cache solo i PDF già pronti: quelli in "processing" hanno pagine vuote.
        if (pdf.status == "ready" && pages.isNotEmpty()) {
            pagesCache.put(pdf.id, CachedPages(pdf.fileUri, pages))
        }
        return pages
    }

    /** Invalida la cache delle pagine di un PDF (dopo parsing o modifica). */
    private fun invalidatePages(pdfId: String) { pagesCache.remove(pdfId) }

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
        val destFile = File(target, "$id.pdf")
        var committed = false
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                destFile.outputStream().use { output -> input.copyTo(output) }
            } ?: error("Impossibile aprire il file selezionato")

            withContext(NonCancellable) {
                db.withTransaction {
                    val names = dao.names().toSet()
                    val stem = safeName.substringBeforeLast('.')
                    val extension = safeName.removePrefix(stem)
                    var name = safeName
                    var suffix = 2
                    while (name in names) name = "$stem (${suffix++})$extension"
                    val entity = PdfEntity(
                        id = id,
                        name = name,
                        savedAt = java.time.Instant.now().toString(),
                        fileUri = destFile.absolutePath,
                    )
                    dao.upsert(entity)
                    entity
                }.also { committed = true }
            }
        } finally {
            if (!committed) destFile.delete()
        }
    }

    /** Parsing del PDF e salvataggio pagine (da lanciare in background). */
    suspend fun parsePdf(entity: PdfEntity) = withContext(Dispatchers.IO) {
        try {
            val file = File(entity.fileUri ?: throw IllegalStateException("File mancante"))
            val pages = PdfTextExtractor.extractPages(context, file)
            val compressed = PagesCodec.compress(pages)
            if (dao.updateParsed(entity.id, "ready", pages.size, compressed, entity.fileUri) == 0) return@withContext
            // Pre-carica le pagine appena parse in cache: il primo accesso dall'UI
            // (guida studio / chat) non deve più decomprimere sulla UI thread.
            if (pages.isNotEmpty()) pagesCache.put(entity.id, CachedPages(entity.fileUri, pages))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            dao.updateParsed(entity.id, "error", 0, "[]", entity.fileUri)
            invalidatePages(entity.id)
        }
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        val file = db.withTransaction {
            val pdf = dao.getById(id) ?: return@withTransaction null
            db.flashcardDao().deleteAttemptsForPdf(id)
            db.settingDao().delete(Reviews.key(id))
            dao.deleteById(id)
            pdf.fileUri?.takeUnless { dao.hasFile(it) }?.let(::File)
        }
        invalidatePages(id)
        if (file?.parentFile == File(context.filesDir, "pdfs")) file.delete()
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
