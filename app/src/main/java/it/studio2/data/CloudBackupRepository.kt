package it.studio2.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import it.studio2.net.Http
import it.studio2.net.readResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/**
 * Backup cloud e sincronizzazione con il server dell'utente.
 *
 * L'app resta offline-first: qui non gira nulla in background e nessuna
 * operazione tocca il database locale finché l'utente non chiede un ripristino.
 * Il backup riusa il formato ZIP di [BackupRepository].
 */
class CloudBackupRepository(
    private val context: Context,
    private val backup: BackupRepository,
    private val settings: SettingsRepository,
) {

    @Serializable
    data class ServerBackupMeta(
        val exists: Boolean = false,
        val updatedAt: String? = null,
        val sizeBytes: Long? = null,
        val sha256: String? = null,
    )

    private val json = Json { ignoreUnknownKeys = true }

    // Il backup può includere PDF grandi: timeout più lunghi del client AI.
    private val syncClient: OkHttpClient by lazy {
        Http.client.newBuilder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.MINUTES)
            .writeTimeout(10, TimeUnit.MINUTES)
            .build()
    }

    // ── Server di sincronizzazione ──────────────────────────────────────────

    suspend fun uploadToServer(): ServerBackupMeta {
        val base = baseUrl()
        val token = tokenOrThrow()
        val tmp = File.createTempFile("studio2-upload-", ".zip", context.cacheDir)
        try {
            tmp.outputStream().buffered().use { backup.export(it) }
            check(tmp.length() > 0) { "Backup vuoto" }
            val request = Request.Builder()
                .url("$base/api/v1/backup")
                .header("Authorization", "Bearer $token")
                .post(tmp.asRequestBody("application/zip".toMediaType()))
                .build()
            val meta = syncClient.newCall(request).readResponse { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) error(httpError(response.code, body))
                json.decodeFromString<ServerBackupMeta>(body)
            }
            settings.setSyncLastAt(meta.updatedAt ?: Instant.now().toString())
            return meta
        } finally {
            tmp.delete()
        }
    }

    suspend fun serverMeta(): ServerBackupMeta {
        val base = baseUrl()
        val token = tokenOrThrow()
        val request = Request.Builder()
            .url("$base/api/v1/backup/meta")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        return syncClient.newCall(request).readResponse { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) error(httpError(response.code, body))
            json.decodeFromString<ServerBackupMeta>(body)
        }
    }

    /** Scarica l'ultimo backup dal server e lo importa (sostituisce i dati locali). */
    suspend fun downloadFromServer() {
        val meta = serverMeta()
        require(meta.exists) { "Nessun backup caricato sul server" }
        val base = baseUrl()
        val token = tokenOrThrow()
        val tmp = File.createTempFile("studio2-restore-", ".zip", context.cacheDir)
        try {
            val request = Request.Builder()
                .url("$base/api/v1/backup")
                .header("Authorization", "Bearer $token")
                .get()
                .build()
            syncClient.newCall(request).readResponse { response ->
                val body = response.body
                if (!response.isSuccessful) {
                    error(httpError(response.code, body?.string().orEmpty()))
                }
                val stream = body?.byteStream() ?: error("Risposta del server vuota")
                stream.use { input ->
                    tmp.outputStream().buffered().use { input.copyTo(it) }
                }
            }
            check(tmp.length() > 0) { "Backup scaricato vuoto" }
            tmp.inputStream().buffered().use { backup.import(it) }
            settings.setSyncLastAt(meta.updatedAt ?: Instant.now().toString())
        } finally {
            tmp.delete()
        }
    }

    private suspend fun baseUrl(): String {
        val raw = settings.getSyncServerUrl()
        require(raw.isNotBlank()) { "Inserisci l'URL del server di sincronizzazione" }
        val parsed = raw.toHttpUrlOrNull() ?: error("URL del server non valido: $raw")
        return parsed.toString().trimEnd('/')
    }

    private suspend fun tokenOrThrow(): String {
        val token = settings.getSyncToken()
        require(token.isNotBlank()) { "Inserisci il token di sincronizzazione" }
        return token
    }

    private fun httpError(code: Int, body: String): String {
        val detail = runCatching {
            json.parseToJsonElement(body).jsonObject["error"]?.jsonPrimitive?.content
        }.getOrNull()?.takeIf { it.isNotBlank() }
        return when (code) {
            401, 403 -> "Token del server rifiutato (HTTP $code)"
            404 -> detail ?: "Backup non trovato sul server (HTTP 404)"
            413 -> "Backup troppo grande per il server (HTTP 413)"
            else -> detail ?: "Il server ha risposto HTTP $code"
        }
    }

    // ── Google Drive / cartella cloud via SAF ──────────────────────────────

    suspend fun setDriveFolder(uri: Uri) = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            resolver.takePersistableUriPermission(uri, flags)
        } catch (e: SecurityException) {
            error("Accesso permanente alla cartella non concesso: ${e.message}")
        }
        val tree = DocumentFile.fromTreeUri(context, uri) ?: error("Cartella non accessibile")
        settings.setDriveTreeUri(uri.toString())
        settings.setDriveFolderName(tree.name ?: "Cartella selezionata")
    }

    /** Salva un nuovo ZIP timestampato nella cartella scelta, conservando gli ultimi 5. */
    suspend fun uploadToDrive(): String = withContext(Dispatchers.IO) {
        val tree = driveTree()
        val stamp = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
            .withZone(ZoneOffset.UTC)
            .format(Instant.now())
        val name = "$DRIVE_PREFIX$stamp.zip"
        val doc = tree.createFile("application/zip", name)
            ?: error("Impossibile creare il file nella cartella scelta")
        try {
            val output = context.contentResolver.openOutputStream(doc.uri, "w")
                ?: error("Impossibile aprire il file per la scrittura")
            output.use { backup.export(it) }
            check(doc.length() > 0) { "Backup vuoto" }
        } catch (e: Exception) {
            doc.delete()
            throw e
        }
        runCatching {
            tree.listFiles()
                .filter { it.isFile && it.name?.let(::isBackupName) == true }
                .sortedBy { it.name }
                .dropLast(5)
                .forEach { it.delete() }
        }
        settings.setDriveLastAt(Instant.now().toString())
        return@withContext name
    }

    /** Trova il backup più recente nella cartella e lo importa al posto dei dati locali. */
    suspend fun downloadFromDrive(): String = withContext(Dispatchers.IO) {
        val tree = driveTree()
        val latest = tree.listFiles()
            .filter { it.isFile && it.name?.let(::isBackupName) == true }
            .maxByOrNull { it.name ?: "" }
            ?: error("Nessun backup trovato nella cartella scelta")
        val input = context.contentResolver.openInputStream(latest.uri)
            ?: error("Impossibile leggere il backup selezionato")
        input.use { backup.import(it) }
        settings.setDriveLastAt(Instant.now().toString())
        return@withContext latest.name ?: "backup"
    }

    private suspend fun driveTree(): DocumentFile {
        val uri = settings.getDriveTreeUri()
        require(uri.isNotBlank()) { "Scegli prima una cartella Google Drive" }
        val tree = DocumentFile.fromTreeUri(context, Uri.parse(uri))
            ?: error("Cartella Google Drive non accessibile")
        if (!tree.exists() || !tree.canWrite()) {
            error("La cartella non è più accessibile: sceglila di nuovo")
        }
        return tree
    }

    private fun isBackupName(name: String): Boolean =
        name == LEGACY_DRIVE_BACKUP_NAME || (name.startsWith(DRIVE_PREFIX) && name.endsWith(".zip"))

    private companion object {
        const val DRIVE_PREFIX = "studio2-backup-"
        const val LEGACY_DRIVE_BACKUP_NAME = "studio2-backup.zip"
    }
}
