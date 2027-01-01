package it.studio2.ui.insegnante

import it.studio2.ui.theme.LocalStudioColors

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import it.studio2.audio.LocalWhisper
import it.studio2.audio.Dictation
import it.studio2.audio.GttsTts
import it.studio2.audio.SttPrompt
import it.studio2.audio.TtsPlayer
import it.studio2.audio.VoiceRecorder
import it.studio2.data.StudyRepository
import it.studio2.ui.AppViewModel
import it.studio2.ui.components.CircleActionButton
import it.studio2.ui.components.Pill
import it.studio2.ui.components.SelectionChip
import it.studio2.ui.components.StudioCard
import it.studio2.ui.components.VoiceDraft
import it.studio2.ui.components.VoiceStatus
import it.studio2.ui.components.heatmapColor
import it.studio2.ui.components.scoreColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Tab Insegnante — due modalità (testuale / vocale hands-free).
 * Stato persistito nel ViewModel: al ritorno sulla tab la sessione resta visibile.
 */
@Composable
fun InsegnanteScreen(vm: AppViewModel) {
    val pdfs by vm.pdfs.collectAsStateWithLifecycle()
    val history by vm.teacherHistory.collectAsStateWithLifecycle()
    val turn by vm.teacherTurn.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val allChapters by vm.chapters.collectAsStateWithLifecycle()
    val historySessions by vm.sessions.collectAsStateWithLifecycle()

    val pdfId by vm.teacherPdfId.collectAsStateWithLifecycle()
    val chapterId by vm.teacherChapterId.collectAsStateWithLifecycle()
    val mode by vm.teacherMode.collectAsStateWithLifecycle()
    val voiceActive by vm.teacherVoiceActive.collectAsStateWithLifecycle()

    var answer by remember { mutableStateOf("") }
    var evaluation by remember { mutableStateOf<Chat.Evaluation?>(null) }
    var sttBusy by remember { mutableStateOf(false) }
    var preparingOrSpeaking by remember { mutableStateOf(false) }
    var listenAgain by remember { mutableStateOf(0) }
    var recording by remember { mutableStateOf(false) }
    var draftText by remember { mutableStateOf("") }
    val dictation = remember { Dictation() }
    var headlessActive by remember { mutableStateOf(true) }
    var selectedPage by remember { mutableStateOf<Int?>(null) }
    var micLevel by remember { mutableStateOf(0f) }
    var pendingMicAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val selectedPdf = pdfs.firstOrNull { it.id == pdfId }
    val chapters = allChapters.filter { it.pdfId == selectedPdf?.id }
    val sessions = historySessions.filter { it.session.pdfId == selectedPdf?.id }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val recorder = remember { VoiceRecorder(context) }
    val tts = remember(context) { TtsPlayer(context) }

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun exitVoiceMode() {
        vm.setTeacherVoiceActive(false)
        recording = false
        dictation.cancel()
        sttBusy = false
        recorder.cancel()
        preparingOrSpeaking = false
        tts.onPlaybackError = null
        tts.onCompleted = null
        tts.stop()
        vm.setTeacherMode("testo")
    }

    fun enterVoiceMode() {
        vm.setTeacherMode("voce")
        vm.setTeacherVoiceActive(true)
        headlessActive = true
    }

    // Il permesso viene chiesto PRIMA di avviare una sessione/microfono:
    // senza RECORD_AUDIO AudioRecord lancia IllegalStateException e crasha.
    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val action = pendingMicAction
        pendingMicAction = null
        if (granted) {
            action?.invoke()
        } else {
            vm.showMessage("Microfono non autorizzato: usa la modalità testuale o abilita il permesso dalle impostazioni del telefono.")
            if (mode == "voce") exitVoiceMode()
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, tts) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && vm.teacherVoiceActive.value) exitVoiceMode()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            exitVoiceMode()
            tts.release()
        }
    }

    LaunchedEffect(voiceActive, settings.localSttEnabled, settings.localModel) {
        if (voiceActive && settings.localSttEnabled) LocalWhisper.warmUp(settings.localModel)
    }

    LaunchedEffect(pdfId) {
        if (selectedPdf != null) {
            vm.refreshChapters(selectedPdf.id)
            vm.refreshSessions(selectedPdf.id)
        }
    }

    LaunchedEffect(pdfs) {
        if (pdfId == null && pdfs.isNotEmpty()) {
            vm.setTeacherPdf(pdfs.first().id)
        }
    }

    val scopeChapter = chapters.firstOrNull { it.id == chapterId }
    val first = selectedPage ?: scopeChapter?.fromPage ?: 1
    val last = selectedPage ?: scopeChapter?.toPage ?: selectedPdf?.totalPages ?: 1
    val scopedText = remember(selectedPdf, chapterId, selectedPage, chapters) {
        val pdf = selectedPdf ?: return@remember ""
        when {
            selectedPage != null -> vm.containerRef.pdfs.getTextForRange(pdf, "$selectedPage-$selectedPage")
            chapterId != null -> {
                val ch = chapters.firstOrNull { it.id == chapterId }
                if (ch != null) vm.containerRef.pdfs.getTextForRange(pdf, "${ch.fromPage}-${ch.toPage}", "\u000C") else ""
            }
            else -> vm.containerRef.pdfs.getPages(pdf).joinToString("\u000C")
        }
    }

    val heatmap = remember(selectedPdf, sessions) {
        val pdf = selectedPdf ?: return@remember emptyList<StudyRepository.HeatmapCell>()
        vm.containerRef.study.getHeatmap(pdf.totalPages, sessions.map { it.session })
    }

    fun sendText(text: String) {
        val p = selectedPdf ?: return
        val clean = text.trim()
        if (clean.isBlank()) return
        val question = turn?.next_question ?: ""
        vm.teacherChat(p, question, clean, scopedText, first, last) {
            if (scope.isActive && clean != "Inizio sessione") {
                if (vm.teacherVoiceActive.value) exitVoiceMode()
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
        if (recording || sttBusy) return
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
                    exitVoiceMode()
                } else if (full.isNotBlank()) {
                    draftText = full
                    sendText(full)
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

    fun startListening() {
        if (hasMicPermission()) {
            startListeningRaw()
        } else {
            pendingMicAction = { if (voiceActive) startListeningRaw() }
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun endSession() {
        if (history.isEmpty()) {
            vm.showMessage("La sessione è vuota: rispondi ad almeno una domanda prima di concludere.")
            return
        }
        val pdf = selectedPdf ?: return
        val scopeLabel = when {
            selectedPage != null -> "Pagina $selectedPage"
            chapterId != null -> chapters.firstOrNull { it.id == chapterId }?.let {
                "${it.name} (p. ${it.fromPage}-${it.toPage})"
            } ?: "Capitolo selezionato"
            else -> "Tutto il PDF"
        }
        val evaluationContext = Chat.EvaluationContext(
            pdfId = pdf.id, firstPage = first, lastPage = last,
            materialTitle = pdf.name,
            scopeLabel = scopeLabel,
            referenceText = scopedText,
        )
        exitVoiceMode()
        vm.teacherEvaluate(evaluationContext) { result ->
            evaluation = result
        }
    }

    LaunchedEffect(listenAgain) {
        if (listenAgain > 0 && voiceActive && headlessActive && !busy) startListening()
    }

    LaunchedEffect(turn, history.size, voiceActive) {
        val t = turn ?: return@LaunchedEffect
        if (!voiceActive) return@LaunchedEffect
        fun afterTeacher() {
            preparingOrSpeaking = false
            if (vm.teacherVoiceActive.value && headlessActive && !recording) startListening()
        }
        val text = t.teacherReply()
        if (settings.audioEnabled && text.isNotBlank()) {
            preparingOrSpeaking = true
            try {
                val bytes = GttsTts.synthesize(text)
                tts.onPlaybackError = {
                    vm.showMessage("Lettura audio interrotta. La risposta è nella chat.")
                    afterTeacher()
                }
                tts.onCompleted = ::afterTeacher
                tts.speed = settings.ttsSpeed
                tts.play(bytes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                vm.showMessage("Voce non disponibile: ${e.message?.take(60)}")
                afterTeacher()
            }
        } else afterTeacher()
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(16.dp, 12.dp, 16.dp, 4.dp)) {
            Text("Insegnante", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = LocalStudioColors.current.textHi)
            Text("Docente per la ripetizione. Scegli modalità testuale o vocale.", style = MaterialTheme.typography.bodyMedium, color = LocalStudioColors.current.textMid)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectionChip("Testuale", mode == "testo", { exitVoiceMode() })
                SelectionChip("Vocale", mode == "voce", {
                    if (hasMicPermission()) {
                        enterVoiceMode()
                    } else {
                        pendingMicAction = { enterVoiceMode() }
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                })
            }
        }

        if (history.isEmpty() && turn == null) {
            Column(Modifier.padding(horizontal = 16.dp).verticalScroll(rememberScrollState())) {
                Text("Materiale", fontWeight = FontWeight.Bold, color = LocalStudioColors.current.textHi)
                Spacer(Modifier.height(6.dp))
                if (pdfs.isEmpty()) {
                    Text("Importa prima un PDF dal tab Studio.", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textMid)
                } else {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pdfs.forEach { p ->
                            SelectionChip(p.name.take(30), pdfId == p.id, { vm.setTeacherPdf(p.id); evaluation = null })
                        }
                    }
                }
                if (selectedPdf != null) {
                    Spacer(Modifier.height(16.dp))
                    Text("Capitolo", fontWeight = FontWeight.Bold, color = LocalStudioColors.current.textHi)
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SelectionChip("Tutto il PDF", chapterId == null && selectedPage == null, {
                            vm.setTeacherChapter(null)
                            selectedPage = null
                        })
                        chapters.forEach { ch ->
                            SelectionChip(ch.name, chapterId == ch.id, {
                                vm.setTeacherChapter(ch.id)
                                selectedPage = null
                            })
                        }
                    }
                    if (heatmap.isNotEmpty()) {
                        Spacer(Modifier.height(16.dp))
                        it.studio2.ui.components.CollapsibleSection(
                            selectedPage?.let { "Pagina $it" } ?: "Scegli pagina", initiallyExpanded = false
                        ) {
                        it.studio2.ui.components.PagePicker(heatmap, selectedPage, { p ->
                            selectedPage = if (selectedPage == p) null else p
                            if (selectedPage != null) vm.setTeacherChapter(null)
                        })
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Button(enabled = !busy, onClick = { sendText("Inizio sessione") }, colors = ButtonDefaults.buttonColors(containerColor = LocalStudioColors.current.primary)) {
                        Text(if (busy) "Preparazione…" else "Inizia sessione")
                    }
                }
            }
        }

        if (evaluation != null) {
            StudioCard(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(14.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (evaluation!!.partial) Text("Valutazione parziale")
                        if (evaluation!!.answers > 0) Text("Voto: ${evaluation!!.score}/100", fontWeight = FontWeight.Bold, color = scoreColor(evaluation!!.score))
                        it.studio2.ui.OralDetails(evaluation!!)
                        Text(evaluation!!.summary, style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textMid)
                    }
                    if (evaluation!!.strengths.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = LocalStudioColors.current.success,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                evaluation!!.strengths.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = LocalStudioColors.current.success,
                            )
                        }
                    }
                    if (evaluation!!.weaknesses.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.Top) {
                            Icon(
                                Icons.Filled.Warning,
                                contentDescription = null,
                                tint = LocalStudioColors.current.error,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                evaluation!!.weaknesses.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = LocalStudioColors.current.error,
                            )
                        }
                    }
                }
            }
        }

        if (evaluation != null) {
            Button(onClick = {
                vm.cancelTeacherSession()
                evaluation = null
                answer = ""
            }, modifier = Modifier.padding(16.dp)) { Text("Nuova sessione") }
        }
        if (history.isEmpty() || evaluation != null) return@Column
        if (selectedPdf != null) {
            val chatList = androidx.compose.foundation.lazy.rememberLazyListState()
            LaunchedEffect(history.size) { chatList.scrollToItem(history.lastIndex) }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
                state = chatList,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(history) { msg ->
                    val isUser = msg.role == "user"
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isUser) LocalStudioColors.current.primary.copy(alpha = 0.16f) else LocalStudioColors.current.surfaceHi,
                            modifier = Modifier.widthIn(max = 300.dp),
                        ) {
                            Column(Modifier.padding(10.dp)) {
                                Text(
                                    if (isUser) "Tu" else "Docente",
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (isUser) LocalStudioColors.current.textMid else LocalStudioColors.current.primary,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(msg.content.trim(), color = LocalStudioColors.current.textHi)
                            }
                        }
                    }
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }

        if (selectedPdf != null) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = {
                        exitVoiceMode()
                        vm.cancelTeacherSession()
                        evaluation = null
                        answer = ""
                        vm.showMessage("Sessione annullata")
                    }) {
                        Icon(Icons.Filled.Close, contentDescription = null, tint = LocalStudioColors.current.textMid, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Annulla sessione", color = LocalStudioColors.current.textMid)
                    }
                    OutlinedButton(onClick = { endSession() }, enabled = !busy) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Concludi e valuta")
                    }
                }

                if (mode == "testo") {
                    OutlinedTextField(
                        value = answer,
                        onValueChange = { answer = it },
                        label = { Text("Scrivi la risposta") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { sendText(answer) },
                            enabled = answer.isNotBlank() && !busy,
                            colors = ButtonDefaults.buttonColors(containerColor = LocalStudioColors.current.primary),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (busy) "Pensando…" else "Invia")
                        }
                    }
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        val micColor = if (recording) LocalStudioColors.current.error else LocalStudioColors.current.primary
                        Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircleActionButton(
                                    icon = Icons.Filled.Headset,
                                    contentDescription = if (headlessActive) "Disattiva conversazione automatica" else "Attiva conversazione automatica",
                                    onClick = {
                                        headlessActive = !headlessActive
                                        if (!headlessActive && recording) {
                                            dictation.cancel()
                                            recorder.cancel()
                                            recording = false
                                            draftText = ""
                                        } else if (headlessActive && !recording && !preparingOrSpeaking && turn != null) startListening()
                                    },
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
                                    onClick = {
                                        if (recording) finalizeListeningAndSend() else startListening()
                                    },
                                    containerColor = micColor.copy(alpha = 0.16f),
                                    contentColor = micColor,
                                    size = 76.dp,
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
                                    busy -> "Il docente sta pensando…"
                                    sttBusy -> "Trascrizione…"
                                    preparingOrSpeaking -> "Il docente sta parlando…"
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
                        OutlinedButton(onClick = { exitVoiceMode() }) {
                            Icon(Icons.Filled.Keyboard, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Esci dalla modalità vocale")
                        }
                    }
                }
            }
        }
    }
}
