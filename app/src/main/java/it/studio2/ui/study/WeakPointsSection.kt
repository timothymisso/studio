package it.studio2.ui.study

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import it.studio2.data.db.ChapterEntity
import it.studio2.ui.components.Pill
import it.studio2.ui.components.StudioCard
import it.studio2.ui.theme.LocalStudioColors

private data class WeakPointGroup(
    val chapter: ChapterEntity?,
    val points: List<StudyRepository.WeakPoint>,
)

private fun chapterContains(ch: ChapterEntity, pageRange: String?): Boolean {
    if (pageRange.isNullOrBlank()) return false
    val parts = pageRange.split("-")
    val s = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: return false
    val e = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: s
    return s <= ch.toPage && e >= ch.fromPage
}

private fun groupWeakPointsByChapter(
    points: List<StudyRepository.WeakPoint>,
    chapters: List<ChapterEntity>,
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

internal class WeakPointState {
    var expanded by mutableStateOf(false)
    var collapsedGroups by mutableStateOf(emptySet<String>())
}

@Composable
internal fun WeakPointsSection(
    state: WeakPointState,
    chapters: List<ChapterEntity>,
    activeWeakPoints: List<StudyRepository.WeakPoint>,
    resolvedCount: Int,
    noWeakPoints: Boolean,
    onResolve: (String) -> Unit,
) {
    val groupedWeakPoints = remember(activeWeakPoints, chapters) {
        groupWeakPointsByChapter(activeWeakPoints, chapters)
    }
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable { state.expanded = !state.expanded },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Punti deboli", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = LocalStudioColors.current.textHi)
                if (resolvedCount > 0) {
                    Text("${activeWeakPoints.size} attivi · ${resolvedCount} risolti", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textMid)
                }
            }
            Icon(
                if (state.expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (state.expanded) "Comprimi" else "Espandi",
                tint = LocalStudioColors.current.textMid,
            )
        }
        AnimatedVisibility(
            visible = state.expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column {
                Spacer(Modifier.height(12.dp))
                if (noWeakPoints) {
                    Text("Nessun punto debole registrato. Fai una sessione di recall per scoprirli.", style = MaterialTheme.typography.bodyMedium, color = LocalStudioColors.current.textMid)
                } else if (activeWeakPoints.isEmpty()) {
                    Text("Tutti i punti deboli sono risolti.", style = MaterialTheme.typography.bodyMedium, color = LocalStudioColors.current.success)
                } else if (groupedWeakPoints.isEmpty()) {
                    Text("Nessun punto debole registrato.", style = MaterialTheme.typography.bodyMedium, color = LocalStudioColors.current.textMid)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        groupedWeakPoints.forEach { group ->
                            val key = group.chapter?.name ?: "Generale"
                            val collapsed = key in state.collapsedGroups
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    state.collapsedGroups = if (collapsed) state.collapsedGroups - key else state.collapsedGroups + key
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
                                        WeakPointCard(wp, onResolve)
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

@Composable
private fun WeakPointCard(wp: StudyRepository.WeakPoint, onResolve: (String) -> Unit) {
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
                    onClick = { onResolve(wp.concept) },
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
