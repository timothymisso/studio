package it.studio2

import android.content.Context
import it.studio2.ai.AiClient
import it.studio2.data.BackupRepository
import it.studio2.data.CloudBackupRepository
import it.studio2.data.FlashcardRepository
import it.studio2.data.PdfRepository
import it.studio2.data.SettingsRepository
import it.studio2.data.StudyRepository
import it.studio2.data.db.AppDatabase
import it.studio2.audio.LocalWhisper
import it.studio2.audio.WhisperModelStore
import it.studio2.audio.WhisperModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.util.concurrent.ConcurrentHashMap

/**
 * DI manuale — un solo container creato in Application.
 */
class AppContainer(context: Context) {

    val db: AppDatabase = AppDatabase.get(context)

    init {
        LocalWhisper.init(context)
    }

    val whisperModels = WhisperModel.entries.associateWith { WhisperModelStore(context, it) }

    /**
     * Scope applicativo (sopravvive al ciclo di vita dei singoli ViewModel):
     * usato per le operazioni lunghe come il parsing PDF, che non devono morire
     * quando l'utente naviga tra le tab o il ViewModel viene ricreato.
     */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Stato di cooldown delle API key in memoria (apiKey -> cooldownUntil ms).
     * Prima questo stato faceva round-trip su Room a ogni chiamata AI/retry;
     * ora vive in memoria: il cooldown (60s) è uno stato effimero che non deve
     * sopravvivere al processo.
     */
    private val keyCooldowns = ConcurrentHashMap<String, Long>()

    val settings: SettingsRepository = SettingsRepository(db)

    val reviews = it.studio2.data.Reviews(settings)

    val ai: AiClient = AiClient(
        getSelectedProvider = { settings.getSelected() },
        getDrainedKeys = { _ ->
            keyCooldowns.entries
                .filter { it.value > System.currentTimeMillis() }
                .map { it.key }
                .toSet()
        },
        markKeyDrained = { _, key ->
            if (key.isNotBlank()) {
                keyCooldowns[key] = System.currentTimeMillis() + 60_000
            }
        },
        markKeyHealthy = { _, key ->
            if (key.isNotBlank()) {
                keyCooldowns.remove(key)
            }
        },
    )

    val pdfs: PdfRepository = PdfRepository(context, db)

    val study: StudyRepository = StudyRepository(db)

    val flashcards: FlashcardRepository = FlashcardRepository(db, ai)

    val backup: BackupRepository = BackupRepository(context, db)

    val cloud: CloudBackupRepository = CloudBackupRepository(context, backup, settings)

    /** Inizializzazione: seed provider di default. Da chiamare una volta (sospendibile). */
    suspend fun initialize() {
        settings.seedDefaultIfEmpty()
    }
}
