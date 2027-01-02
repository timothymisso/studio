package it.studio2.ui.interrogazione

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.studio2.ai.Chat
import it.studio2.ui.components.StudioCard
import it.studio2.ui.components.scoreColor
import it.studio2.ui.theme.LocalStudioColors

@Composable
internal fun ExamResultPanel(evaluation: Chat.Evaluation, onNew: () -> Unit) {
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
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.material3.Surface(shape = MaterialTheme.shapes.medium, color = color.copy(alpha = 0.12f)) {
                        Row(Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
                            Text("${evaluation.score}", Modifier.alignByBaseline(), style = MaterialTheme.typography.displaySmall,
                                fontWeight = FontWeight.Bold, color = LocalStudioColors.current.textHi)
                            Spacer(Modifier.width(3.dp))
                            Text("/100", Modifier.alignByBaseline(), style = MaterialTheme.typography.bodyMedium, color = LocalStudioColors.current.textMid)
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
                shape = MaterialTheme.shapes.small,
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

private fun gradeOn30(score: Int): Int = Math.round(score / 100f * 30f)
