package it.studio2.ui.study

import it.studio2.ui.theme.LocalStudioColors

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.studio2.ai.Chat
import it.studio2.audio.Dictation
import it.studio2.ai.SttCorrection
import it.studio2.audio.SttFilters
import it.studio2.audio.SttPrompt
import it.studio2.audio.VoiceRecorder
import it.studio2.data.StudyRepository
import it.studio2.data.db.PdfEntity
import it.studio2.ui.AppViewModel
import it.studio2.ui.components.ActionTile
import it.studio2.ui.components.CircleActionButton
import it.studio2.ui.components.CollapsibleSection
import it.studio2.ui.components.EmptyState
import it.studio2.ui.components.Pill
import it.studio2.ui.components.SectionHeader
import it.studio2.ui.components.StatCard
import it.studio2.ui.components.StatusBadge
import it.studio2.ui.components.StudioCard
import it.studio2.ui.components.VoiceStatus
import it.studio2.ui.components.heatmapColor
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

/**
 * Tab Studio — restyling: elenco PDF, guida di studio, sessione recall.
 */
@Composable
fun StudyScreen(vm: AppViewModel) {
    val pdfs by vm.pdfs.collectAsStateWithLifecycle()
    val selected by vm.selectedPdf.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()

    if (selected == null) {
        PdfListScreen(
            pdfs = pdfs,
            busy = busy,
            onImport = { uri, name -> vm.importPdf(uri, name) },
            onOpen = { pdf ->
                vm.selectPdf(pdf)
            },
            onDelete = { pdf -> vm.deletePdf(pdf) },
        )
    } else {
        GuideScreen(vm, selected!!)
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// Colore accento derivato dal nome del PDF
// ═══════════════════════════════════════════════════════════════════════════

private data class WeakPointGroup(
    val chapter: it.studio2.data.db.ChapterEntity?,
    val points: List<StudyRepository.WeakPoint>,
)

private fun chapterContains(ch: it.studio2.data.db.ChapterEntity, pageRange: String?): Boolean {
    if (pageRange.isNullOrBlank()) return false
    val parts = pageRange.split("-")
    val s = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: return false
    val e = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: s
    return s <= ch.toPage && e >= ch.fromPage
}

private fun groupWeakPointsByChapter(
    points: List<StudyRepository.WeakPoint>,
    chapters: List<it.studio2.data.db.ChapterEntity>,
): List<WeakPointGroup> {
    val ordered = chapters.filter { it.fromPage > 0 }.sortedBy { it.fromPage }
    val result = mutableListOf<WeakPointGroup>()
    val assigned = mutableSetOf<StudyRepository.WeakPoint>()
    for (ch in ordered) {
        val pts = points.filter { p -> chapterContains(ch, p.pageRange) }
        if (pts.isNotEmpty()) {
            result.add(WeakPointGroup(ch, pts))
            assigned.addAll(pts)
        }
    }
    val unmatched = points.filterNot { it in assigned }
    if (unmatched.isNotEmpty()) {
        result.add(WeakPointGroup(null, unmatched))
    }
    return result
}

@Composable
private fun pdfAccent(name: String): Color {
    val accents = listOf(
        LocalStudioColors.current.primary,
        LocalStudioColors.current.success,
        LocalStudioColors.current.violet,
        LocalStudioColors.current.warning,
        LocalStudioColors.current.cyan,
        LocalStudioColors.current.pink,
    )
    return accents[Math.floorMod(name.hashCode(), accents.size)]
}

// ═══════════════════════════════════════════════════════════════════════════
// Elenco PDF + import
// ═══════════════════════════════════════════════════════════════════════════

@Composable
private fun PdfListScreen(
    pdfs: List<PdfEntity>,
    busy: Boolean,
    onImport: (android.net.Uri, String?) -> Unit,
    onOpen: (PdfEntity) -> Unit,
    onDelete: (PdfEntity) -> Unit,
) {
    val context = LocalContext.current
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val name = runCatching {
                context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
                }
            }.getOrNull()
            onImport(uri, name)
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 110.dp),
        ) {
            item {
                Column(Modifier.fillMaxWidth().padding(20.dp, 20.dp, 20.dp, 10.dp)) {
                    Text("Studio", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = LocalStudioColors.current.textHi)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (pdfs.isEmpty()) "Importa il tuo primo materiale per iniziare a ripetere."
                        else "${pdfs.size} ${if (pdfs.size == 1) "materiale" else "materiali"} — tocca un PDF per aprire la guida",
                        style = MaterialTheme.typography.bodyMedium, color = LocalStudioColors.current.textMid,
                    )
                }
            }
            if (pdfs.isEmpty() && !busy) {
                item {
                    EmptyState(
                        icon = Icons.Filled.Description,
                        title = "Nessun materiale",
                        subtitle = "Importa un PDF (dispensa, libro, appunti) e Studio lo trasforma in una guida con recall, flashcard ed esame orale.",
                        action = {
                            Button(
                                onClick = { importLauncher.launch(arrayOf("application/pdf")) },
                                colors = ButtonDefaults.buttonColors(containerColor = LocalStudioColors.current.primary),
                                shape = RoundedCornerShape(14.dp),
                            ) { Text("Importa PDF") }
                        },
                    )
                }
            }
            items(pdfs, key = { it.id }) { pdf ->
                PdfCard(pdf, onOpen = { onOpen(pdf) }, onDelete = { onDelete(pdf) })
            }
        }
        if (busy) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = LocalStudioColors.current.primary)
            }
        }
        FloatingActionButton(
            onClick = { importLauncher.launch(arrayOf("application/pdf")) },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            containerColor = LocalStudioColors.current.primary,
            contentColor = LocalStudioColors.current.onAccent,
            shape = CircleShape,
            elevation = FloatingActionButtonDefaults.elevation(4.dp, 8.dp),
        ) { Icon(Icons.Filled.Add, contentDescription = "Importa PDF") }
    }
}

@Composable
private fun PdfCard(pdf: PdfEntity, onOpen: () -> Unit, onDelete: () -> Unit) {
    val accent = pdfAccent(pdf.name)
    var menuOpen by remember { mutableStateOf(false) }

    StudioCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clickable(onClick = onOpen)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .width(4.dp)
                    .height(88.dp)
                    .background(accent, RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp)),
            )
            Row(Modifier.padding(12.dp, 16.dp, 8.dp, 16.dp).weight(1f), verticalAlignment = Alignment.CenterVertically) {
            // Cover colorata con gradiente derivato dal nome
            Box(
                Modifier
                    .size(56.dp)
                    .background(
                        Brush.linearGradient(listOf(accent.copy(alpha = 0.35f), accent.copy(alpha = 0.10f))),
                        RoundedCornerShape(15.dp),
                    )
                    .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(15.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Description, contentDescription = null, tint = accent, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(pdf.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = LocalStudioColors.current.textHi, maxLines = 1)
                Spacer(Modifier.height(4.dp))
                when (pdf.status) {
                    "processing" -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = accent)
                        Spacer(Modifier.width(8.dp))
                        Text("Parsing in corso…", style = MaterialTheme.typography.bodySmall)
                    }
                    "error" -> Text("Errore di parsing", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.error)
                    else -> Text(
                        "${pdf.totalPages} pagine · ${pdf.savedAt.take(10)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalStudioColors.current.textMid,
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
            // Menu con azioni (sposta l'eliminazione fuori dal tap principale)
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Azioni", tint = LocalStudioColors.current.textLo)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Elimina", color = LocalStudioColors.current.error) },
                        leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = LocalStudioColors.current.error) },
                        onClick = { menuOpen = false; onDelete() },
                    )
                }
            }
            }
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// Guida di studio
// ═══════════════════════════════════════════════════════════════════════════

@Composable
private fun GuideScreen(vm: AppViewModel, pdf: PdfEntity) {
    val history by vm.sessions.collectAsStateWithLifecycle()
    val sessions = history.filter { it.session.pdfId == pdf.id }
    val recallResult by vm.recallResult.collectAsStateWithLifecycle()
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
            vm, pdf, sessions, recallResult, busy,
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
    recallResult: it.studio2.ai.Evaluation.RecallResult?,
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
    val groupedWeakPoints = remember(activeWeakPoints, chapters) {
        groupWeakPointsByChapter(activeWeakPoints, chapters)
    }
    var showChapterForm by remember { mutableStateOf(false) }
    var chapterName by remember { mutableStateOf("") }
    var chapterFrom by remember { mutableStateOf("1") }
    var chapterTo by remember { mutableStateOf("1") }
    var weakPointsExpanded by remember { mutableStateOf(false) }
    var collapsedGroups by remember { mutableStateOf(setOf<String>()) }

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

        // Punti deboli (raggruppati per capitolo, collassabili)
        if (activeWeakPoints.isNotEmpty() || resolved.isNotEmpty()) item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Row(
                    Modifier.fillMaxWidth().clickable { weakPointsExpanded = !weakPointsExpanded },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Punti deboli", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = LocalStudioColors.current.textHi)
                        if (resolved.isNotEmpty()) {
                            Text("${activeWeakPoints.size} attivi · ${resolved.size} risolti", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textMid)
                        }
                    }
                    Icon(
                        if (weakPointsExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (weakPointsExpanded) "Comprimi" else "Espandi",
                        tint = LocalStudioColors.current.textMid,
                    )
                }
                AnimatedVisibility(
                    visible = weakPointsExpanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    Column {
                        Spacer(Modifier.height(12.dp))
                        if (weakPoints.isEmpty()) {
                            Text("Nessun punto debole registrato. Fai una sessione di recall per scoprirli.", style = MaterialTheme.typography.bodyMedium, color = LocalStudioColors.current.textMid)
                        } else if (activeWeakPoints.isEmpty()) {
                            Text("Tutti i punti deboli sono risolti.", style = MaterialTheme.typography.bodyMedium, color = LocalStudioColors.current.success)
                        } else if (groupedWeakPoints.isEmpty()) {
                            Text("Nessun punto debole registrato.", style = MaterialTheme.typography.bodyMedium, color = LocalStudioColors.current.textMid)
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                groupedWeakPoints.forEach { group ->
                                    val key = group.chapter?.name ?: "Generale"
                                    val collapsed = key in collapsedGroups
                                    Row(
                                        Modifier.fillMaxWidth().clickable {
                                            collapsedGroups = if (collapsed) collapsedGroups - key else collapsedGroups + key
                                        },
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Pill(
                                            key,
                                            bg = (group.chapter?.let { pdfAccent(it.name) } ?: LocalStudioColors.current.textLo).copy(alpha = 0.16f),
                                            fg = group.chapter?.let { pdfAccent(it.name) } ?: LocalStudioColors.current.textMid,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text("${group.points.size}", style = MaterialTheme.typography.labelMedium, color = LocalStudioColors.current.textMid)
                                        Spacer(Modifier.weight(1f))
                                        Icon(
                                            if (collapsed) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess,
                                            contentDescription = null,
                                            tint = LocalStudioColors.current.textMid,
                                        )
                                    }
                                    if (!collapsed) {
                                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                            group.points.take(6).forEach { wp ->
                                                WeakPointCard(wp, pdf, vm)
                                            }
                                            if (group.points.size > 6) {
                                                Text("…e altri ${group.points.size - 6}", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textLo)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Capitoli
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                CollapsibleSection("Capitoli", initiallyExpanded = false, subtitle = "Facoltativo") {
                    if (chapters.isEmpty()) {
                        Text("Nessun capitolo. Aggiungine uno per delimitare le sezioni da studiare.", style = MaterialTheme.typography.bodyMedium, color = LocalStudioColors.current.textMid)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            chapters.forEach { ch ->
                                StudioCard(Modifier.fillMaxWidth()) {
                                    Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.MenuBook,
                                            contentDescription = null,
                                            tint = LocalStudioColors.current.primary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(ch.name, fontWeight = FontWeight.SemiBold, color = LocalStudioColors.current.textHi)
                                            Text("p. ${ch.fromPage}-${ch.toPage}", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textMid)
                                        }
                                        Button(
                                            onClick = { onRecallRange(ch.fromPage, ch.toPage) },
                                            colors = ButtonDefaults.buttonColors(containerColor = LocalStudioColors.current.primary),
                                            shape = RoundedCornerShape(10.dp),
                                        ) { Text("Studia", fontSize = 12.sp) }
                                        IconButton(onClick = { vm.deleteChapter(ch.id, pdf.id) }) {
                                            Icon(Icons.Filled.Delete, contentDescription = "Elimina capitolo", tint = LocalStudioColors.current.textLo)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (showChapterForm) {
                        Spacer(Modifier.height(12.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = chapterName, onValueChange = { chapterName = it },
                                label = { Text("Nome capitolo") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = chapterFrom, onValueChange = { chapterFrom = it },
                                    label = { Text("Da pagina") }, modifier = Modifier.weight(1f),
                                )
                                OutlinedTextField(
                                    value = chapterTo, onValueChange = { chapterTo = it },
                                    label = { Text("A pagina") }, modifier = Modifier.weight(1f),
                                )
                            }
                            Button(
                                onClick = {
                                    val from = chapterFrom.toIntOrNull()
                                    val to = chapterTo.toIntOrNull()
                                    if (chapterName.isNotBlank() && from != null && to != null && from <= to) {
                                        vm.saveChapters(
                                            pdf,
                                            chapters.map { Triple(it.name, it.fromPage, it.toPage) } +
                                            Triple(chapterName.trim(), from, to),
                                        )
                                        chapterName = ""
                                        showChapterForm = false
                                    }
                                },
                                enabled = chapterName.isNotBlank(),
                            ) { Text("Aggiungi capitolo") }
                        }
                    } else {
                        Spacer(Modifier.height(10.dp))
                            OutlinedButton(onClick = { showChapterForm = true }) {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Aggiungi capitolo")
                            }
                    }
                }
            }
        }

        // Sessioni
        if (sessions.isNotEmpty()) item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                CollapsibleSection("Sessioni", initiallyExpanded = false, subtitle = "${sessions.size} registrate") {
                    if (sessions.isEmpty()) {
                        Text("Nessuna sessione. Inizia a ripetere!", style = MaterialTheme.typography.bodyMedium, color = LocalStudioColors.current.textMid)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            sessions.take(10).forEach { info ->
                                SessionCard(info)
                            }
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
private fun WeakPointCard(wp: StudyRepository.WeakPoint, pdf: PdfEntity, vm: AppViewModel) {
    val isInaccurate = wp.type == "inaccurate"
    val color = if (isInaccurate) LocalStudioColors.current.error else LocalStudioColors.current.warning
    StudioCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill(if (isInaccurate) "impreciso" else "mancante", bg = color.copy(alpha = 0.16f), fg = color)
                Spacer(Modifier.width(10.dp))
                Text("${wp.sessionsCount} volte", style = MaterialTheme.typography.labelMedium, color = LocalStudioColors.current.textMid)
            }
            Spacer(Modifier.height(8.dp))
            Text(wp.concept, fontWeight = FontWeight.SemiBold, color = LocalStudioColors.current.textHi)
            if (!wp.pageRange.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text("Pagine ${wp.pageRange}", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textMid)
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = { vm.resolveConcept(pdf, wp.concept) },
                    colors = ButtonDefaults.textButtonColors(contentColor = LocalStudioColors.current.success),
                ) {
                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Segna risolto")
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

@Composable
private fun RecallScreen(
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

// ═══════════════════════════════════════════════════════════════════════════
// Flashcard
// ═══════════════════════════════════════════════════════════════════════════

@Composable
private fun FlashcardsScreen(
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
