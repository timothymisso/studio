package it.studio2.data

import androidx.room.withTransaction
import it.studio2.ai.Prompts
import it.studio2.data.db.AppDatabase
import it.studio2.data.db.ProviderEntity
import it.studio2.data.db.SettingEntity
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.util.UUID

/**
 * Settings globali (single-user) + provider AI — porting di save_setting /
 * get_setting / save_provider / select_provider / seed default di database.py.
 */
class SettingsRepository(private val db: AppDatabase) {

    private val settingDao get() = db.settingDao()
    private val providerDao get() = db.providerDao()

    // ── Settings ────────────────────────────────────────────────────────────

    suspend fun get(key: String, default: String = ""): String =
        settingDao.get(key)?.value ?: default

    suspend fun save(key: String, value: String) = settingDao.save(SettingEntity(key, value))

    suspend fun getExamPrompt(): String {
        val stored = get("exam_prompt", "")
        if (stored.isBlank()) return Prompts.DEFAULT_EXAM_PROMPT
        // Come per l'insegnante: il default non resta salvato, così gli
        // aggiornamenti arrivano a chi non ha personalizzato il prompt.
        if (stored == Prompts.DEFAULT_EXAM_PROMPT ||
            sha256Hex(stored) in KNOWN_DEFAULT_EXAM_PROMPT_SHA256
        ) {
            save("exam_prompt", "")
            return Prompts.DEFAULT_EXAM_PROMPT
        }
        return stored
    }

    suspend fun saveExamPrompt(p: String) = save(
        "exam_prompt",
        if (p == Prompts.DEFAULT_EXAM_PROMPT) "" else p,
    )

    suspend fun getTeacherPrompt(): String {
        val stored = get("teacher_prompt", "")
        if (stored.isBlank()) return Prompts.DEFAULT_TEACHER_PROMPT
        // Il prompt predefinito non resta salvato nel DB: così, quando lo
        // aggiorniamo, chi non lo ha personalizzato lo riceve automaticamente.
        if (stored == Prompts.DEFAULT_TEACHER_PROMPT ||
            sha256Hex(stored) in KNOWN_DEFAULT_TEACHER_PROMPT_SHA256
        ) {
            save("teacher_prompt", "")
            return Prompts.DEFAULT_TEACHER_PROMPT
        }
        return stored
    }

    suspend fun saveTeacherPrompt(p: String) = save(
        "teacher_prompt",
        if (p == Prompts.DEFAULT_TEACHER_PROMPT) "" else p,
    )

    suspend fun getGroqApiKey(): String = SecretCipher.decryptOrPlain(get("groq_api_key"))

    suspend fun setGroqApiKey(key: String) = save("groq_api_key", SecretCipher.encrypt(key))

    suspend fun getGroqSttModel(): String = get("groq_stt_model", "auto")

    suspend fun setGroqSttModel(model: String) = save("groq_stt_model", model)

    // Preferisci la scelta Groq già salvata, poi quella locale delle versioni precedenti.
    suspend fun getSttLive(): Boolean {
        val saved = settingDao.get("stt_live") ?: settingDao.get("groq_stt_live")
            ?: settingDao.get("local_stt_live")
        return saved?.value == "true"
    }

    suspend fun setSttLive(v: Boolean) = save("stt_live", v.toString())

    /** Sperimentale: usa Whisper large-v3-turbo in locale (NPU QNN) invece di Groq. */
    suspend fun getLocalSttEnabled(): Boolean = get("local_stt_enabled", "false") == "true"

    suspend fun setLocalSttEnabled(v: Boolean) = save("local_stt_enabled", if (v) "true" else "false")

    suspend fun getAudioEnabled(): Boolean = get("audio_enabled", "true") == "true"

    suspend fun setAudioEnabled(v: Boolean) = save("audio_enabled", if (v) "true" else "false")

    suspend fun getTtsSpeed(): Float = get("tts_speed", "1.2").toFloatOrNull() ?: 1.2f

    suspend fun setTtsSpeed(v: Float) = save("tts_speed", v.toString())

    suspend fun getVadThreshold(): Double = get("vad_threshold", "120").toDoubleOrNull()?.coerceIn(20.0, 2000.0) ?: 120.0

    suspend fun setVadThreshold(v: Double) = save("vad_threshold", v.toString())

    suspend fun getTheme(): String = get("theme", "system")

    suspend fun setTheme(v: String) = save("theme", v)

    // ── Backup cloud / server sync ─────────────────────────────────────────

    suspend fun getSyncServerUrl(): String = get("sync_server_url", "").trim().trimEnd('/')

    suspend fun setSyncServerUrl(url: String) = save("sync_server_url", url.trim().trimEnd('/'))

    suspend fun getSyncToken(): String = SecretCipher.decryptOrPlain(get("sync_token"))

    suspend fun setSyncToken(token: String) {
        val clean = token.trim()
        save("sync_token", if (clean.isBlank()) "" else SecretCipher.encrypt(clean))
    }

    suspend fun getSyncLastAt(): String = get("sync_last_at", "")

    suspend fun setSyncLastAt(at: String) = save("sync_last_at", at)

    suspend fun getDriveTreeUri(): String = get("drive_tree_uri", "")

    suspend fun setDriveTreeUri(uri: String) = save("drive_tree_uri", uri)

    suspend fun getDriveFolderName(): String = get("drive_folder_name", "")

    suspend fun setDriveFolderName(name: String) = save("drive_folder_name", name)

    suspend fun getDriveLastAt(): String = get("drive_last_at", "")

    suspend fun setDriveLastAt(at: String) = save("drive_last_at", at)

    // ── Providers ───────────────────────────────────────────────────────────

    suspend fun seedDefaultIfEmpty() {
        if (providerDao.count() == 0) {
            providerDao.upsert(
                ProviderEntity(
                    id = UUID.randomUUID().toString(),
                    name = "Google Gemini",
                    endpoint = "https://generativelanguage.googleapis.com/v1beta",
                    model = "gemini-2.0-flash",
                    apiKeys = "[]",
                    isActive = 1,
                    isSelected = 1,
                    createdAt = java.time.Instant.now().toString(),
                )
            )
        }
    }

    suspend fun getAll(): List<ProviderEntity> = providerDao.getAll().map { it.decryptKeys() }

    suspend fun getSelected(): ProviderEntity? = providerDao.getSelected()?.decryptKeys()

    suspend fun getById(id: String): ProviderEntity? = providerDao.getById(id)?.decryptKeys()

    suspend fun saveProvider(
        id: String? = null,
        name: String,
        endpoint: String = "",
        model: String = "",
        apiKeys: List<String> = emptyList(),
        isSelected: Boolean = false,
    ): ProviderEntity {
        val rawKeys = Json.encodeToString(apiKeys)
        val entity = ProviderEntity(
            id = id ?: UUID.randomUUID().toString(),
            name = name,
            endpoint = endpoint,
            model = model,
            apiKeys = SecretCipher.encrypt(rawKeys),
            isActive = 1,
            isSelected = if (isSelected) 1 else 0,
            createdAt = providerDao.getById(id ?: "")?.createdAt ?: java.time.Instant.now().toString(),
        )
        db.withTransaction {
            if (isSelected) providerDao.clearSelection()
            providerDao.upsert(entity)
        }
        return entity.decryptKeys()
    }

    suspend fun deleteProvider(id: String) = db.withTransaction {
        val sel = providerDao.getById(id)
        providerDao.deleteById(id)
        if (sel?.isSelected == 1) {
            val rest = providerDao.getAll()
            if (rest.isNotEmpty()) {
                providerDao.select(rest.first().id)
            }
        }
    }

    suspend fun selectProvider(id: String) = db.withTransaction {
        if (providerDao.getById(id) == null) return@withTransaction
        providerDao.clearSelection()
        providerDao.select(id)
    }

    /** Decifra le api_keys di un provider (fallback sul valore in chiaro se non cifrato). */
    private fun ProviderEntity.decryptKeys(): ProviderEntity =
        copy(apiKeys = SecretCipher.decryptOrPlain(apiKeys))

    private fun sha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private companion object {
        // Prompt predefiniti delle versioni precedenti: vengono sostituiti da
        // quelli correnti. I prompt personalizzati restano intatti.
        val KNOWN_DEFAULT_TEACHER_PROMPT_SHA256 = setOf(
            "5d65c0f573c9c1988239364362be1ea56132af98234a143dc6dda2cd405761a8",
            "914fe806aa54f56e1c4e05cbe0a68c0b6dedd21aa6af350494ef9a74bfb0e650",
        )
        val KNOWN_DEFAULT_EXAM_PROMPT_SHA256 = setOf(
            "b9212c2e42b6be754170077060863cb359edc22232ddb55de241a107ea0b5582",
        )
    }
}
