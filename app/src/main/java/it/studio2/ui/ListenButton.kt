package it.studio2.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import it.studio2.audio.GttsTts
import it.studio2.audio.TtsPlayer
import it.studio2.ui.theme.LocalStudioColors
import kotlinx.coroutines.CancellationException

/** Il secondo tocco interrompe anche una sintesi ancora in corso. */
@Composable
fun ListenButton(
    text: String,
    audioEnabled: Boolean,
    ttsSpeed: Float,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val player = remember(context) { TtsPlayer(context) }
    var requested by remember(player, text, audioEnabled) { mutableStateOf(false) }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player, ttsSpeed) { player.speed = ttsSpeed }
    LaunchedEffect(player, text, audioEnabled, requested) {
        if (requested) {
            player.onCompleted = { requested = false }
            player.onPlaybackError = { requested = false }
            try {
                player.play(GttsTts.synthesize(text))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                requested = false
            }
        } else {
            player.stop()
        }
    }

    IconButton(
        enabled = audioEnabled && text.isNotBlank(),
        onClick = { requested = !requested },
        modifier = modifier,
    ) {
        Icon(
            if (requested) Icons.Filled.Stop else Icons.AutoMirrored.Filled.VolumeUp,
            contentDescription = when {
                !audioEnabled || text.isBlank() -> "Audio non disponibile"
                requested -> "Ferma ascolto"
                else -> "Ascolta"
            },
            tint = when {
                requested -> LocalStudioColors.current.error
                audioEnabled && text.isNotBlank() -> LocalStudioColors.current.primary
                else -> LocalStudioColors.current.textLo
            },
        )
    }
}
