package it.studio2.ui.study

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.studio2.data.db.PdfEntity
import it.studio2.ui.AppViewModel
import it.studio2.ui.components.EmptyState
import it.studio2.ui.components.StudioCard
import it.studio2.ui.theme.LocalStudioColors
import kotlinx.coroutines.launch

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

@Composable
internal fun pdfAccent(name: String): Color {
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
