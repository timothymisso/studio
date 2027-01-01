package it.studio2.pdf

import android.content.Context
import android.os.ParcelFileDescriptor
import io.legere.pdfiumandroid.PdfiumCore
import java.io.File

/** Estrae una stringa per ogni pagina, preservando l'ordine del documento. */
object PdfTextExtractor {
    fun extractPages(context: Context, file: File): List<String> {
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
            PdfiumCore(context).newDocument(descriptor).use { document ->
                return (0 until document.getPageCount()).map { index ->
                    document.openPage(index).use { page ->
                        page.openTextPage().use { textPage ->
                            val count = textPage.textPageCountChars()
                            if (count < 0) throw IllegalStateException("Pagina PDF non leggibile")
                            if (count == 0) "" else (textPage.textPageGetText(0, count)
                                ?: throw IllegalStateException("Testo della pagina PDF non disponibile"))
                                .trimEnd('\u0000').trim()
                        }
                    }
                }
            }
        }
    }

}
