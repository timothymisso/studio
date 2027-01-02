package it.studio2.ui.interrogazione

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.studio2.ai.Chat
import it.studio2.audio.Dictation
import it.studio2.audio.GttsTts
import it.studio2.audio.LocalWhisper
import it.studio2.audio.SttPrompt
import it.studio2.audio.TtsPlayer
import it.studio2.audio.VoiceRecorder
import it.studio2.data.StudyRepository
import it.studio2.ui.AppViewModel
import it.studio2.ui.theme.LocalStudioColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * Exam Simulator — porting dell'Esame Simulato della web app (interrogazione.html).
 * Setup con PDF/capitolo/pagina + durata, conversazione con timer, modalità vocale
 * (STT + TTS), valutazione finale con voto in 30esimi.
 */
@Composable
fun ExamSimulatorScreen(vm: AppViewModel) {
    val pdfs by vm.pdfs.collectAsStateWithLifecycle()
    val allChapters by vm.chapters.collectAsStateWithLifecycle()
    val historySessions by vm.sessions.collectAsStateWithLifecycle()
    val history by vm.examSimHistory.collectAsStateWithLifecycle()
    val turn by vm.examSimTurn.collectAsStateWithLifecycle()
    val busy by vm.examSimBusy.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedPdfId by remember { mutableStateOf<String?>(null) }
    var selectedChapterId by remember { mutableStateOf<String?>(null) }
    var selectedPage by remember { mutableStateOf<Int?>(null) }
    var durationMinutes by remember { mutableIntStateOf(15) }
    var includeWeakPoints by remember { mutableStateOf(true) }

    var started by remember { mutableStateOf(false) }
    var evaluation by remember { mutableStateOf<Chat.Evaluation?>(null) }
    var remainingSeconds by remember { mutableIntStateOf(0) }
    var turnCount by remember { mutableIntStateOf(0) }

    var answer by remember { mutableStateOf("") }
    var oralMode by remember { mutableStateOf(false) }
    var speakerEnabled by remember { mutableStateOf(true) }
    var headlessActive by remember { mutableStateOf(true) }
    var preparingOrSpeaking by remember { mutableStateOf(false) }
    var listenAgain by remember { mutableIntStateOf(0) }
    var recording by remember { mutableStateOf(false) }
    var sttBusy by remember { mutableStateOf(false) }
    var draftText by remember { mutableStateOf("") }
    val dictation = remember { Dictation() }
    var micLevel by remember { mutableStateOf(0f) }
    var pendingMicAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val recorder = remember { VoiceRecorder(context) }
    val tts = remember(context) { TtsPlayer(context) }
    var handledTurn by remember { mutableIntStateOf(-1) }
    var replay by remember { mutableIntStateOf(0) }

    val selectedPdf = pdfs.firstOrNull { it.id == selectedPdfId }
    val chapters = allChapters.filter { it.pdfId == selectedPdf?.id }
    val sessions = historySessions.filter { it.session.pdfId == selectedPdf?.id }

    val heatmap = remember(selectedPdf, sessions) {
        val pdf = selectedPdf ?: return@remember emptyList<StudyRepository.HeatmapCell>()
        vm.containerRef.study.getHeatmap(pdf.totalPages, sessions.map { it.session })
    }

    val scopeChapter = chapters.firstOrNull { it.id == selectedChapterId }
    val first = selectedPage ?: scopeChapter?.fromPage ?: 1
    val last = selectedPage ?: scopeChapter?.toPage ?: selectedPdf?.totalPages ?: 1
    val resolved by vm.resolvedConcepts.collectAsStateWithLifecycle()
    val weakPoints = remember(sessions, first, last, selectedPdf, resolved) {
        val relevant = sessions.map { it.session }.filter {
            (it.pageRange.substringBefore("-").toIntOrNull() ?: 0) >= first &&
                (it.pageRange.substringAfter("-").toIntOrNull() ?: Int.MAX_VALUE) <= last
        }
        vm.containerRef.study.getWeakPoints(relevant).map { it.concept }.filter { it.lowercase() !in resolved }
    }
    val scopedText = remember(selectedPdf, selectedChapterId, selectedPage, chapters) {
        val pdf = selectedPdf ?: return@remember ""
        when {
            selectedPage != null -> vm.containerRef.pdfs.getTextForRange(pdf, "$selectedPage-$selectedPage")
            selectedChapterId != null -> {
                val ch = chapters.firstOrNull { it.id == selectedChapterId }
                if (ch != null) vm.containerRef.pdfs.getTextForRange(pdf, "${ch.fromPage}-${ch.toPage}", "\u000C") else ""
            }
            else -> vm.containerRef.pdfs.getPages(pdf).joinToString("\u000C")
        }
    }

    LaunchedEffect(selectedPdfId) {
        if (selectedPdf != null) {
            vm.refreshResolved(selectedPdf.id)
            vm.refreshChapters(selectedPdf.id)
            vm.refreshSessions(selectedPdf.id)
        }
    }

    LaunchedEffect(pdfs) {
        if (selectedPdfId == null && pdfs.isNotEmpty()) {
            selectedPdfId = pdfs.first().id
        }
    }

    fun stopReading() {
        tts.onCompleted = null
        tts.onPlaybackError = null
        tts.stop()
        preparingOrSpeaking = false
    }

    fun stopOral() {
        oralMode = false
        recording = false
        pendingMicAction = null
        dictation.cancel()
        sttBusy = false
        recorder.cancel()
        stopReading()
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, tts) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && oralMode) stopOral()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            stopOral()
            tts.release()
        }
    }

    LaunchedEffect(oralMode, settings.localSttEnabled, settings.localModel) {
        if (oralMode && settings.localSttEnabled) LocalWhisper.warmUp(settings.localModel)
    }

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun enterOralMode() {
        oralMode = true
        speakerEnabled = true
        // Se la risposta AI è in corso, il turno a schermo è già stato risposto:
        // aspetta il nuovo turno invece di rileggerlo.
        handledTurn = if (busy) history.size else -1
        headlessActive = true
    }

    fun doEndExam() {
        if (evaluation != null || vm.examSimBusy.value) return
        val pdf = selectedPdf ?: return
        stopOral()
        val scopeLabel = when {
            selectedPage != null -> "Pagina $selectedPage"
            selectedChapterId != null -> chapters.firstOrNull { it.id == selectedChapterId }?.let {
                "${it.name} (p. ${it.fromPage}-${it.toPage})"
            } ?: "Capitolo selezionato"
            else -> "Tutto il PDF"
        }
        val evaluationContext = Chat.EvaluationContext(
            pdfId = pdf.id, firstPage = first, lastPage = last,
            materialTitle = pdf.name,
            scopeLabel = scopeLabel,
            referenceText = scopedText,
            weakPoints = if (includeWeakPoints) weakPoints else emptyList(),
            plannedMinutes = durationMinutes,
            elapsedSeconds = (durationMinutes * 60 - remainingSeconds).coerceAtLeast(0),
        )
        vm.examSimEvaluate(evaluationContext) { result ->
            evaluation = result
            stopOral()
        }
    }

    fun startExam(voice: Boolean) {
        val pdf = selectedPdf ?: return
        started = true
        remainingSeconds = durationMinutes * 60
        turnCount = 0
        evaluation = null
        speakerEnabled = true
        vm.resetExamSim()
        val wps = if (includeWeakPoints) weakPoints else emptyList()
        vm.examSimChat(pdf, "", "Inizio esame", wps, scopedText, first, last, voice = voice)
    }

    fun resetAll() {
        stopOral()
        started = false
        evaluation = null
        remainingSeconds = 0
        turnCount = 0
        answer = ""
        selectedPage = null
        selectedChapterId = null
        speakerEnabled = true
        vm.resetExamSim()
    }

    LaunchedEffect(started, turn != null, evaluation != null) {
        if (!started || turn == null || evaluation != null) return@LaunchedEffect
        while (remainingSeconds > 0) {
            delay(1000)
            remainingSeconds--
        }
        while (sttBusy || vm.examSimBusy.value) delay(100)
        if (remainingSeconds == 0 && evaluation == null) doEndExam()
    }

    LaunchedEffect(turn) {
        val t = turn ?: return@LaunchedEffect
        turnCount++
        if (t.conversation_over && evaluation == null) doEndExam()
    }

    fun sendAnswer(text: String) {
        val pdf = selectedPdf ?: return
        val clean = text.trim()
        if (clean.isBlank()) return
        val question = turn?.next_question ?: "Raccontami cosa hai studiato su questo argomento."
        val wps = if (includeWeakPoints) weakPoints else emptyList()
        vm.examSimChat(pdf, question, clean, wps, scopedText, first, last, voice = oralMode) {
            if (scope.isActive) {
                if (oralMode) stopOral()
                answer = clean
            }
        }
        answer = ""
    }

    fun finalizeListeningAndSend() {
        if (!recording) return
        recording = false
        sttBusy = true
        dictation.finish(recorder)
    }

    fun startListeningRaw() {
        if (!oralMode || recording || sttBusy || preparingOrSpeaking || vm.examSimBusy.value || remainingSeconds <= 0 || evaluation != null) return
        if (!vm.canStartDictation(settings)) return
        draftText = ""
        recorder.silenceThreshold = settings.vadThreshold
        recorder.onLevel = { micLevel = it }
        val topic = turn?.next_question.orEmpty()
        val prompt = SttPrompt.clamp("$topic ${scopedText.take(SttPrompt.MAX_PROMPT_CHARS)}")
        recording = dictation.start(scope, recorder, settings.groqApiKey,
            model = settings.groqSttModel,
            prompt = prompt,
            live = settings.sttLive,
            finishOnPause = headlessActive,
            localModel = settings.localModel.takeIf { settings.localSttEnabled },
            onDraft = { draftText = it }, onStop = ::finalizeListeningAndSend) { full, failureMessage ->
            try {
                if (failureMessage != null) {
                    answer = full
                    stopOral()
                } else if (full.isNotBlank()) {
                    draftText = full
                    sendAnswer(full)
                }
                if (failureMessage != null) vm.showMessage(failureMessage)
                else if (full.isBlank()) {
                    vm.showMessage("Non ho capito. Puoi ripetere?")
                    if (headlessActive) listenAgain++
                }
            } finally {
                sttBusy = false
            }
        }
        if (!recording) vm.showMessage("Microfono non disponibile. Controlla il permesso.")
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val action = pendingMicAction
        pendingMicAction = null
        if (granted) {
            action?.invoke()
        } else {
            vm.showMessage("Microfono non autorizzato: usa la modalità testuale o abilita il permesso dalle impostazioni del telefono.")
            if (oralMode) stopOral()
        }
    }

    fun startListening() {
        if (hasMicPermission()) {
            startListeningRaw()
        } else {
            pendingMicAction = { if (oralMode) startListeningRaw() }
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun listenIfAutomatic() {
        if (headlessActive && oralMode && !vm.examSimBusy.value && remainingSeconds > 0) startListening()
    }

    LaunchedEffect(listenAgain) {
        if (listenAgain > 0) listenIfAutomatic()
    }

    LaunchedEffect(turn, history.size, oralMode, busy, speakerEnabled, replay) {
        val t = turn ?: return@LaunchedEffect
        if (!oralMode || busy || t.conversation_over || remainingSeconds <= 0) return@LaunchedEffect
        if (handledTurn == history.size) {
            if (!speakerEnabled && preparingOrSpeaking) {
                stopReading()
                listenIfAutomatic()
            }
            return@LaunchedEffect
        }
        handledTurn = history.size
        val text = listOf(t.feedback, t.next_question).filter { it.isNotBlank() }.joinToString(" ")
        fun afterProfessor() {
            preparingOrSpeaking = false
            listenIfAutomatic()
        }
        if (speakerEnabled && settings.audioEnabled && text.isNotBlank()) {
            preparingOrSpeaking = true
            try {
                val bytes = GttsTts.synthesize(text)
                tts.onPlaybackError = {
                    vm.showMessage("Lettura interrotta. La domanda è sullo schermo.")
                    afterProfessor()
                }
                tts.onCompleted = ::afterProfessor
                tts.speed = settings.ttsSpeed
                tts.play(bytes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                vm.showMessage("Voce non disponibile: ${e.message?.take(60)}")
                afterProfessor()
            }
        } else listenIfAutomatic()
    }

    Column(Modifier.fillMaxSize().background(LocalStudioColors.current.background)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Esame simulato", fontWeight = FontWeight.Bold, color = LocalStudioColors.current.textHi, style = MaterialTheme.typography.titleLarge)
        }

        when {
            evaluation != null -> ExamResultPanel(evaluation!!, onNew = { resetAll() })
            !started -> ExamSetupPanel(
                pdfs = pdfs,
                chapters = chapters,
                heatmap = heatmap,
                weakPoints = weakPoints,
                selectedPdfId = selectedPdfId,
                selectedChapterId = selectedChapterId,
                selectedPage = selectedPage,
                durationMinutes = durationMinutes,
                includeWeakPoints = includeWeakPoints,
                onSelectPdf = { id ->
                    selectedPdfId = id
                    selectedChapterId = null
                    selectedPage = null
                },
                onSelectChapter = { selectedChapterId = it; selectedPage = null },
                onSelectPage = { selectedPage = it; selectedChapterId = null },
                onDuration = { durationMinutes = it },
                onIncludeWeakPoints = { includeWeakPoints = it },
                onStart = { voice -> startExam(voice); if (voice) enterOralMode() },
            )
            else -> {
                // Prima domanda in preparazione: stato di caricamento centrato
                if (turn == null && !busy) {
                    TextButton(onClick = { resetAll() }) { Text("Torna alle impostazioni della prova") }
                } else if (history.isEmpty() && turn == null && busy) {
                    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        CircularProgressIndicator(color = LocalStudioColors.current.primary, modifier = Modifier.size(32.dp), strokeWidth = 3.dp)
                        Spacer(Modifier.height(14.dp))
                        Text("Il professore sta preparando la prima domanda…", style = MaterialTheme.typography.bodyMedium, color = LocalStudioColors.current.textMid)
                    }
                } else {
                    ExamConversationPanel(
                        pdfName = selectedPdf?.name ?: "",
                        turnCount = turnCount,
                        lastAnswer = history.lastOrNull { it.role == "user" }?.content,
                        remainingSeconds = remainingSeconds,
                        turn = turn,
                        busy = busy,
                        answer = answer,
                        onAnswer = { answer = it },
                        oralMode = oralMode,
                        speakerEnabled = speakerEnabled,
                        headlessActive = headlessActive,
                        preparingOrSpeaking = preparingOrSpeaking,
                        recording = recording,
                        sttBusy = sttBusy,
                        draftText = draftText,
                        micLevel = micLevel,
                        audioEnabled = settings.audioEnabled,
                        ttsSpeed = settings.ttsSpeed,
                        onToggleOral = {
                            if (oralMode) {
                                stopOral()
                            } else if (hasMicPermission()) {
                                enterOralMode()
                            } else {
                                pendingMicAction = { enterOralMode() }
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        },
                        onReplay = {
                            handledTurn = -1
                            speakerEnabled = true
                            replay++
                        },
                        onToggleSpeaker = { speakerEnabled = !speakerEnabled },
                        onToggleHeadless = {
                            headlessActive = !headlessActive
                            if (!headlessActive && recording) {
                                dictation.cancel()
                                recorder.cancel()
                                recording = false
                                draftText = ""
                            } else if (!preparingOrSpeaking) listenIfAutomatic()
                        },
                        onStopOral = { stopOral() },
                        onMicTap = {
                            if (oralMode) {
                                if (recording) finalizeListeningAndSend() else startListening()
                            }
                        },
                        onSend = { sendAnswer(answer) },
                        onEnd = { doEndExam() },
                    )
                }
            }
        }
    }
}
