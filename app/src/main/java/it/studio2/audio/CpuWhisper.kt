package it.studio2.audio

import androidx.annotation.Keep
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume

/** Tutte le operazioni, tranne l'interruzione, avvengono sotto il mutex di LocalWhisper. */
@Keep
internal class CpuWhisper(val model: File) {
    private external fun open(path: String): Long
    private external fun close(handle: Long)
    private external fun setCancelled(handle: Long, cancelled: Boolean)
    private external fun decode(
        handle: Long, pcm: ShortArray, prompt: ByteArray, language: String, threads: Int, preview: Boolean,
    ): ByteArray?

    private val handle: Long

    init {
        System.loadLibrary("studio_whisper")
        handle = open(model.absolutePath)
        check(handle != 0L) { "Impossibile caricare Whisper. Prova a scaricarlo di nuovo." }
    }

    suspend fun transcribe(pcm: ShortArray, prompt: String, language: String, preview: Boolean): String {
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        val bytes = suspendCancellableCoroutine<ByteArray?> { continuation ->
            // L'annullamento può arrivare dal thread UI mentre whisper_full lavora.
            val gate = Any()
            var running = true
            setCancelled(handle, false)
            continuation.invokeOnCancellation {
                synchronized(gate) {
                    if (running) setCancelled(handle, true)
                }
            }
            val result = try {
                decode(handle, pcm, prompt.toByteArray(), language, threads, preview)
            } finally {
                synchronized(gate) { running = false }
            }
            continuation.resume(result)
        }
        checkNotNull(bytes) { "Whisper non ha completato la trascrizione." }
        return bytes.toString(Charsets.UTF_8).trim()
    }

    fun release() = close(handle)
}
