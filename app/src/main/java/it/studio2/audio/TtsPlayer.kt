package it.studio2.audio

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import java.io.File

/**
 * Riproduzione MP3 (gTTS) con Media3/ExoPlayer a velocità configurabile
 * (default 1.2× — come pydub in gtts_tts.py).
 */
class TtsPlayer(context: Context) {

    private val appContext = context.applicationContext
    private val player: ExoPlayer = ExoPlayer.Builder(context).build()
    private var currentFile: File? = null

    var speed: Float = 1.2f
        set(value) {
            field = value.coerceIn(0.25f, 4f)
            player.playbackParameters = PlaybackParameters(field)
        }

    var onPlaybackError: (() -> Unit)? = null
    var onCompleted: (() -> Unit)? = null

    init {
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onPlayerError(error: PlaybackException) { onPlaybackError?.invoke() }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == androidx.media3.common.Player.STATE_ENDED) onCompleted?.invoke()
            }
        })
    }

    fun play(mp3Bytes: ByteArray) {
        stop()
        // Usa la cache dell'app (sempre scrivibile). `java.io.tmpdir` su Android
        // spesso punta a /data/local/tmp, non accessibile all'app → niente audio.
        val dir = appContext.cacheDir
        currentFile?.delete()
        val tmp = File.createTempFile("tts_", ".mp3", dir)
        tmp.writeBytes(mp3Bytes)
        currentFile = tmp
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(tmp)))
        player.playbackParameters = PlaybackParameters(speed)
        player.prepare()
        player.play()
    }

    fun stop() {
        player.stop()
        player.clearMediaItems()
    }

    fun release() {
        player.release()
        currentFile?.delete()
        currentFile = null
    }
}
