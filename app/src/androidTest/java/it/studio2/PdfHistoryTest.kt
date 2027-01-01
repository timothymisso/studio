package it.studio2

import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import it.studio2.data.BackupRepository
import it.studio2.data.PdfRepository
import it.studio2.data.SecretCipher
import it.studio2.data.SettingsRepository
import it.studio2.data.StudyRepository
import it.studio2.data.db.AppDatabase
import it.studio2.data.db.PdfHistoryMigration
import it.studio2.data.db.SessionEntity
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.UUID

class PdfHistoryTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val temp = Files.createTempDirectory(app.cacheDir.toPath(), "pdf-test").toFile()
    private val context = object : ContextWrapper(app) {
        override fun getFilesDir() = temp
    }
    private val name = "test-" + UUID.randomUUID()
    private val db = Room.databaseBuilder(context, AppDatabase::class.java, name)
        .addMigrations(PdfHistoryMigration).build()
    private val pdfs = PdfRepository(context, db)
    private val backups = BackupRepository(context, db)

    @After
    fun cleanup() {
        db.close()
        app.deleteDatabase(name)
        temp.deleteRecursively()
    }

    @Test
    fun realV3UpgradeCopiesSharedHistoryAndAttempts() = runBlocking {
        app.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { sql ->
            sql.execSQL("CREATE TABLE pdfs (id TEXT NOT NULL, name TEXT NOT NULL, total_pages INTEGER NOT NULL, pages TEXT NOT NULL, status TEXT NOT NULL, saved_at TEXT NOT NULL, file_uri TEXT, PRIMARY KEY(id))")
            sql.execSQL("CREATE TABLE sessions (id TEXT NOT NULL, pdf_name TEXT NOT NULL, page_range TEXT NOT NULL, score INTEGER NOT NULL, summary TEXT NOT NULL, correct TEXT NOT NULL, missing TEXT NOT NULL, inaccurate TEXT NOT NULL, suggestions TEXT NOT NULL, weak_point_details TEXT, created_at TEXT NOT NULL, PRIMARY KEY(id))")
            sql.execSQL("CREATE TABLE chapters (id TEXT NOT NULL, pdf_name TEXT NOT NULL, name TEXT NOT NULL, from_page INTEGER NOT NULL, to_page INTEGER NOT NULL, PRIMARY KEY(id))")
            sql.execSQL("CREATE TABLE studied_ranges (id TEXT NOT NULL, pdf_name TEXT NOT NULL, page_range TEXT NOT NULL, score INTEGER NOT NULL, studied_at TEXT NOT NULL, PRIMARY KEY(id))")
            sql.execSQL("CREATE TABLE providers (id TEXT NOT NULL, name TEXT NOT NULL, endpoint TEXT NOT NULL, model TEXT NOT NULL, api_keys TEXT NOT NULL, is_active INTEGER NOT NULL, is_selected INTEGER NOT NULL, created_at TEXT NOT NULL, PRIMARY KEY(id))")
            sql.execSQL("CREATE TABLE flashcards (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, pdf_name TEXT NOT NULL, concept TEXT NOT NULL, question TEXT NOT NULL, answer TEXT NOT NULL, excerpt TEXT NOT NULL, page_range TEXT NOT NULL, source_session_id TEXT NOT NULL, weak_point_type TEXT NOT NULL, created_at TEXT NOT NULL)")
            sql.execSQL("CREATE TABLE flashcard_attempts (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, flashcard_id INTEGER NOT NULL, user_answer TEXT NOT NULL, score INTEGER NOT NULL, is_correct INTEGER NOT NULL, ai_feedback TEXT NOT NULL, created_at TEXT NOT NULL)")
            sql.execSQL("CREATE TABLE resolved_concepts (pdf_name TEXT NOT NULL, concept_key TEXT NOT NULL, resolved_at TEXT NOT NULL, id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL)")
            sql.execSQL("CREATE TABLE settings (key TEXT NOT NULL, value TEXT NOT NULL, PRIMARY KEY(key))")
            sql.execSQL("CREATE TABLE api_key_states (apiKey TEXT NOT NULL, provider_id TEXT NOT NULL, drained INTEGER NOT NULL, cooldown_until INTEGER NOT NULL, failures INTEGER NOT NULL, PRIMARY KEY(apiKey))")
            sql.execSQL("INSERT INTO pdfs VALUES ('a','notes',1,'[]','ready','',NULL),('b','notes',1,'[]','ready','',NULL)")
            sql.execSQL("INSERT INTO sessions VALUES ('s','notes','1-1',90,'','[]','[]','[]','[]',NULL,'')")
            sql.execSQL("INSERT INTO chapters VALUES ('c','notes','Intro',1,1)")
            sql.execSQL("INSERT INTO studied_ranges VALUES ('r','notes','1-1',90,'')")
            sql.execSQL("INSERT INTO flashcards VALUES (1,'notes','test','q','a','','','s','','')")
            sql.execSQL("INSERT INTO flashcard_attempts VALUES (1,1,'a',100,1,'','')")
            sql.execSQL("INSERT INTO resolved_concepts VALUES ('notes','test','',1)")
            sql.version = 3
        }

        assertEquals(2, db.sessionDao().getAll().size)
        pdfs.delete("a")
        val session = db.sessionDao().getForPdf("b").single()
        val card = db.flashcardDao().getForPdf("b").single()
        assertEquals(session.id, card.sourceSessionId)
        assertEquals(card.id, db.flashcardDao().getAllAttempts().single().flashcardId)
        assertEquals("b", db.chapterDao().getAll().single().pdfId)
        assertEquals("b", db.studiedRangeDao().getAll().single().pdfId)
        assertEquals("b", db.resolvedConceptDao().getAll().single().pdfId)
        assertEquals(1, db.sessionDao().getAll().size)
        assertEquals(1, db.flashcardDao().getAll().size)
    }

    @Test
    fun duplicateImportsAndBackupRoundTrip() = runBlocking {
        val source = File(temp, "notes.pdf")
        source.writeText("one")
        val first = pdfs.importPdf(Uri.fromFile(source), "notes.pdf")
        source.writeText("two")
        val second = pdfs.importPdf(Uri.fromFile(source), "notes.pdf")
        assertNotEquals(first.name, second.name)
        val study = StudyRepository(db)
        study.saveChapters(first, listOf(Triple("A", 1, 2)))
        study.saveChapters(second, listOf(Triple("B", 2, 3)))
        val out = ByteArrayOutputStream()
        backups.export(out)
        pdfs.delete(first.id)
        assertEquals("B", study.getChapters(second.id).single().name)
        backups.import(out.toByteArray().inputStream())
        assertEquals("A", study.getChapters(first.id).single().name)
        assertEquals("one", File(pdfs.getById(first.id)!!.fileUri!!).readText())
        assertEquals("two", File(pdfs.getById(second.id)!!.fileUri!!).readText())
        val before = pdfs.getAll()
        val truncated = out.toByteArray().copyOf(out.size() / 3)
        assertTrue(runCatching { backups.import(truncated.inputStream()) }.isFailure)
        assertEquals(before, pdfs.getAll())
        assertTrue(before.all { File(it.fileUri!!).isFile })
    }

    @Test
    fun legacyImportAndFailedTransactionKeepFilesConsistent() = runBlocking {
        val legacy = """{"pdfs":[{"id":"a","name":"n","savedAt":""},{"id":"b","name":"n","savedAt":""}],
            "pdfFiles":[{"pdfId":"a","fileName":"same.pdf","dataBase64":"YQ=="},
            {"pdfId":"b","fileName":"same.pdf","dataBase64":"Yg=="}],
            "sessions":[{"id":"s","pdfName":"n","createdAt":""}]}"""
        backups.import(legacy.byteInputStream())
        assertEquals(2, db.sessionDao().getAll().size)
        val previous = pdfs.getAll()
        previous.forEach { assertEquals(it.id, File(it.fileUri!!).readText()) }
        val invalid = Json.decodeFromString<BackupRepository.Backup>(legacy)
        val duplicate = SessionEntity("s", "n", createdAt = "")
        val bad = Json.encodeToString(invalid.copy(sessions = listOf(duplicate, duplicate)))
        assertTrue(runCatching { backups.import(bad.byteInputStream()) }.isFailure)
        assertEquals(previous, pdfs.getAll())
        assertEquals(2, File(temp, "pdfs").listFiles()!!.size)
        previous.forEach { assertEquals(it.id, File(it.fileUri!!).readText()) }
    }

    @Test
    fun providerSelectionAndSecretsSurviveBackup() = runBlocking {
        val settings = SettingsRepository(db)
        settings.saveProvider(name = "first", isSelected = true)
        val active = settings.saveProvider(name = "second", apiKeys = listOf("key"), isSelected = true)
        settings.setGroqApiKey("gsk_test")
        val output = ByteArrayOutputStream()
        backups.export(output)
        backups.import(output.toByteArray().inputStream())
        assertEquals(active, settings.getAll().single { it.isSelected == 1 })
        assertEquals("gsk_test", settings.getGroqApiKey())
        assertNotEquals("gsk_test", db.settingDao().get("groq_api_key")!!.value)
        assertNotEquals(active.apiKeys, db.providerDao().getSelected()!!.apiKeys)
    }

    @Test
    fun unavailableCiphertextIsNeverUsedAsAnApiKey() {
        assertEquals("gsk_test", SecretCipher.decryptOrPlain("gsk_test"))
        assertEquals("", SecretCipher.decryptOrPlain("AAAAAAAAAAAAAAAA:AAAAAAAAAAAAAAAAAAAAAA=="))
    }
}
