package it.studio2.ui.interrogazione

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.studio2.data.StudyRepository
import it.studio2.data.db.PdfEntity
import it.studio2.ui.components.Pill
import it.studio2.ui.components.ChoiceRow
import it.studio2.ui.components.SelectionChip
import it.studio2.ui.components.StudioCard
import it.studio2.ui.theme.LocalStudioColors

@Composable
internal fun ExamSetupPanel(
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
                        SelectionChip(p.name, p.id == selectedPdfId, { if (p.id != selectedPdfId) onSelectPdf(p.id) })
                    }
                    if (pdfs.isEmpty()) {
                        Text("Importa prima un PDF dal tab Studio.", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.error)
                    }
                }
            }

            if (selectedPdfId != null) {
                item {
                    Text("Su cosa vuoi essere interrogato?", style = MaterialTheme.typography.labelLarge)
                    ChoiceRow {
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
                    ChoiceRow {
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
                    ChoiceRow {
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
