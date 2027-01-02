package it.studio2.ui.study

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Style
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.studio2.data.StudyRepository
import it.studio2.data.db.PdfEntity
import it.studio2.ui.AppViewModel
import it.studio2.ui.components.ActionTile
import it.studio2.ui.components.CollapsibleSection
import it.studio2.ui.components.Pill
import it.studio2.ui.components.StatCard
import it.studio2.ui.components.StudioCard
import it.studio2.ui.theme.LocalStudioColors

@Composable
internal fun GuideScreen(vm: AppViewModel, pdf: PdfEntity) {
    val history by vm.sessions.collectAsStateWithLifecycle()
    val sessions = history.filter { it.session.pdfId == pdf.id }
    val busy by vm.busy.collectAsStateWithLifecycle()
    var showRecall by remember { mutableStateOf(false) }
    var showFlashcards by remember { mutableStateOf(false) }
    var recallRange by remember { mutableStateOf(1 to 1) }
    var topic by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(pdf.id) {
        vm.refreshSessions(pdf.id)
        vm.refreshChapters(pdf.id)
        vm.refreshResolved(pdf.id)
    }

    // Tasto/gesto indietro di sistema: gestisce lo stack interno
    // (Guida → Recall/Flashcard → elenco PDF) come fanno le frecce in UI.
    BackHandler {
        when {
            showRecall -> showRecall = false
            showFlashcards -> showFlashcards = false
            else -> vm.selectPdf(null)
        }
    }

    when {
        showRecall -> RecallScreen(
            vm, pdf, busy, onBack = { showRecall = false },
            topic = topic, initialStart = recallRange.first, initialEnd = recallRange.second,
        )
        showFlashcards -> FlashcardsScreen(vm, pdf, onBack = { showFlashcards = false })
        else -> GuideContent(
            vm, pdf, sessions, busy,
            onReview = { topic = it.topic; recallRange = it.first to it.last; showRecall = true },
            onRecall = { topic = null; recallRange = 1 to 1; showRecall = true },
            onRecallRange = { s, e -> topic = null; recallRange = s to e; showRecall = true },
            onFlashcards = { showFlashcards = true },
            onBack = { vm.selectPdf(null) },
        )
    }
}

@Composable
private fun GuideContent(
    vm: AppViewModel,
    pdf: PdfEntity,
    sessions: List<StudyRepository.SessionInfo>,
    busy: Boolean,
    onRecall: () -> Unit,
    onReview: (it.studio2.data.Review) -> Unit,
    onRecallRange: (Int, Int) -> Unit,
    onFlashcards: () -> Unit,
    onBack: () -> Unit,
) {
    val weakPoints = remember(sessions) {
        vm.containerRef.study.getWeakPoints(sessions.map { it.session })
    }
    val heatmap = remember(sessions) {
        vm.containerRef.study.getHeatmap(pdf.totalPages, sessions.map { it.session })
    }
    val allChapters by vm.chapters.collectAsStateWithLifecycle()
    val chapters = allChapters.filter { it.pdfId == pdf.id }
    val resolved by vm.resolvedConcepts.collectAsStateWithLifecycle()
    val activeWeakPoints = remember(weakPoints, resolved) {
        weakPoints.filter { it.concept.lowercase() !in resolved }
    }

    val chapterForm = remember { ChapterFormState() }
    val weakPointState = remember { WeakPointState() }

    var reviews by remember(pdf.id) { mutableStateOf(emptyList<it.studio2.data.Review>()) }
    LaunchedEffect(pdf.id) { reviews = vm.containerRef.reviews.read(pdf.id) }
    val today = java.time.LocalDate.now().toEpochDay()
    val avgScore = sessions.map { it.session.score }.let { if (it.isEmpty()) 0 else it.sum() / it.size }
    val accent = pdfAccent(pdf.name)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        // Header con gradiente derivato dal nome del PDF
        item {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.18f), Color.Transparent)), RoundedCornerShape(20.dp))
                    .padding(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro", tint = LocalStudioColors.current.textHi)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(pdf.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = LocalStudioColors.current.textHi, maxLines = 2)
                        Spacer(Modifier.height(4.dp))
                        Pill("${pdf.totalPages} pagine", bg = accent.copy(alpha = 0.16f), fg = accent)
                    }
                }
            }
        }

        // Statistiche
        item {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard(sessions.size.toString(), "Sessioni", LocalStudioColors.current.primary, Modifier.weight(1f))
                StatCard(avgScore.toString(), "Media /100", LocalStudioColors.current.success, Modifier.weight(1f))
                StatCard(activeWeakPoints.size.toString(), "Punti deboli", LocalStudioColors.current.warning, Modifier.weight(1f))
            }
        }

        // Azioni principali
        item {
            Row(
                Modifier.padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ActionTile(
                    icon = Icons.Filled.Mic,
                    title = "Scrivi o parla",
                    subtitle = "Ripeti a memoria",
                    onClick = onRecall,
                    color = LocalStudioColors.current.primary,
                    modifier = Modifier.weight(1f),
                )
                ActionTile(
                    icon = Icons.Filled.Style,
                    title = "Flashcard",
                    subtitle = "Ripasso attivo",
                    onClick = onFlashcards,
                    color = LocalStudioColors.current.cyan,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (reviews.isNotEmpty()) item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                CollapsibleSection("Ripassi", initiallyExpanded = false, subtitle = reviews.count { it.due <= today }.toString() + " da rivedere") {
                    Column {
                        reviews.take(12).forEach { review ->
                            TextButton(onClick = { onReview(review) }) {
                                Text(review.topic + " · " + review.state + " · " +
                                    if (review.due <= today) "Riprova" else java.time.LocalDate.ofEpochDay(review.due).toString())
                            }
                        }
                    }
                }
            }
        }
        // Heatmap
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                CollapsibleSection("Pagine", initiallyExpanded = true, subtitle = "Scegli da dove iniziare") {
                    it.studio2.ui.components.PagePicker(heatmap, null) { page -> onRecallRange(page, page) }
                }
            }
        }

        if (activeWeakPoints.isNotEmpty() || resolved.isNotEmpty()) item {
            WeakPointsSection(
                weakPointState, chapters, activeWeakPoints, resolved.size, weakPoints.isEmpty(),
                onResolve = { concept -> vm.resolveConcept(pdf, concept) },
            )
        }

        item {
            ChaptersSection(
                chapterForm, chapters, onRecallRange,
                onDelete = { id -> vm.deleteChapter(id, pdf.id) },
                onSave = { updated -> vm.saveChapters(pdf, updated) },
            )
        }

        // Sessioni
        if (sessions.isNotEmpty()) item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                CollapsibleSection("Sessioni", initiallyExpanded = false, subtitle = "${sessions.size} registrate") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        sessions.take(10).forEach { info ->
                            SessionCard(info)
                        }
                    }
                }
            }
        }

        if (busy) {
            item {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = LocalStudioColors.current.primary)
                }
            }
        }
    }
}

@Composable
private fun SessionCard(info: StudyRepository.SessionInfo) {
    val color = when {
        info.session.score >= 80 -> LocalStudioColors.current.success
        info.session.score >= 50 -> LocalStudioColors.current.warning
        else -> LocalStudioColors.current.error
    }
    StudioCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(46.dp).background(color.copy(alpha = 0.16f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("${info.session.score}", fontWeight = FontWeight.Bold, color = color, fontSize = 16.sp)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Pagine ${info.session.pageRange}", fontWeight = FontWeight.SemiBold, color = LocalStudioColors.current.textHi)
                    Text(info.session.summary.take(120), style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textMid)
                }
            }
            if (info.missing.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text("Da ripassare: ${info.missing.take(4).joinToString(", ")}", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.error)
            }
        }
    }
}
