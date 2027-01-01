package it.studio2.data.db

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Codec delle pagine PDF — comprime la lista di pagine come gzip e la salva
 * nella colonna `pages` come stringa.
 *
 * Formato corrente: `"gz64:" + Base64(gzip(json(pages)))`.
 * Base64 invece dell'hex legacy dimezza la dimensione della stringa e riduce
 * il costo di decodifica (niente `chunked(2).map { it.toInt(16) }`).
 *
 * Retro-compatibilità in lettura:
 * - `"gz64:"`  → Base64 (nuovo)
 * - `"gzip:"`  → hex (legacy, stesso formato del server)
 * - nessun prefisso → JSON semplice non compresso
 */
object PagesCodec {

    private const val PREFIX_B64 = "gz64:"
    private const val PREFIX_HEX = "gzip:" // legacy

    fun compress(pages: List<String>): String {
        val raw = Json.encodeToString(pages)
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(raw.toByteArray(Charsets.UTF_8)) }
        return PREFIX_B64 + Base64.getEncoder().encodeToString(bos.toByteArray())
    }

    fun decompress(raw: String): List<String> {
        if (raw.isEmpty()) return emptyList()

        // Dati compressi (nuovo Base64 o legacy hex): gunzip + parse.
        if (raw.startsWith(PREFIX_B64) || raw.startsWith(PREFIX_HEX)) {
            return try {
                val bytes = when {
                    raw.startsWith(PREFIX_B64) ->
                        Base64.getDecoder().decode(raw.removePrefix(PREFIX_B64))
                    else ->
                        raw.removePrefix(PREFIX_HEX)
                            .chunked(2).map { it.toInt(16).toByte() }.toByteArray()
                }
                parseJsonArray(gunzip(bytes))
            } catch (e: Exception) {
                // Dato corrotto: come nel codice originale, tentiamo il JSON semplice.
                parseJsonArray(raw)
            }
        }

        // JSON semplice non compresso (fallback / dati legacy).
        return parseJsonArray(raw)
    }

    private fun gunzip(bytes: ByteArray): String =
        GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
            .toString(Charsets.UTF_8)

    private fun parseJsonArray(json: String): List<String> = try {
        Json.decodeFromString<List<String>>(json)
    } catch (e: Exception) {
        emptyList()
    }
}
