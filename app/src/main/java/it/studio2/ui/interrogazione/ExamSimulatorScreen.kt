package it.studio2.ui.interrogazione

import it.studio2.ui.theme.LocalStudioColors

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.studio2.ai.Chat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import it.studio2.audio.LocalWhisper
import it.studio2.audio.Dictation
import it.studio2.audio.GttsTts
import it.studio2.audio.SttPrompt
import it.studio2.audio.TtsPlayer
import it.studio2.audio.VoiceRecorder
import it.studio2.data.StudyRepository
import it.studio2.data.db.PdfEntity
import it.studio2.ui.AppViewModel
import it.studio2.ui.components.CircleActionButton
import it.studio2.ui.components.Pill
import it.studio2.ui.components.SelectionChip
import it.studio2.ui.components.StudioCard
import it.studio2.ui.components.VoiceDraft
import it.studio2.ui.components.VoiceStatus
import it.studio2.ui.components.heatmapColor
import it.studio2.ui.components.scoreColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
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

// ═══════════════════════════════════════════════════════════════════════════
// Setup esame
// ═══════════════════════════════════════════════════════════════════════════

@Composable
private fun ExamSetupPanel(
    pdfs: List<PdfEntity>,
    chapters: List<it.studio2.data.db.ChapterEntity>,
    heatmap: List<StudyRepository.HeatmapCell>,
    weakPoints: List<String>,
    selectedPdfId: String?,
    selectedChapterId: String?,
    selectedPage: Int?,
    durationMinutes: Int,
    includeWeakPoints: Boolean,
    onSelectPdf: (String) -> Unit,
    onSelectChapter: (String?) -> Unit,
    onSelectPage: (Int) -> Unit,
    onDuration: (Int) -> Unit,
    onIncludeWeakPoints: (Boolean) -> Unit,
    onStart: (Boolean) -> Unit,
) {
    val selectedPdf = pdfs.firstOrNull { it.id == selectedPdfId }
    var voice by remember { mutableStateOf(false) }
    val selectedChapter = chapters.firstOrNull { it.id == selectedChapterId && it.pdfId == selectedPdf?.id }
    val available = chapters.filter { it.pdfId == selectedPdf?.id }
    var mode by remember(selectedPdfId) { mutableStateOf(when {
        selectedPage != null -> "Pagina"
        selectedChapter != null -> "Capitolo"
        else -> "Tutto il PDF"
    }) }
    val ready = when (mode) {
        "Pagina" -> selectedPage != null
        "Capitolo" -> selectedChapter != null
        else -> selectedPdf != null
    }
    val single = selectedPage != null || selectedChapter?.let { it.fromPage == it.toPage } == true || selectedPdf?.totalPages == 1

    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.weight(1f).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text("Impostazioni esame", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = LocalStudioColors.current.textHi)
                Text("Scegli materiale, ambito e durata. L'esame valuta anche i tuoi punti deboli.", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textMid)
            }

            if (selectedPdf != null) {
                item {
                    ExamSummaryCard(
                        pdfName = selectedPdf.name,
                        scope = when {
                            !ready -> "Scegli " + if (mode == "Pagina") "una pagina" else "un capitolo"
                            selectedPage != null -> "Pagina $selectedPage"
                            selectedChapter != null -> "${selectedChapter.name} (p. ${selectedChapter.fromPage}-${selectedChapter.toPage})"
                            else -> "Tutto il PDF"
                        },
                        durationMinutes = durationMinutes,
                        weakPointsCount = if (includeWeakPoints) weakPoints.size else 0,
                    )
                }
            }

            item {
                Text("PDF", style = MaterialTheme.typography.labelMedium, color = LocalStudioColors.current.textLo)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    pdfs.forEach { p ->
                        SelectionChip(p.name.take(28), p.id == selectedPdfId, { if (p.id != selectedPdfId) onSelectPdf(p.id) })
                    }
                    if (pdfs.isEmpty()) {
                        Text("Importa prima un PDF dal tab Studio.", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.error)
                    }
                }
            }

            if (selectedPdfId != null) {
                item {
                    Text("Su cosa vuoi essere interrogato?", style = MaterialTheme.typography.labelLarge)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Tutto il PDF", "Capitolo", "Pagina").forEach { option ->
                            SelectionChip(option, mode == option, {
                                if (mode != option) {
                                    mode = option
                                    onSelectChapter(null)
                                }
                            })
                        }
                    }
                }
                if (mode == "Capitolo") item {
                    if (available.isEmpty()) Text("Crea un capitolo in Studio per scegliere un intervallo di pagine.")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        available.forEach { ch ->
                            SelectionChip(ch.name + " (" + ch.fromPage + "–" + ch.toPage + ")",
                                ch.id == selectedChapterId, { onSelectChapter(ch.id) })
                        }
                    }
                }
                if (mode == "Pagina") item {
                    it.studio2.ui.components.PagePicker(heatmap, selectedPage, onSelectPage)
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SelectionChip("Testo", !voice, { voice = false })
                        SelectionChip("Voce", voice, { voice = true })
                    }
                    Text(if (single || mode == "Pagina") "Voto su 100 sull’intera pagina, anche se termini prima." else "Voto su 100 sugli argomenti esaminati. I testi lunghi sono campionati.", style = MaterialTheme.typography.bodySmall)
                }
                if (weakPoints.isNotEmpty()) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Includi punti deboli (${weakPoints.size})", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textMid, modifier = Modifier.weight(1f))
                            Switch(checked = includeWeakPoints, onCheckedChange = onIncludeWeakPoints)
                        }
                    }
                }

                item {
                    Text("Durata", style = MaterialTheme.typography.labelMedium, color = LocalStudioColors.current.textLo)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(10, 15, 20, 30).forEach { d ->
                            SelectionChip("$d min", durationMinutes == d, { onDuration(d) })
                        }
                    }
                }

            }
        }

        // CTA fissa in basso (solo quando un PDF è selezionato)
        if (selectedPdfId != null) {
            Column(
                Modifier.fillMaxWidth().background(LocalStudioColors.current.surfaceElevated).border(1.dp, LocalStudioColors.current.line.copy(alpha = 0.6f)).padding(16.dp),
            ) {
                Button(
                    enabled = ready && selectedPdf?.status == "ready",
                    onClick = { onStart(voice) },
                    colors = ButtonDefaults.buttonColors(containerColor = LocalStudioColors.current.primary),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text("Inizia esame", fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

@Composable
private fun ExamSummaryCard(pdfName: String, scope: String, durationMinutes: Int, weakPointsCount: Int) {
    StudioCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill("${durationMinutes} min", bg = LocalStudioColors.current.violet.copy(alpha = 0.16f), fg = LocalStudioColors.current.violet)
                Spacer(Modifier.width(8.dp))
                Text(pdfName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = LocalStudioColors.current.textHi, maxLines = 1)
            }
            Spacer(Modifier.height(8.dp))
            Text(scope, style = MaterialTheme.typography.bodyMedium, color = LocalStudioColors.current.textMid)
            if (weakPointsCount > 0) {
                Spacer(Modifier.height(4.dp))
                Text("${weakPointsCount} punti deboli inclusi", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.warning)
            }
        }
    }
}

@Composable
private fun ExamConversationPanel(
    pdfName: String,
    turnCount: Int,
    remainingSeconds: Int,
    turn: Chat.ChatTurn?,
    busy: Boolean,
    answer: String,
    onAnswer: (String) -> Unit,
    oralMode: Boolean,
    speakerEnabled: Boolean,
    headlessActive: Boolean,
    preparingOrSpeaking: Boolean,
    recording: Boolean,
    sttBusy: Boolean,
    draftText: String,
    micLevel: Float,
    audioEnabled: Boolean,
    ttsSpeed: Float,
    onToggleOral: () -> Unit,
    onReplay: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleHeadless: () -> Unit,
    onStopOral: () -> Unit,
    onMicTap: () -> Unit,
    onSend: () -> Unit,
    onEnd: () -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.School,
                            contentDescription = null,
                            tint = LocalStudioColors.current.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(pdfName, fontWeight = FontWeight.Bold, color = LocalStudioColors.current.textHi, maxLines = 1)
                    }
                    Text("Turno $turnCount", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textMid)
                }
                val timerColor = when {
                    remainingSeconds <= 60 -> LocalStudioColors.current.error
                    remainingSeconds <= 300 -> LocalStudioColors.current.warning
                    else -> LocalStudioColors.current.success
                }
                Surface(shape = RoundedCornerShape(50), color = timerColor.copy(alpha = 0.14f)) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Filled.Timer,
                            contentDescription = "Tempo rimanente",
                            tint = timerColor,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            formatTime(remainingSeconds),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = timerColor,
                        )
                    }
                }
            }
        }

        item {
            HorizontalDivider(color = LocalStudioColors.current.line)
        }

        if (turn != null) {
            item {
                StudioCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        if (turn.feedback.isNotBlank()) Text(turn.feedback, color = LocalStudioColors.current.textMid)
                        Text("Domanda corrente", style = MaterialTheme.typography.labelMedium, color = LocalStudioColors.current.textLo)
                        Spacer(Modifier.height(4.dp))
                        Text(turn!!.next_question, fontWeight = FontWeight.SemiBold, color = LocalStudioColors.current.textHi)
                        Spacer(Modifier.height(8.dp))
                        if (oralMode) {
                            IconButton(onClick = onReplay, enabled = audioEnabled && !preparingOrSpeaking && !recording && !sttBusy && !busy) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Riascolta la domanda")
                            }
                        } else it.studio2.ui.ListenButton(text = turn.next_question, audioEnabled = audioEnabled, ttsSpeed = ttsSpeed)
                    }
                }
            }
        }

        if (busy) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = LocalStudioColors.current.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Il professore sta pensando…", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textMid)
                }
            }
        }

        if (oralMode) {
            item {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    val micColor = if (recording) LocalStudioColors.current.error else LocalStudioColors.current.primary
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircleActionButton(
                                icon = Icons.Filled.Headset,
                                contentDescription = if (headlessActive) "Disattiva conversazione automatica" else "Attiva conversazione automatica",
                                onClick = onToggleHeadless,
                                containerColor = if (headlessActive) LocalStudioColors.current.success.copy(alpha = 0.18f) else LocalStudioColors.current.surfaceHi,
                                contentColor = if (headlessActive) LocalStudioColors.current.success else LocalStudioColors.current.textMid,
                                size = 56.dp,
                                enabled = !busy && !sttBusy && (headlessActive || !recording),
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(if (headlessActive) "Auto ON" else "Auto OFF", style = MaterialTheme.typography.labelSmall, color = if (headlessActive) LocalStudioColors.current.success else LocalStudioColors.current.textLo)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircleActionButton(
                                icon = if (recording) Icons.Filled.Stop else Icons.Filled.Mic,
                                contentDescription = if (recording) "Ferma e invia risposta" else "Registra risposta",
                                onClick = onMicTap,
                                containerColor = micColor.copy(alpha = 0.16f),
                                contentColor = micColor,
                                size = 72.dp,
                                enabled = !sttBusy && !busy && !preparingOrSpeaking,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(if (recording) "Invia ora" else "Microfono", style = MaterialTheme.typography.labelSmall, color = LocalStudioColors.current.textLo)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        VoiceStatus(
                            text = when {
                                busy -> "Il professore sta pensando…"
                                sttBusy -> "Trascrizione…"
                                preparingOrSpeaking -> "Il professore sta parlando…"
                                recording && headlessActive -> "In ascolto · fai una pausa per inviare"
                                recording -> "In ascolto · tocca Invia ora quando hai finito"
                                headlessActive -> "Tocca il microfono per riprendere"
                                else -> "Tocca il microfono per parlare"
                            },
                            recording = recording,
                        )
                    }
                    if (recording) {
                        Spacer(Modifier.height(8.dp))
                        Box(
                            Modifier.fillMaxWidth().height(6.dp).background(LocalStudioColors.current.surfaceHi, RoundedCornerShape(3.dp)),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(micLevel.coerceIn(0f, 1f))
                                    .height(6.dp)
                                    .background(LocalStudioColors.current.success, RoundedCornerShape(3.dp)),
                            )
                        }
                    }
                    if ((recording || sttBusy || busy) && draftText.isNotBlank()) {
                        VoiceDraft(draftText)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onToggleSpeaker, shape = RoundedCornerShape(12.dp)) {
                            Icon(
                                if (speakerEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text("Audio prof", fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = onStopOral, shape = RoundedCornerShape(12.dp)) {
                            Icon(Icons.Filled.Keyboard, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Testo", fontSize = 12.sp)
                        }
                    }
                }
            }
        } else {
            item {
                OutlinedTextField(
                    value = answer,
                    onValueChange = onAnswer,
                    label = { Text("La tua risposta") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                )
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onSend,
                        enabled = answer.isNotBlank() && !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = LocalStudioColors.current.primary),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Invia")
                    }
                    OutlinedButton(onClick = onToggleOral, shape = RoundedCornerShape(12.dp)) {
                        Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Orale", fontSize = 12.sp)
                    }
                }
            }
        }

        item {
            OutlinedButton(
                onClick = onEnd,
                enabled = !busy,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.StopCircle, contentDescription = null, tint = LocalStudioColors.current.error, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Termina esame", color = LocalStudioColors.current.error)
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// Risultato esame
// ═══════════════════════════════════════════════════════════════════════════

@Composable
private fun ExamResultPanel(evaluation: Chat.Evaluation, onNew: () -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Assessment, contentDescription = null, tint = LocalStudioColors.current.primary, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Risultato esame", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = LocalStudioColors.current.textHi)
                }
                Spacer(Modifier.height(16.dp))
                if (evaluation.partial) {
                    Text("Valutazione parziale · " + if (evaluation.answers == 1) "1 risposta" else evaluation.answers.toString() + " risposte", fontWeight = FontWeight.Bold)
                    if (evaluation.answers > 0) Text(if (evaluation.wholePage) "Il voto considera la copertura di tutta la pagina." else "Il punteggio riguarda solo le risposte date.")
                }
                if (evaluation.answers > 0) {
                val color = scoreColor(evaluation.score)
                Box(
                    Modifier.size(116.dp).background(color.copy(alpha = 0.12f), CircleShape).border(3.dp, color.copy(alpha = 0.7f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${evaluation.score}", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = color)
                        Text("/100", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textMid)
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (!evaluation.partial) Text("${gradeOn30(evaluation.score)}/30", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = LocalStudioColors.current.textHi)
                }
            }
        }
        item {
            StudioCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text(evaluation.summary, style = MaterialTheme.typography.bodyMedium, color = LocalStudioColors.current.textMid)
                }
            }
        }
        item { it.studio2.ui.OralDetails(evaluation) }
        if (evaluation.strengths.isNotEmpty()) {
            item {
                StudioCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = LocalStudioColors.current.success, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Punti di forza", fontWeight = FontWeight.Bold, color = LocalStudioColors.current.textHi)
                        }
                        Spacer(Modifier.height(6.dp))
                        evaluation.strengths.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.success) }
                    }
                }
            }
        }
        if (evaluation.weaknesses.isNotEmpty()) {
            item {
                StudioCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Warning, contentDescription = null, tint = LocalStudioColors.current.warning, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Da correggere", fontWeight = FontWeight.Bold, color = LocalStudioColors.current.textHi)
                        }
                        Spacer(Modifier.height(6.dp))
                        evaluation.weaknesses.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.error) }
                    }
                }
            }
        }
        if (evaluation.suggestions.isNotEmpty()) {
            item {
                StudioCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Lightbulb, contentDescription = null, tint = LocalStudioColors.current.warning, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Suggerimenti", fontWeight = FontWeight.Bold, color = LocalStudioColors.current.textHi)
                        }
                        Spacer(Modifier.height(6.dp))
                        evaluation.suggestions.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.warning) }
                    }
                }
            }
        }
        item {
            Button(
                onClick = onNew,
                colors = ButtonDefaults.buttonColors(containerColor = LocalStudioColors.current.primary),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Nuovo esame")
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// Helper
// ═══════════════════════════════════════════════════════════════════════════




private fun gradeOn30(score: Int): Int = Math.round(score / 100f * 30f)

private fun formatTime(s: Int): String = "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
