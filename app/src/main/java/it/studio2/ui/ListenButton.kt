package it.studio2.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import it.studio2.audio.GttsTts
import it.studio2.audio.TtsPlayer
import it.studio2.ui.theme.LocalStudioColors
import kotlinx.coroutines.launch

/**
 * Pulsante "Ascolta" — sintetizza *text* con gTTS e lo riproduce a 1.2×
 * (come gtts_tts.py della web app). Un secondo tocco ferma la riproduzione.
 */
@Composable
fun ListenButton(
    text: String,
    audioEnabled: Boolean,
    ttsSpeed: Float,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var playing by remember { mutableStateOf(false) }
    val player = remember(ttsSpeed) {
        TtsPlayer(context).apply {
            speed = ttsSpeed
            onPlayingChanged = { playing = it }
        }
    }
    DisposableEffect(Unit) { onDispose { player.release() } }

    IconButton(
        enabled = audioEnabled && text.isNotBlank(),
        onClick = {
            if (!audioEnabled || text.isBlank()) return@IconButton
            if (playing) {
                player.stop()
                playing = false
            } else {
                scope.launch {
                    try {
                        val bytes = GttsTts.synthesize(text)
                        player.play(bytes)
                    } catch (e: Exception) {
                        // gTTS è un endpoint non ufficiale: silenzioso in caso di errore
                    }
                }
            }
        },
        modifier = modifier,
    ) {
        Icon(
            if (playing) Icons.Filled.Stop else Icons.AutoMirrored.Filled.VolumeUp,
            contentDescription = when {
                !audioEnabled || text.isBlank() -> "Audio non disponibile"
                playing -> "Ferma ascolto"
                else -> "Ascolta"
            },
            tint = when {
                playing -> LocalStudioColors.current.error
                audioEnabled && text.isNotBlank() -> LocalStudioColors.current.primary
                else -> LocalStudioColors.current.textLo
            },
        )
    }
}
