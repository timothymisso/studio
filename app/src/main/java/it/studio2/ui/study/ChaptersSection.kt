package it.studio2.ui.study

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.studio2.data.db.ChapterEntity
import it.studio2.ui.components.CollapsibleSection
import it.studio2.ui.components.StudioCard
import it.studio2.ui.theme.LocalStudioColors

internal class ChapterFormState {
    var visible by mutableStateOf(false)
    var name by mutableStateOf("")
    var from by mutableStateOf("1")
    var to by mutableStateOf("1")
}

@Composable
internal fun ChaptersSection(
    form: ChapterFormState,
    chapters: List<ChapterEntity>,
    onRecallRange: (Int, Int) -> Unit,
    onDelete: (String) -> Unit,
    onSave: (List<Triple<String, Int, Int>>) -> Unit,
) {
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
                                IconButton(onClick = { onDelete(ch.id) }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Elimina capitolo", tint = LocalStudioColors.current.textLo)
                                }
                            }
                        }
                    }
                }
            }
            if (form.visible) {
                Spacer(Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = form.name, onValueChange = { form.name = it },
                        label = { Text("Nome capitolo") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = form.from, onValueChange = { form.from = it },
                            label = { Text("Da pagina") }, modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = form.to, onValueChange = { form.to = it },
                            label = { Text("A pagina") }, modifier = Modifier.weight(1f),
                        )
                    }
                    Button(
                        shape = MaterialTheme.shapes.small,
                        onClick = {
                            val from = form.from.toIntOrNull()
                            val to = form.to.toIntOrNull()
                            if (form.name.isNotBlank() && from != null && to != null && from <= to) {
                                onSave(
                                    chapters.map { Triple(it.name, it.fromPage, it.toPage) } +
                                    Triple(form.name.trim(), from, to),
                                )
                                form.name = ""
                                form.visible = false
                            }
                        },
                        enabled = form.name.isNotBlank(),
                    ) { Text("Aggiungi capitolo") }
                }
            } else {
                Spacer(Modifier.height(10.dp))
                    OutlinedButton(shape = MaterialTheme.shapes.small, onClick = { form.visible = true }) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Aggiungi capitolo")
                    }
            }
        }
    }
}
