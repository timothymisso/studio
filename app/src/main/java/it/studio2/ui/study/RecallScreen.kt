package it.studio2.ui.study

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.studio2.ai.SttCorrection
import it.studio2.audio.Dictation
import it.studio2.audio.SttPrompt
import it.studio2.audio.VoiceRecorder
import it.studio2.data.db.PdfEntity
import it.studio2.ui.AppViewModel
import it.studio2.ui.components.CircleActionButton
import it.studio2.ui.components.Pill
import it.studio2.ui.components.SectionHeader
import it.studio2.ui.components.StudioCard
import it.studio2.ui.components.VoiceStatus
import it.studio2.ui.theme.LocalStudioColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun RecallScreen(
    vm: AppViewModel,
    pdf: PdfEntity,
    busy: Boolean,
    onBack: () -> Unit,
    topic: String?,
    initialStart: Int = 1,
    initialEnd: Int = Int.MAX_VALUE,
) {
    val context = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val result by vm.recallResult.collectAsStateWithLifecycle()

    var pageStart by remember { mutableStateOf(initialStart.toString()) }
    var pageEnd by remember { mutableStateOf(if (initialEnd == Int.MAX_VALUE) pdf.totalPages.toString() else initialEnd.toString()) }
    var recallText by remember { mutableStateOf("") }
    var proposal by remember { mutableStateOf<SttCorrection.Proposal?>(null) }
    var checking by remember { mutableStateOf(false) }
    var sttBusy by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }

    val recorder = remember { VoiceRecorder(context) }
    val scope = rememberCoroutineScope()
    var recording by remember { mutableStateOf(false) }
    val dictation = remember { Dictation() }
    var micLevel by remember { mutableStateOf(0f) }
    var elapsed by remember { mutableStateOf(0) }

    // Contatore dei secondi di ascolto, così anche in modalità non-live
    // (anteprima disattivata) l'utente vede che l'app sta registrando.
    LaunchedEffect(recording) {
        elapsed = 0
        while (recording) {
            delay(1000)
            elapsed++
        }
    }

    androidx.compose.runtime.DisposableEffect(recorder) {
        onDispose { dictation.cancel(); recorder.cancel() }
    }

    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    suspend fun compare(text: String, prefix: String = "") {
        focusManager.clearFocus()
        checking = true
        try {
            val reference = vm.containerRef.pdfs.getTextForRange(pdf, "$pageStart-$pageEnd", "\u000C")
            val result = SttCorrection.correct(
                vm.containerRef.ai, text, reference, pageStart.toIntOrNull() ?: 1,
                allowLocalEdits = true,
            )
            val corrected = result.copy(original = "$prefix $text".trim(), revised = ("$prefix " + result.revised).trim())
            proposal = corrected
            recallText = corrected.revised
            submitted = false
        } finally {
            checking = false
        }
    }

    fun finalizeListening() {
        if (!recording) return
        recording = false
        sttBusy = true
        dictation.finish(recorder)
    }

    fun startListening() {
        if (recording || sttBusy) return
        if (!vm.canStartDictation(settings)) return
        proposal = null
        focusManager.clearFocus()
        val before = recallText.trim()
        recorder.silenceThreshold = settings.vadThreshold
        recorder.onLevel = { micLevel = it }
        val pdfContext = vm.containerRef.pdfs.getTextForRange(pdf, "$pageStart-$pageEnd", "\u000C")
        val prompt = SttPrompt.clamp(pdfContext)
        recording = dictation.start(scope, recorder, settings.groqApiKey,
            model = settings.groqSttModel,
            prompt = prompt,
            live = settings.sttLive,
            localModel = settings.localModel.takeIf { settings.localSttEnabled },
            onDraft = { recallText = "$before $it".trim(); submitted = false }, onStop = ::finalizeListening) { full, failureMessage ->
            try {
                if (full.isNotBlank() && failureMessage == null) compare(full, before)
                if (failureMessage != null) vm.showMessage(failureMessage)
                else if (full.isBlank()) vm.showMessage("Nessuna parola riconosciuta. Riprova con la soglia per voce bassa.")
            } finally {
                sttBusy = false
            }
        }
        if (!recording) vm.showMessage("Microfono non disponibile. Controlla il permesso.")
    }

    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startListening()
    }

    fun onMicClick() {
        val ok = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
        if (ok == PackageManager.PERMISSION_GRANTED) {
            if (recording) finalizeListening() else startListening()
        } else {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro", tint = LocalStudioColors.current.textHi) }
            Column {
                Text("Ripeti a memoria", fontWeight = FontWeight.Bold, color = LocalStudioColors.current.textHi)
                Text(pdf.name, style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textMid)
            }
        }

        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        enabled = topic == null && !checking && !recording && !sttBusy, value = pageStart, onValueChange = { pageStart = it; proposal = null; submitted = false },
                        label = { Text("Da pagina") }, modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        enabled = topic == null && !checking && !recording && !sttBusy, value = pageEnd, onValueChange = { pageEnd = it; proposal = null; submitted = false },
                        label = { Text("A pagina") }, modifier = Modifier.weight(1f),
                    )
                }
            }
            if (topic != null) item { Text("Spiega a parole tue · $topic") }
            item {
                OutlinedTextField(
                    readOnly = recording || sttBusy || checking,
                    value = recallText,
                    onValueChange = { recallText = it; submitted = false; proposal = null },
                    label = { Text("Scrivi qui la tua risposta") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp),
                )
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircleActionButton(
                        icon = if (recording) Icons.Filled.Stop else Icons.Filled.Mic,
                        contentDescription = if (recording) "Ferma dettatura" else "Avvia dettatura",
                        onClick = ::onMicClick,
                        containerColor = if (recording) LocalStudioColors.current.error else LocalStudioColors.current.surfaceHi,
                        contentColor = if (recording) Color.White else LocalStudioColors.current.textHi,
                        size = 72.dp,
                        enabled = !sttBusy && !checking && !busy,
                    )
                    Column(Modifier.weight(1f)) {
                        VoiceStatus(
                            text = if (recording) "In ascolto… ${elapsed}s · premi stop per finire" else "Dettatura vocale",
                            recording = recording,
                        )
                        Text(
                            if (settings.localSttEnabled) "Whisper locale · correzione AI online" else "Groq · correzione automatica dei termini",
                            style = MaterialTheme.typography.bodySmall,
                            color = LocalStudioColors.current.textMid,
                        )
                    }
                    Button(
                        onClick = {
                            val pageRange = "$pageStart-$pageEnd"
                            vm.evaluateRecall(pdf, pageRange, recallText, topic?.let { listOf(it) }, null) { submitted = true }
                        },
                        enabled = recallText.isNotBlank() && !busy && !recording && !sttBusy && !checking,
                        colors = ButtonDefaults.buttonColors(containerColor = LocalStudioColors.current.primary),
                        shape = RoundedCornerShape(14.dp),
                    ) { Text(if (busy) "Valutazione…" else "Valuta") }
                }
            }
            if (!recording && !checking && !sttBusy && recallText.isNotBlank()) item {
                val check = proposal
                if (check == null) {
                    TextButton(enabled = !busy, onClick = { scope.launch { compare(recallText) } }) {
                        Text("Invia testo ed estratti all’AI per confronto")
                    }
                } else {
                    Column {
                        Text(check.status)
                        check.edits.forEach { Text(it.from + " → " + it.to) }
                    }
                }
            }
            if (recording) {
                item {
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
            }
            if (sttBusy) {
                item { Text(if (checking) "Correzione AI in corso…" else "Trascrizione in corso…", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textMid) }
            }
            if (busy) {
                item { CircularProgressIndicator(color = LocalStudioColors.current.primary) }
            }
            if (submitted && result != null) {
                item { RecallResultCard(result!!) }
            }
        }
    }
}

@Composable
private fun RecallResultCard(result: it.studio2.ai.Evaluation.RecallResult) {
    val color = when {
        result.score >= 80 -> LocalStudioColors.current.success
        result.score >= 50 -> LocalStudioColors.current.warning
        else -> LocalStudioColors.current.error
    }
    StudioCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill("${result.score}/100", bg = color.copy(alpha = 0.16f), fg = color)
                Spacer(Modifier.width(10.dp))
                Text("Copertura della risposta", style = MaterialTheme.typography.labelMedium, color = LocalStudioColors.current.textMid)
            }
            Spacer(Modifier.height(10.dp))
            Text(result.summary, style = MaterialTheme.typography.bodyLarge, color = LocalStudioColors.current.textHi)
            if (result.correct.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                SectionHeader("Corretti", subtitle = null)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    result.correct.take(6).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.success) }
                }
            }
            result.conflicts.forEach { Text("Discordanza da verificare · $it") }
            if (result.missing.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                SectionHeader("Mancanti", subtitle = null)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    result.missing.take(6).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.error) }
                }
            }
            if (result.inaccurate.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                SectionHeader("Inaccurati", subtitle = null)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    result.inaccurate.take(6).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.warning) }
                }
            }
        }
    }
}
