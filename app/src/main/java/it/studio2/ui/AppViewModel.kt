package it.studio2.ui

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import it.studio2.AppContainer
import it.studio2.ai.AiClient
import it.studio2.ai.Chat
import it.studio2.ai.Evaluation
import it.studio2.audio.GroqStt
import it.studio2.audio.WhisperModel
import it.studio2.audio.LocalWhisper
import it.studio2.data.SecretCipher
import it.studio2.data.StudyRepository
import it.studio2.data.db.FlashcardEntity
import it.studio2.data.db.PdfEntity
import it.studio2.data.db.ProviderEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import it.studio2.ai.Passages

/**
 * ViewModel unico per l'app — espone lo stato delle schermate e orchestra
 * i repository. Pragmatico per un'app single-user di queste dimensioni.
 */
class AppViewModel(private val container: AppContainer) : ViewModel() {

    val containerRef: AppContainer get() = container

    fun canStartDictation(settings: SettingsUi): Boolean {
        if (settings.localSttEnabled) {
            if (LocalWhisper.isModelReady(settings.localModel)) return true
            showMessage("Scarica Whisper ${settings.localModel.label} in Impostazioni prima di registrare.")
            return false
        }
        if (settings.groqApiKey.isNotBlank()) return true
        showMessage("Configura la chiave Groq nelle impostazioni.")
        return false
    }

    fun selectWhisperModel(model: WhisperModel) {
        viewModelScope.launch {
            container.settings.save("local_whisper_model", model.name)
            _settings.value = _settings.value.copy(localModel = model)
        }
    }

    fun startWhisperModelDownload(model: WhisperModel) {
        container.whisperModels.getValue(model).download(viewModelScope)
    }

    fun cancelWhisperModelDownload(model: WhisperModel) {
        container.whisperModels.getValue(model).cancelDownload()
    }

    fun deleteWhisperModel(model: WhisperModel) {
        container.whisperModels.getValue(model).delete()
        viewModelScope.launch { LocalWhisper.release(model) }
    }

    // ── PDF ────────────────────────────────────────────────────────────────
    val pdfs: StateFlow<List<PdfEntity>> = container.pdfs.observeAll()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun importPdf(uri: Uri, name: String?) {
        viewModelScope.launch {
            _busy.value = true
            try {
                val entity = container.pdfs.importPdf(uri, name ?: "document.pdf")
                _message.value = "PDF importato: ${entity.name}"
                // Parsing su scope applicativo (non viewModelScope): sopravvive a
                // navigazione/rotazione del ViewModel. Lo stato "processing →
                // ready/error" arriva all'UI tramite il Flow Room di `pdfs`.
                container.appScope.launch { container.pdfs.parsePdf(entity) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "Import fallito: ${e.message}"
            } finally {
                _busy.value = false
            }
        }
    }

    fun deletePdf(pdf: PdfEntity) {
        viewModelScope.launch {
            container.pdfs.delete(pdf.id)
            _message.value = "Eliminato: ${pdf.name}"
        }
    }

    // ── Sessione di studio (selezione PDF) ─────────────────────────────────
    private val _selectedPdf = MutableStateFlow<PdfEntity?>(null)
    val selectedPdf: StateFlow<PdfEntity?> = _selectedPdf.asStateFlow()

    fun selectPdf(pdf: PdfEntity?) { _selectedPdf.value = pdf }

    // ── Capitoli ───────────────────────────────────────────────────────────
    private val _chapters = MutableStateFlow<List<it.studio2.data.db.ChapterEntity>>(emptyList())
    val chapters: StateFlow<List<it.studio2.data.db.ChapterEntity>> = _chapters.asStateFlow()

    fun refreshChapters(pdfId: String) {
        viewModelScope.launch { _chapters.value = container.study.getChapters(pdfId) }
    }

    fun saveChapters(pdf: PdfEntity, chapters: List<Triple<String, Int, Int>>) {
        viewModelScope.launch {
            container.study.saveChapters(pdf, chapters)
            refreshChapters(pdf.id)
            _message.value = "Capitoli salvati (${chapters.size})"
        }
    }

    fun deleteChapter(id: String, pdfId: String) {
        viewModelScope.launch {
            container.study.deleteChapter(id)
            refreshChapters(pdfId)
        }
    }

    // ── Concetti risolti ───────────────────────────────────────────────────
    private val _resolvedConcepts = MutableStateFlow<List<String>>(emptyList())
    val resolvedConcepts: StateFlow<List<String>> = _resolvedConcepts.asStateFlow()

    fun refreshResolved(pdfId: String) {
        viewModelScope.launch {
            _resolvedConcepts.value = container.study.getResolvedConcepts(pdfId)
        }
    }

    fun resolveConcept(pdf: PdfEntity, concept: String) {
        viewModelScope.launch {
            container.study.resolveConcept(pdf, concept)
            refreshResolved(pdf.id)
            _message.value = "Concetto segnato come risolto"
        }
    }

    fun unresolveConcept(pdfId: String, concept: String) {
        viewModelScope.launch {
            container.study.unresolveConcept(pdfId, concept)
            refreshResolved(pdfId)
        }
    }

    // ── Flashcard (generazione che sopravvive alla navigazione) ────────────
    private val _flashcards = MutableStateFlow<List<FlashcardEntity>>(emptyList())
    val flashcards: StateFlow<List<FlashcardEntity>> = _flashcards.asStateFlow()

    private val _generatingFlashcards = MutableStateFlow(false)
    val generatingFlashcards: StateFlow<Boolean> = _generatingFlashcards.asStateFlow()

    fun loadFlashcards(pdfId: String) {
        viewModelScope.launch {
            _flashcards.value = container.flashcards.getForPdf(pdfId)
        }
    }

    fun generateFlashcards(pdf: PdfEntity) {
        if (_generatingFlashcards.value) return
        viewModelScope.launch {
            _generatingFlashcards.value = true
            try {
                // Verifica che il provider AI abbia una chiave prima di generare:
                // senza chiave, l'AI fallirebbe e produrrebbe flashcard generiche.
                val provider = container.settings.getSelected()
                val keys: List<String> = provider?.let { AiClient.parseKeys(it.apiKeys) } ?: emptyList()
                val isOauth = (provider?.endpoint ?: "").lowercase().let {
                    it.contains("openai-oauth") || it.contains(":10531")
                }
                if (keys.isEmpty() && !isOauth) {
                    _message.value = "Nessuna chiave API configurata per '${provider?.name ?: "il provider"}'. Aggiungila in Impostazioni → Provider AI."
                    return@launch
                }

                val sessions = container.study.getSessions(pdf.id)
                val weakPoints = container.study.getWeakPoints(sessions)
                if (weakPoints.isEmpty()) {
                    _message.value = "Nessun punto debole. Fai prima una sessione di recall per scoprire cosa ripassare."
                    return@launch
                }
                // Excerpt scoped al range di pagine di ogni punto debole: evita che
                // domanda e testo di riferimento "non combacino" (soprattutto senza capitoli).
                val pages = container.pdfs.getPages(pdf)
                val excerpts = mutableMapOf<String, String>()
                for (wp in weakPoints) {
                    val scoped = if (!wp.pageRange.isNullOrBlank())
                        container.pdfs.getTextForRange(pdf, wp.pageRange)
                    else
                        pages.joinToString("\n")
                    val ex = container.study.localExcerpts(listOf(wp.concept to wp.type), scoped, "")
                    ex.firstOrNull()?.let { excerpts[it.concept.lowercase()] = it.excerpt }
                }
                val (saved, skipped) = container.flashcards.generateForConcepts(
                    pdf, emptyList(), excerpts, "", weakPoints,
                )
                _flashcards.value = container.flashcards.getForPdf(pdf.id)
                _message.value = when {
                    saved.isNotEmpty() -> "Generate ${saved.size} flashcard${if (skipped > 0) " (${skipped} già esistenti)" else ""}"
                    skipped > 0 -> "Tutti i concetti sono già coperti da flashcard esistenti."
                    else -> "Nessun concetto selezionato."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "Errore generazione: ${e.message}"
            } finally {
                _generatingFlashcards.value = false
            }
        }
    }

    private val _sessions = MutableStateFlow<List<StudyRepository.SessionInfo>>(emptyList())
    val sessions: StateFlow<List<StudyRepository.SessionInfo>> = _sessions.asStateFlow()

    fun refreshSessions(pdfId: String) {
        viewModelScope.launch {
            _sessions.value = container.study.getSessionInfos(pdfId)
        }
    }

    // ── Valutazione recall ─────────────────────────────────────────────────
    private val _recallResult = MutableStateFlow<Evaluation.RecallResult?>(null)
    val recallResult: StateFlow<Evaluation.RecallResult?> = _recallResult.asStateFlow()

    fun evaluateRecall(
        pdf: PdfEntity,
        pageRange: String,
        userRecall: String,
        weakPoints: List<String>?,
        timeSeconds: Int?,
        onDone: () -> Unit = {},
    ) {
        viewModelScope.launch {
            _busy.value = true
            try {
                val first = pageRange.substringBefore("-").toIntOrNull()
                val last = pageRange.substringAfter("-").toIntOrNull()
                require(first != null && last != null && first in 1..pdf.totalPages && last in first..pdf.totalPages) { "Intervallo di pagine non valido" }
                val reference = if (weakPoints.isNullOrEmpty()) container.pdfs.getTextForRange(pdf, pageRange)
                    else source(container.pdfs.getTextForRange(pdf, pageRange, "\u000C"), weakPoints.joinToString(), first)
                if (reference.isBlank()) {
                    _message.value = "Testo di riferimento non disponibile per $pageRange"
                    return@launch
                }
                if (reference.length > 30000) {
                    _message.value = "Per una valutazione precisa seleziona un intervallo più breve (massimo 30.000 caratteri)."
                    return@launch
                }
                val result = Evaluation.evaluateRecall(
                    container.ai,
                    reference,
                    userRecall,
                    weakPoints,
                    timeSeconds,
                )
                _recallResult.value = result
                if (result.conflicts.isNotEmpty()) {
                    onDone()
                    return@launch
                }
                if (weakPoints?.size == 1) {
                    if (result.conflicts.isEmpty()) {
                        val target = weakPoints.single()
                        container.reviews.update(pdf.id, first, last, when {
                            result.inaccurate.isNotEmpty() -> Chat.Evaluation(weaknesses = listOf(target))
                            result.missing.isNotEmpty() || result.correct.isEmpty() -> Chat.Evaluation(incomplete = listOf(target))
                            else -> Chat.Evaluation(strengths = listOf(target))
                        })
                    }
                    onDone()
                    return@launch
                }
                container.reviews.update(pdf.id, first, last,
                    Chat.Evaluation(strengths = result.correct, weaknesses = result.inaccurate,
                        incomplete = result.missing, conflicts = result.conflicts))
                // Salva sessione + studied range
                container.study.saveSession(
                    pdf = pdf,
                    pageRange = pageRange,
                    score = result.score,
                    summary = result.summary,
                    correct = result.correct,
                    missing = result.missing,
                    inaccurate = result.inaccurate,
                    suggestions = result.suggestions,
                    weakPointDetails = null,
                )
                refreshSessions(pdf.id)
                onDone()
            } catch (e: AiClient.AiException) {
                _message.value = e.message
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "Errore: ${e.message}"
            } finally {
                _busy.value = false
            }
        }
    }

    // ── Insegnante ─────────────────────────────────────────────────────────
    private val _teacherTurn = MutableStateFlow<Chat.ChatTurn?>(null)
    val teacherTurn: StateFlow<Chat.ChatTurn?> = _teacherTurn.asStateFlow()

    private val _teacherHistory = MutableStateFlow<List<Chat.Message>>(emptyList())
    val teacherHistory: StateFlow<List<Chat.Message>> = _teacherHistory.asStateFlow()

    // Stato UI di Insegnante persistente (sopravvive al cambio tab)
    private val _teacherPdfId = MutableStateFlow<String?>(null)
    val teacherPdfId: StateFlow<String?> = _teacherPdfId.asStateFlow()

    private val _teacherChapterId = MutableStateFlow<String?>(null)
    val teacherChapterId: StateFlow<String?> = _teacherChapterId.asStateFlow()

    private val _teacherMode = MutableStateFlow("testo")
    val teacherMode: StateFlow<String> = _teacherMode.asStateFlow()

    private val _teacherVoiceActive = MutableStateFlow(false)
    val teacherVoiceActive: StateFlow<Boolean> = _teacherVoiceActive.asStateFlow()

    fun setTeacherPdf(id: String?) {
        _teacherPdfId.value = id
        _teacherChapterId.value = null
    }

    fun setTeacherChapter(id: String?) { _teacherChapterId.value = id }

    fun setTeacherMode(mode: String) { _teacherMode.value = mode }

    fun setTeacherVoiceActive(v: Boolean) {
        _teacherVoiceActive.value = v
    }

    fun cancelTeacherSession() {
        resetTeacher()
        _teacherVoiceActive.value = false
    }

    private val examSources = mutableListOf<String>()
    private val teacherSources = mutableListOf<String>()

    private suspend fun source(text: String, query: String, first: Int): String =
        withContext(Dispatchers.Default) {
            Passages.select(text, query, first, kotlin.random.Random.nextInt(100000))
        }

    private fun evidence(sources: List<String>): String =
        sources.flatMap { it.split(Regex("\\n(?=\\[p\\. [0-9]+])")) }.distinct().joinToString("\n")

    private var teacherChatJob: Job? = null

    fun teacherChat(pdf: PdfEntity, question: String, userAnswer: String, pdfText: String, first: Int, last: Int,
                    onFailure: () -> Unit = {}) {
        if (teacherChatJob?.isActive == true) return
        teacherChatJob = viewModelScope.launch {
            _busy.value = true
            try {
                val prompt = container.settings.getTeacherPrompt()
                val due = container.reviews.read(pdf.id).filter {
                    it.first >= first && it.last <= last && it.due <= java.time.LocalDate.now().toEpochDay()
                }.take(6).joinToString(", ") { it.topic }.take(900)
                val opening = userAnswer == "Inizio sessione"
                // All'apertura di un PDF intero "Inizio sessione" non è una query
                // utile: si parte dall'inizio del materiale (o dai concetti da
                // ripassare), non da pagine estratte a caso.
                val query = if (opening) due.ifBlank { pdfText.take(1500) }
                else "$question $userAnswer $due"
                val contextText = source(pdfText, query, first)
                require(contextText.isNotBlank()) { "Testo assente nella selezione" }
                val turn = Chat.teacherChat(
                    container.ai, prompt, question, userAnswer,
                    _teacherHistory.value, pdf.name + "\nConcetti da riprovare se presenti negli estratti: $due", contextText,
                    voice = _teacherVoiceActive.value,
                )
                if (!opening) _teacherHistory.value += Chat.Message("user", userAnswer)
                teacherSources.add(contextText)
                _teacherTurn.value = turn
                _teacherHistory.value = _teacherHistory.value + Chat.Message(
                    "assistant", turn.teacherReply(),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onFailure()
                _message.value = e.message ?: "Errore"
            } finally {
                _busy.value = false
            }
        }
    }

    fun teacherEvaluate(context: Chat.EvaluationContext, onDone: (Chat.Evaluation) -> Unit) {
        viewModelScope.launch {
            _busy.value = true
            try {
                val result = Chat.teacherEvaluate(container.ai, _teacherHistory.value,
                    context.copy(referenceText = evidence(teacherSources)))
                if (result.answers > 0) container.reviews.update(context.pdfId, context.firstPage, context.lastPage, result)
                onDone(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = e.message
            } finally {
                _busy.value = false
            }
        }
    }

    // ── Settings ───────────────────────────────────────────────────────────
    private val _providers = MutableStateFlow<List<ProviderEntity>>(emptyList())
    val providers: StateFlow<List<ProviderEntity>> = _providers.asStateFlow()

    private val _settings = MutableStateFlow<SettingsUi>(SettingsUi())
    val settings: StateFlow<SettingsUi> = _settings.asStateFlow()

    fun refreshSettings() {
        viewModelScope.launch {
            _providers.value = container.settings.getAll()
            val savedModel = container.settings.get("local_whisper_model")
            _settings.value = SettingsUi(
                groqApiKey = container.settings.getGroqApiKey(),
                groqSttModel = container.settings.getGroqSttModel(),
                sttLive = container.settings.getSttLive(),
                localSttEnabled = container.settings.getLocalSttEnabled(),
                localModel = WhisperModel.entries.find { it.name == savedModel } ?: WhisperModel.recommended,
                audioEnabled = container.settings.getAudioEnabled(),
                ttsSpeed = container.settings.getTtsSpeed(),
                examPrompt = container.settings.getExamPrompt(),
                teacherPrompt = container.settings.getTeacherPrompt(),
                vadThreshold = container.settings.getVadThreshold(),
                theme = container.settings.getTheme(),
                syncServerUrl = container.settings.getSyncServerUrl(),
                syncToken = container.settings.getSyncToken(),
                syncLastAt = container.settings.getSyncLastAt(),
                driveFolderUri = container.settings.getDriveTreeUri(),
                driveFolderName = container.settings.getDriveFolderName(),
                driveLastAt = container.settings.getDriveLastAt(),
            )
        }
    }

    fun saveGroqKey(key: String) {
        viewModelScope.launch {
            try {
                container.settings.setGroqApiKey(key)
            } catch (e: SecretCipher.EncryptionException) {
                _message.value = e.message
                return@launch
            }
            refreshSettings()
            _message.value = "Chiave Groq salvata"
        }
    }

    fun saveGroqSttModel(model: String) {
        viewModelScope.launch {
            val value = when (model) {
                GroqStt.MODEL_TURBO, GroqStt.MODEL_LARGE_V3 -> model
                else -> GroqStt.MODEL_AUTO
            }
            container.settings.setGroqSttModel(value)
            refreshSettings()
            _message.value = "Modello Groq salvato"
        }
    }

    fun saveSttLive(v: Boolean) {
        viewModelScope.launch {
            container.settings.setSttLive(v)
            refreshSettings()
        }
    }

    fun saveLocalSttEnabled(v: Boolean) {
        viewModelScope.launch {
            container.settings.setLocalSttEnabled(v)
            refreshSettings()
            _message.value = when {
                !v -> "Trascrizione locale disattivata"
                LocalWhisper.isModelReady(_settings.value.localModel) -> "Trascrizione locale attivata (sperimentale)"
                else -> "Trascrizione locale attivata: scarica il modello qui sotto"
            }
        }
    }

    fun saveAudioEnabled(v: Boolean) {
        viewModelScope.launch {
            container.settings.setAudioEnabled(v)
            refreshSettings()
        }
    }

    fun saveTtsSpeed(v: Float) {
        viewModelScope.launch {
            container.settings.setTtsSpeed(v)
            refreshSettings()
        }
    }

    fun saveVadThreshold(v: Double) {
        viewModelScope.launch {
            container.settings.setVadThreshold(v)
            refreshSettings()
        }
    }

    fun saveTheme(v: String) {
        viewModelScope.launch {
            container.settings.setTheme(v)
            refreshSettings()
        }
    }

    fun saveExamPrompt(p: String) {
        viewModelScope.launch {
            container.settings.saveExamPrompt(p)
            refreshSettings()
            _message.value = "Prompt esame salvato"
        }
    }

    fun saveTeacherPrompt(p: String) {
        viewModelScope.launch {
            container.settings.saveTeacherPrompt(p)
            refreshSettings()
            _message.value = "Prompt insegnante salvato"
        }
    }

    fun saveProvider(id: String?, name: String, endpoint: String, model: String, keys: List<String>, select: Boolean) {
        viewModelScope.launch {
            try {
                container.settings.saveProvider(id, name, endpoint, model, keys, select)
            } catch (e: SecretCipher.EncryptionException) {
                _message.value = e.message
                return@launch
            }
            refreshSettings()
            _message.value = "Provider salvato"
        }
    }

    fun deleteProvider(id: String) {
        viewModelScope.launch {
            container.settings.deleteProvider(id)
            refreshSettings()
        }
    }

    fun selectProvider(id: String) {
        viewModelScope.launch {
            container.settings.selectProvider(id)
            refreshSettings()
        }
    }

    fun consumeMessage() { _message.value = null }

    fun showMessage(msg: String) { _message.value = msg }

    // ── Exam Simulator (Interrogazione) ────────────────────────────────────
    // Stato separato dall'Esame orale di Studio: il simulatore dell'Interrogazione
    // supporta capitolo/pagina scoped, timer e modalità vocale, come la web app.

    private val _examSimHistory = MutableStateFlow<List<Chat.Message>>(emptyList())
    val examSimHistory: StateFlow<List<Chat.Message>> = _examSimHistory.asStateFlow()

    private val _examSimTurn = MutableStateFlow<Chat.ChatTurn?>(null)
    val examSimTurn: StateFlow<Chat.ChatTurn?> = _examSimTurn.asStateFlow()

    private val _examSimBusy = MutableStateFlow(false)
    val examSimBusy: StateFlow<Boolean> = _examSimBusy.asStateFlow()

    fun examSimChat(pdf: PdfEntity, question: String, userAnswer: String, weakPoints: List<String>, pdfText: String, first: Int, last: Int,
                    voice: Boolean = false, onFailure: () -> Unit = {}) {
        if (_examSimBusy.value) return
        viewModelScope.launch {
            _examSimBusy.value = true
            try {
                val opening = _examSimHistory.value.isEmpty() && userAnswer == "Inizio esame"
                val whole = first == last && pdfText.length <= 120000
                val excerpt = if (whole) pdfText else source(pdfText, "$question $userAnswer " + weakPoints.take(3).joinToString(), first)
                require(excerpt.isNotBlank()) { "Testo assente nella selezione" }
                val prompt = container.settings.getExamPrompt()
                val turn = Chat.examChat(
                    container.ai, prompt, question, userAnswer,
                    _examSimHistory.value, pdf.name, excerpt, weakPoints.take(10), wholePage = whole, voice = voice,
                )
                examSources.add(excerpt)
                if (!opening) _examSimHistory.value += Chat.Message("user", userAnswer)
                _examSimTurn.value = if (opening) turn.copy(feedback = "") else turn
                _examSimHistory.value = _examSimHistory.value + Chat.Message(
                    "assistant", "${turn.feedback}\n\n${turn.next_question}",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onFailure()
                _message.value = e.message ?: "Errore"
            } finally {
                _examSimBusy.value = false
            }
        }
    }

    fun examSimEvaluate(context: Chat.EvaluationContext, onDone: (Chat.Evaluation) -> Unit) {
        viewModelScope.launch {
            _examSimBusy.value = true
            try {
                val result = Chat.examEvaluate(container.ai, _examSimHistory.value,
                    context.copy(referenceText = if (context.firstPage == context.lastPage && context.referenceText.length <= 120000) context.referenceText else evidence(examSources), wholePage = context.firstPage == context.lastPage && context.referenceText.length <= 120000))
                if (result.answers > 0) container.reviews.update(context.pdfId, context.firstPage, context.lastPage, result)
                onDone(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = e.message
            } finally {
                _examSimBusy.value = false
            }
        }
    }

    fun resetExamSim() {
        examSources.clear()
        _examSimHistory.value = emptyList()
        _examSimTurn.value = null
    }

    fun resetTeacher() {
        teacherChatJob?.cancel()
        teacherSources.clear()
        _teacherHistory.value = emptyList()
        _teacherTurn.value = null
    }

    // ── Backup / ripristino ────────────────────────────────────────────────
    fun exportBackup(uri: Uri, resolver: ContentResolver) {
        viewModelScope.launch {
            _busy.value = true
            try {
                withContext(Dispatchers.IO) {
                    val output = resolver.openOutputStream(uri, "wt") ?: error("Destinazione non disponibile")
                    output.use { container.backup.export(it) }
                }
                _message.value = "Backup esportato"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "Export fallito: ${e.message}"
            } finally {
                _busy.value = false
            }
        }
    }

    fun importBackup(uri: Uri, resolver: ContentResolver) {
        viewModelScope.launch {
            _busy.value = true
            try {
                withContext(Dispatchers.IO) {
                    val input = resolver.openInputStream(uri) ?: error("Impossibile leggere il file")
                    input.use { container.backup.import(it) }
                }
                afterBackupRestored()
                _message.value = "Backup importato"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "Import fallito: ${e.message}"
            } finally {
                _busy.value = false
            }
        }
    }

    // ── Backup cloud / sincronizzazione server ────────────────────────────

    fun selectDriveFolder(uri: Uri) {
        viewModelScope.launch {
            try {
                container.cloud.setDriveFolder(uri)
                refreshSettings()
                _message.value = "Cartella Google Drive selezionata"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "Cartella non selezionata: ${e.message}"
            }
        }
    }

    fun backupToDrive() {
        viewModelScope.launch {
            _busy.value = true
            try {
                val name = container.cloud.uploadToDrive()
                refreshSettings()
                _message.value = "Backup caricato su Google Drive: $name"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "Backup Drive fallito: ${e.message}"
            } finally {
                _busy.value = false
            }
        }
    }

    fun restoreFromDrive() {
        viewModelScope.launch {
            _busy.value = true
            try {
                val name = container.cloud.downloadFromDrive()
                afterBackupRestored()
                _message.value = "Ripristinato da Google Drive: $name"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "Ripristino Drive fallito: ${e.message}"
            } finally {
                _busy.value = false
            }
        }
    }

    fun saveSyncSettings(url: String, token: String) {
        viewModelScope.launch {
            try {
                container.settings.setSyncServerUrl(url)
                container.settings.setSyncToken(token)
                refreshSettings()
                _message.value = "Impostazioni server salvate"
            } catch (e: SecretCipher.EncryptionException) {
                _message.value = e.message
            }
        }
    }

    fun uploadToServer(url: String, token: String) {
        viewModelScope.launch {
            _busy.value = true
            try {
                container.settings.setSyncServerUrl(url)
                container.settings.setSyncToken(token)
                container.cloud.uploadToServer()
                refreshSettings()
                _message.value = "Backup inviato al server"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "Invio al server fallito: ${e.message}"
            } finally {
                _busy.value = false
            }
        }
    }

    fun downloadFromServer(url: String, token: String) {
        viewModelScope.launch {
            _busy.value = true
            try {
                container.settings.setSyncServerUrl(url)
                container.settings.setSyncToken(token)
                container.cloud.downloadFromServer()
                afterBackupRestored()
                _message.value = "Backup scaricato dal server"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = "Download dal server fallito: ${e.message}"
            } finally {
                _busy.value = false
            }
        }
    }

    private fun afterBackupRestored() {
        container.pdfs.invalidateAll()
        _selectedPdf.value = null
        _sessions.value = emptyList()
        _chapters.value = emptyList()
        _resolvedConcepts.value = emptyList()
        _flashcards.value = emptyList()
        _recallResult.value = null
        resetTeacher()
        setTeacherPdf(null)
        resetExamSim()
        container.appScope.launch {
            container.pdfs.getAll().filter { it.status == "processing" }.forEach { container.pdfs.parsePdf(it) }
        }
        refreshSettings()
    }

    // Carica settings + provider all'avvio (altrimenti lo STT non trova la chiave
    // Groq salvata finché non si apre il tab Settings).
    // IMPORTANTE: l'init deve stare in FONDO, dopo tutte le dichiarazioni dei
    // MutableStateFlow, altrimenti refreshSettings() esegue con campi null.
    init {
        refreshSettings()
    }
}

data class SettingsUi(
    val groqApiKey: String = "",
    val groqSttModel: String = GroqStt.MODEL_AUTO,
    val sttLive: Boolean = false,
    val localSttEnabled: Boolean = false,
    val localModel: WhisperModel = WhisperModel.recommended,
    val audioEnabled: Boolean = true,
    val ttsSpeed: Float = 1.2f,
    val examPrompt: String = "",
    val teacherPrompt: String = "",
    val vadThreshold: Double = 120.0,
    val theme: String = "system",
    val syncServerUrl: String = "",
    val syncToken: String = "",
    val syncLastAt: String = "",
    val driveFolderUri: String = "",
    val driveFolderName: String = "",
    val driveLastAt: String = "",
)
