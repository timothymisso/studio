package it.studio2.ui.interrogazione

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.studio2.ai.Chat
import it.studio2.ui.components.CircleActionButton
import it.studio2.ui.components.Pill
import it.studio2.ui.components.ConversationBubble
import it.studio2.ui.components.ConversationText
import it.studio2.ui.components.VoiceDraft
import it.studio2.ui.components.VoiceStatus
import it.studio2.ui.theme.LocalStudioColors

@Composable
internal fun ExamConversationPanel(
    pdfName: String,
    turnCount: Int,
    remainingSeconds: Int,
    turn: Chat.ChatTurn?,
    lastAnswer: String?,
    busy: Boolean,
    answer: String,
    onAnswer: (String) -> Unit,
    oralMode: Boolean,
    speakerEnabled: Boolean,
    headlessActive: Boolean,
    preparingOrSpeaking: Boolean,
    recording: Boolean,
    sttBusy: Boolean,
    draftText: String,
    micLevel: Float,
    audioEnabled: Boolean,
    ttsSpeed: Float,
    onToggleOral: () -> Unit,
    onReplay: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleHeadless: () -> Unit,
    onStopOral: () -> Unit,
    onMicTap: () -> Unit,
    onSend: () -> Unit,
    onEnd: () -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.School,
                            contentDescription = null,
                            tint = LocalStudioColors.current.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(pdfName, fontWeight = FontWeight.Bold, color = LocalStudioColors.current.textHi, maxLines = 1)
                    }
                    Text("Turno $turnCount", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textMid)
                }
                val timerColor = when {
                    remainingSeconds <= 60 -> LocalStudioColors.current.error
                    remainingSeconds <= 300 -> LocalStudioColors.current.warning
                    else -> LocalStudioColors.current.success
                }
                Pill(formatTime(remainingSeconds), bg = timerColor.copy(alpha = 0.14f),
                    fg = timerColor, icon = Icons.Filled.Timer, iconDescription = "Tempo rimanente")
            }
        }

        item {
            HorizontalDivider(color = LocalStudioColors.current.line)
        }

        if (lastAnswer != null) {
            item {
                ConversationBubble("Tu", fromStudent = true) {
                    ConversationText(lastAnswer, fromStudent = true)
                }
            }
        }
        if (turn != null) {
            item {
                ConversationBubble("Professore") {
                    if (turn.feedback.isNotBlank()) ConversationText(turn.feedback, fromStudent = false)
                    if (turn.next_question.isNotBlank()) {
                        Text(turn.next_question, style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold)
                        Box(Modifier.align(Alignment.End)) {
                            if (oralMode) {
                                IconButton(onClick = onReplay, enabled = audioEnabled && !preparingOrSpeaking && !recording && !sttBusy && !busy) {
                                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Riascolta la domanda")
                                }
                            } else it.studio2.ui.ListenButton(text = turn.next_question, audioEnabled = audioEnabled, ttsSpeed = ttsSpeed)
                        }
                    }
                }
            }
        }

        if (busy) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = LocalStudioColors.current.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Il professore sta pensando…", style = MaterialTheme.typography.bodySmall, color = LocalStudioColors.current.textMid)
                }
            }
        }

        if (oralMode) {
            item {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    val micColor = if (recording) LocalStudioColors.current.error else LocalStudioColors.current.primary
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircleActionButton(
                                icon = Icons.Filled.Headset,
                                contentDescription = if (headlessActive) "Disattiva conversazione automatica" else "Attiva conversazione automatica",
                                onClick = onToggleHeadless,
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
                                onClick = onMicTap,
                                containerColor = micColor.copy(alpha = 0.16f),
                                contentColor = micColor,
                                size = 72.dp,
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
                                busy -> "Il professore sta pensando…"
                                sttBusy -> "Trascrizione…"
                                preparingOrSpeaking -> "Il professore sta parlando…"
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
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onToggleSpeaker, shape = RoundedCornerShape(12.dp)) {
                            Icon(
                                if (speakerEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text("Audio prof", fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = onStopOral, shape = RoundedCornerShape(12.dp)) {
                            Icon(Icons.Filled.Keyboard, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Testo", fontSize = 12.sp)
                        }
                    }
                }
            }
        } else {
            item {
                OutlinedTextField(
                    value = answer,
                    onValueChange = onAnswer,
                    label = { Text("La tua risposta") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                )
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        shape = MaterialTheme.shapes.small,
                        onClick = onSend,
                        enabled = answer.isNotBlank() && !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = LocalStudioColors.current.primary),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Invia")
                    }
                    OutlinedButton(onClick = onToggleOral, shape = RoundedCornerShape(12.dp)) {
                        Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Orale", fontSize = 12.sp)
                    }
                }
            }
        }

        item {
            OutlinedButton(
                onClick = onEnd,
                enabled = !busy,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.StopCircle, contentDescription = null, tint = LocalStudioColors.current.error, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Termina esame", color = LocalStudioColors.current.error)
            }
        }
    }
}

private fun formatTime(s: Int): String = "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
