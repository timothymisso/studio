package it.studio2.pdf

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File

/**
 * Estrazione testo PDF con pdfbox-android (porting di pdf_parser.py).
 * Ritorna una stringa per pagina, come la web app.
 */
object PdfTextExtractor {

    fun extractPages(context: Context, file: File): List<String> {
        PDFBoxResourceLoader.init(context)
        PDDocument.load(file).use { doc ->
            val stripper = PDFTextStripper()
            val pages = mutableListOf<String>()
            for (i in 1..doc.numberOfPages) {
                stripper.startPage = i
                stripper.endPage = i
                val text = stripper.getText(doc).trim()
                pages.add(text)
            }
            return pages
        }
    }
}
