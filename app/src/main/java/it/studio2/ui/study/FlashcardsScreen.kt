package it.studio2.ui.study

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.studio2.data.db.PdfEntity
import it.studio2.ui.AppViewModel
import it.studio2.ui.components.EmptyState
import it.studio2.ui.components.Pill
import it.studio2.ui.components.StatusBadge
import it.studio2.ui.components.StudioCard
import it.studio2.ui.theme.LocalStudioColors
import kotlinx.coroutines.launch

@Composable
internal fun FlashcardsScreen(
    vm: AppViewModel,
    pdf: PdfEntity,
    onBack: () -> Unit,
) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val cards by vm.flashcards.collectAsStateWithLifecycle()
    val flashcards = cards.filter { it.pdfId == pdf.id }
    val generating by vm.generatingFlashcards.collectAsStateWithLifecycle()
    var idx by remember { mutableStateOf(0) }
    var typedAnswer by remember { mutableStateOf("") }
    var checked by remember { mutableStateOf<Boolean?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(pdf.id) {
        vm.loadFlashcards(pdf.id)
    }

    val card = flashcards.getOrNull(idx)

    fun checkAnswer() {
        if (card == null) return
        val a = it.studio2.util.TextSimilarity.normalizeFlashcardText(typedAnswer)
        val b = it.studio2.util.TextSimilarity.normalizeFlashcardText(card.answer)
        val ratio = if (a.isNotEmpty() && b.isNotEmpty()) it.studio2.util.TextSimilarity.ratio(a, b) else 0f
        val jac = it.studio2.util.TextSimilarity.tokenJaccard(typedAnswer, card.answer)
        val ok = ratio >= 0.6f || jac >= 0.5f || typedAnswer.lowercase().contains(card.answer.take(20).lowercase())
        checked = ok
        scope.launch {
            vm.containerRef.flashcards.saveAttempt(
                card.id, typedAnswer,
                if (ok) 100 else 0, ok,
                if (ok) "Risposta corretta" else "Da ripetere: ${card.answer.take(80)}",
            )
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro", tint = LocalStudioColors.current.textHi) }
            Text("🃏 Flashcard — ${pdf.name}", fontWeight = FontWeight.Bold, color = LocalStudioColors.current.textHi)
        }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Button(
                    shape = MaterialTheme.shapes.small,
                    onClick = { vm.generateFlashcards(pdf) },
                    enabled = !busy && !generating,
                    colors = ButtonDefaults.buttonColors(containerColor = LocalStudioColors.current.primary),
                ) {
                    Text(if (generating) "Generazione…" else "Genera flashcard dai punti deboli")
                }
                if (generating) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = LocalStudioColors.current.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("Generazione in corso…", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textMid)
                    }
                }
            }
            if (card != null) {
                item {
                    StudioCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Pill("${idx + 1} / ${flashcards.size}", bg = LocalStudioColors.current.surfaceHi, fg = LocalStudioColors.current.textMid)
                                Spacer(Modifier.weight(1f))
                                if (flashcards.size > 1) {
                                    LinearProgressIndicator(
                                        progress = { (idx + 1f) / flashcards.size },
                                        color = LocalStudioColors.current.primary,
                                        trackColor = LocalStudioColors.current.surfaceHi,
                                        modifier = Modifier.widthIn(max = 160.dp).height(4.dp),
                                        strokeCap = androidx.compose.ui.graphics.StrokeCap.Round,
                                    )
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            Text(card.question, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = LocalStudioColors.current.textHi)
                            it.studio2.ui.ListenButton(text = card.question, audioEnabled = settings.audioEnabled, ttsSpeed = settings.ttsSpeed)
                            Spacer(Modifier.height(14.dp))

                            if (checked == null) {
                                OutlinedTextField(
                                    value = typedAnswer,
                                    onValueChange = { typedAnswer = it },
                                    label = { Text("Scrivi la tua risposta") },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 110.dp),
                                )
                                Spacer(Modifier.height(8.dp))
                                Button(
                                    shape = MaterialTheme.shapes.small,
                                    onClick = { checkAnswer() },
                                    enabled = typedAnswer.isNotBlank(),
                                    colors = ButtonDefaults.buttonColors(containerColor = LocalStudioColors.current.primary),
                                ) { Text("Controlla risposta") }
                            } else {
                                val ok = checked!!
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    StatusBadge(
                                        text = if (ok) "Corretto" else "Da rivedere",
                                        icon = if (ok) Icons.Filled.CheckCircle else Icons.Filled.Cancel,
                                        color = if (ok) LocalStudioColors.current.success else LocalStudioColors.current.error,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(if (ok) "Buon lavoro!" else "La risposta era:", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textMid)
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(card.answer, style = MaterialTheme.typography.bodyLarge, color = LocalStudioColors.current.textHi)
                                it.studio2.ui.ListenButton(text = card.answer, audioEnabled = settings.audioEnabled, ttsSpeed = settings.ttsSpeed)
                                if (card.excerpt.isNotBlank()) {
                                    Spacer(Modifier.height(8.dp))
                                    Text("Estratto: ${card.excerpt.take(200)}", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textLo)
                                }
                            }
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (checked != null) {
                            Button(
                                shape = MaterialTheme.shapes.small,
                                onClick = {
                                    if (idx < flashcards.size - 1) {
                                        idx++
                                        typedAnswer = ""
                                        checked = null
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = LocalStudioColors.current.primary),
                            ) { Text("Prossima flashcard") }
                        } else {
                            Button(
                                shape = MaterialTheme.shapes.small,
                                onClick = {
                                    if (idx < flashcards.size - 1) {
                                        idx++
                                        typedAnswer = ""
                                        checked = null
                                    }
                                },
                                enabled = idx < flashcards.size - 1,
                                colors = ButtonDefaults.buttonColors(containerColor = LocalStudioColors.current.surfaceHi),
                            ) { Text("Salta") }
                        }
                    }
                }
            } else {
                item {
                    EmptyState(
                        icon = Icons.Filled.Description,
                        title = "Nessuna flashcard",
                        subtitle = "Generane qualcuna dai punti deboli, oppure fai prima una sessione di recall.",
                    )
                }
            }
        }
    }
}
