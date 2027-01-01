package it.studio2.audio

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Registrazione vocale con AudioRecord (PCM 16kHz mono) → file WAV.
 *
 * - `start()`: registrazione singola che accumula l'intero audio e lo restituisce
 *   tutto allo `stop()` (un unico WAV completo).
 * In anteprima segnala quanti byte sono disponibili. Il decoder legge solo
 * la finestra corrente, senza copiare tutta la registrazione sul thread audio.
 *
 * In conversazione può segnalare la pausa dopo il parlato, anche senza anteprima.
 */
class VoiceRecorder(private val context: Context) {

    private var audioRecord: AudioRecord? = null
    private var readThread: Thread? = null
    private val recording = AtomicBoolean(false)
    private class PcmBuffer : ByteArrayOutputStream() {
        @Synchronized
        fun slice(start: Int, end: Int): ByteArray = buf.copyOfRange(start, end)

        @Synchronized
        fun keepTail(bytes: Int) {
            if (count <= bytes) return
            buf.copyInto(buf, 0, count - bytes, count)
            count = bytes
        }
    }

    fun previewWav(start: Int, end: Int): ByteArray =
        pcmToWav(accumulated.slice(start, end), SAMPLE_RATE)

    private val accumulated = PcmBuffer()
    private var lastSnapshotBytes = 0
    private var pause: SpeechPause? = null

    /** Ampiezza istantanea normalizzata 0..1 (per la barra del microfono). */
    var onLevel: ((Float) -> Unit)? = null

    /** Soglia di silenzio (ampiezza media assoluta). Più alta = serve più voce per essere "voce". */
    var silenceThreshold: Double = 120.0

    companion object {
        private const val SAMPLE_RATE = 16000
        const val BYTES_PER_SECOND = SAMPLE_RATE * 2
        private const val READ_BLOCK = 1600 // 50 ms a 16 kHz, PCM16 mono
    }

    fun start(intervalSeconds: Int = 1, onSpeechEnd: (() -> Unit)? = null,
              onSnapshot: ((Int) -> Unit)? = null): Boolean {
        stop()
        var speechDetected = false
        accumulated.reset()
        lastSnapshotBytes = 0

        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        val bufSize = if (minBuf > 0) maxOf(minBuf * 2, READ_BLOCK * 2) else READ_BLOCK * 4

        val ar = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufSize,
            )
        } catch (_: Exception) {
            return false
        }
        if (ar.state != AudioRecord.STATE_INITIALIZED) {
            try { ar.release() } catch (_: Exception) {}
            return false
        }
        try {
            ar.startRecording()
        } catch (_: Exception) {
            try { ar.release() } catch (_: Exception) {}
            return false
        }
        audioRecord = ar
        recording.set(true)

        val threshold = silenceThreshold.coerceIn(20.0, 2000.0)
        val detector = onSpeechEnd?.let { SpeechPause(threshold) }
        pause = detector
        readThread = Thread {
            val readBuf = ByteArray(READ_BLOCK)
            while (recording.get()) {
                val n = ar.read(readBuf, 0, readBuf.size)
                if (n > 0) {
                    // Mantieni un breve pre-roll mentre lo studente pensa prima di parlare.
                    if (detector != null && !detector.hasSpeech && detector.voiceBytes == 0 &&
                        accumulated.size() >= BYTES_PER_SECOND) {
                        accumulated.keepTail(BYTES_PER_SECOND / 3)
                    }
                    accumulated.write(readBuf, 0, n)

                    // Livello per l'indicatore del microfono
                    val amp = meanAbs(readBuf, 0, n)
                    onLevel?.invoke((amp / (threshold * 4)).coerceIn(0.0, 1.0).toFloat())

                    if (detector?.update(amp, n) == true) {
                        onSpeechEnd?.invoke()
                        break
                    }
                    if (onSnapshot != null && detector?.hasSpeech != false) {
                        if (amp >= threshold / 2) speechDetected = true
                        val size = accumulated.size()
                        val interval = if (lastSnapshotBytes == 0) 1 else intervalSeconds
                        if (speechDetected && size - lastSnapshotBytes >= interval * BYTES_PER_SECOND) {
                            lastSnapshotBytes = size
                            speechDetected = false
                            onSnapshot(size)
                        }
                    }
                } else if (n < 0) {
                    break
                }
            }
        }
        readThread?.start()
        return true
    }

    /** Ferma la registrazione e ritorna l'intero audio come WAV (null se troppo corto). */
    fun stop(): ByteArray? {
        if (!recording.getAndSet(false)) return null
        try { audioRecord?.stop() } catch (_: Exception) {}
        try { audioRecord?.release() } catch (_: Exception) {}
        audioRecord = null
        try { readThread?.join(1500) } catch (_: Exception) {}
        readThread = null
        val detector = pause
        if (detector != null && !detector.hasSpeech) return null
        // Mantieni 250 ms dopo l'ultima sillaba senza decodificare la pausa di invio.
        val trim = ((detector?.quietBytes ?: 0) - BYTES_PER_SECOND / 4).coerceAtLeast(0)
        val pcm = accumulated.slice(0, accumulated.size() - trim)
        return if (pcm.size >= 3200) pcmToWav(pcm, SAMPLE_RATE) else null
    }

    fun isRecording(): Boolean = recording.get()

    fun cancel() {
        recording.set(false)
        try { audioRecord?.stop() } catch (_: Exception) {}
        try { audioRecord?.release() } catch (_: Exception) {}
        audioRecord = null
        try { readThread?.join(800) } catch (_: Exception) {}
        readThread = null
        accumulated.reset()
        lastSnapshotBytes = 0
    }

    private fun meanAbs(buf: ByteArray, off: Int, len: Int): Double {
        var sum = 0L
        var count = 0
        var i = off
        val end = off + len - 1
        while (i < end) {
            val lo = buf[i].toInt() and 0xFF
            val hi = buf[i + 1].toInt()
            val sample = (lo or (hi shl 8)).toShort().toInt()
            sum += Math.abs(sample)
            count++
            i += 2
        }
        return if (count > 0) sum.toDouble() / count else 0.0
    }

    private fun pcmToWav(pcm: ByteArray, sampleRate: Int): ByteArray {
        QuietSpeech.boost(pcm)
        val dataSize = pcm.size
        val byteRate = sampleRate * 2
        val out = ByteArray(44 + dataSize)
        out[0] = 'R'.code.toByte(); out[1] = 'I'.code.toByte(); out[2] = 'F'.code.toByte(); out[3] = 'F'.code.toByte()
        putIntLE(out, 4, 36 + dataSize)
        out[8] = 'W'.code.toByte(); out[9] = 'A'.code.toByte(); out[10] = 'V'.code.toByte(); out[11] = 'E'.code.toByte()
        out[12] = 'f'.code.toByte(); out[13] = 'm'.code.toByte(); out[14] = 't'.code.toByte(); out[15] = ' '.code.toByte()
        putIntLE(out, 16, 16)
        putShortLE(out, 20, 1)
        putShortLE(out, 22, 1)
        putIntLE(out, 24, sampleRate)
        putIntLE(out, 28, byteRate)
        putShortLE(out, 32, 2)
        putShortLE(out, 34, 16)
        out[36] = 'd'.code.toByte(); out[37] = 'a'.code.toByte(); out[38] = 't'.code.toByte(); out[39] = 'a'.code.toByte()
        putIntLE(out, 40, dataSize)
        System.arraycopy(pcm, 0, out, 44, dataSize)
        return out
    }

    private fun putIntLE(b: ByteArray, off: Int, v: Int) {
        b[off] = (v and 0xFF).toByte()
        b[off + 1] = ((v shr 8) and 0xFF).toByte()
        b[off + 2] = ((v shr 16) and 0xFF).toByte()
        b[off + 3] = ((v shr 24) and 0xFF).toByte()
    }

    private fun putShortLE(b: ByteArray, off: Int, v: Int) {
        b[off] = (v and 0xFF).toByte()
        b[off + 1] = ((v shr 8) and 0xFF).toByte()
    }
}
