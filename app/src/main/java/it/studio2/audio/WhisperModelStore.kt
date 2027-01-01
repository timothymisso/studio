package it.studio2.audio

import android.content.Context
import android.util.Log
import it.studio2.net.Http
import it.studio2.net.readResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** Ogni modello ha una cartella e uno stato di download indipendenti. */
class WhisperModelStore(private val context: Context, val model: WhisperModel) {
    sealed interface State {
        data object Idle : State
        data class Downloading(val bytes: Long, val total: Long) : State
        data object Extracting : State
        data object Ready : State
        data class Error(val message: String) : State
    }

    // I due wrapper .onnx del pacchetto Qualcomm espongono I/O quantizzati (uint16);
    // l'API Java di ONNX Runtime non può creare tensori uint16. In assets/whisper/model
    // spediamo gli stessi wrapper con I/O float (i nodi QuantizeLinear/DequantizeLinear
    // restano nel grafo, quindi la quantizzazione è identica). I .bin restano quelli
    // ufficiali scaricati dallo zip.
    /** Suffissi delle entry dello zip → nome file locale (solo i .bin). */
    private val entryMap = mapOf(
        "/encoder_onnx/encoder.bin" to "encoder.bin",
        "/decoder_onnx/decoder.bin" to "decoder.bin",
    )

    private val modelUrl =
        "https://qaihub-public-assets.s3.us-west-2.amazonaws.com/qai-hub-models/models/" +
            "whisper_large_v3_turbo_quantized/releases/v0.70.0/" +
            "whisper_large_v3_turbo_quantized-precompiled_qnn_onnx-w8a16-" +
            "qualcomm_snapdragon_8_elite_for_galaxy.zip"

    private val _state = MutableStateFlow<State>(if (modelReady()) State.Ready else State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    private var job: Job? = null

    private val dir get() = model.directory(context)

    fun modelReady() = model.ready(context)

    fun refreshState() {
        if (job?.isCompleted == false) return
        _state.value = if (modelReady()) State.Ready else State.Idle
    }

    fun download(scope: CoroutineScope) {
        if (job?.isCompleted == false) return
        if (modelReady()) {
            _state.value = State.Ready
            return
        }
        job = scope.launch {
            try {
                _state.value = State.Downloading(0, 0)
                withContext(Dispatchers.IO) {
                    when (model) {
                        WhisperModel.BASE, WhisperModel.SMALL -> downloadCpuModel()
                        WhisperModel.TURBO -> downloadAndExtract()
                    }
                }
                _state.value = if (modelReady()) State.Ready else State.Error("Estrazione incompleta: riprova il download.")
            } catch (e: CancellationException) {
                _state.value = if (modelReady()) State.Ready else State.Idle
                throw e
            } catch (e: Exception) {
                if (!currentCoroutineContext().isActive) {
                    _state.value = if (modelReady()) State.Ready else State.Idle
                    throw CancellationException("Download annullato", e)
                }
                Log.e(TAG, "Download modello Whisper locale fallito", e)
                _state.value = State.Error(e.message ?: "Download non riuscito")
            }
        }
    }

    fun cancelDownload() {
        job?.cancel()
    }

    fun delete() {
        if (job?.isCompleted == false) return
        dir.deleteRecursively()
        _state.value = State.Idle
    }

    private suspend fun downloadCpuModel() {
        val name = model.requiredSizes.keys.single()
        val expected = model.requiredSizes.getValue(name)
        val url = "https://huggingface.co/ggerganov/whisper.cpp/resolve/" +
            "5359861c739e955e79d9a303bcbc70fb988958b1/$name"
        check(dir.isDirectory || dir.mkdirs()) { "Cartella del modello non scrivibile." }
        val tmp = File(dir, "$name.part")
        val context = currentCoroutineContext()
        val digest = MessageDigest.getInstance("SHA-256")
        _state.value = State.Downloading(0, expected)
        try {
            Http.client.newCall(Request.Builder().url(url).build()).readResponse { response ->
                check(response.isSuccessful) { "Download fallito (HTTP ${response.code})." }
                val input = checkNotNull(response.body).byteStream()
                val buffer = ByteArray(128 * 1024)
                var total = 0L
                tmp.outputStream().buffered().use { output ->
                    while (true) {
                        context.ensureActive()
                        val size = input.read(buffer)
                        if (size < 0) break
                        total += size
                        check(total <= expected) { "Dimensione inattesa del modello." }
                        output.write(buffer, 0, size)
                        digest.update(buffer, 0, size)
                        _state.value = State.Downloading(total, expected)
                    }
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            check(tmp.length() == expected && hash == model.sha256) {
                "Modello incompleto o danneggiato. Riprova il download."
            }
            context.ensureActive()
            check(tmp.renameTo(File(dir, name))) { "Impossibile salvare il modello." }
        } finally {
            tmp.delete()
        }
    }

    private suspend fun downloadAndExtract() {
        val destination = dir
        val staging = File(destination.parentFile, destination.name + ".part")
        if (staging.exists()) check(staging.deleteRecursively())
        check(staging.mkdirs()) { "Cartella del modello non scrivibile." }
        try {
            val request = Request.Builder().url(modelUrl).build()
            val jobContext = currentCoroutineContext()
            Http.client.newCall(request).readResponse { response ->
                check(response.isSuccessful) { "Download modello fallito (HTTP ${response.code})" }
                val body = checkNotNull(response.body)
                val total = body.contentLength().takeIf { it > 0 } ?: 825_757_593L
                val counting = CountingInputStream(body.byteStream())
                ZipInputStream(counting).use { zip ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        jobContext.ensureActive()
                        val entry = zip.nextEntry ?: break
                        val name = entryMap.entries.firstOrNull { entry.name.endsWith(it.key) }?.value ?: continue
                        val expected = model.requiredSizes.getValue(name)
                        val file = File(staging, name)
                        check(file.createNewFile()) { "File duplicato nel pacchetto" }
                        file.outputStream().use { output ->
                            var written = 0L
                            while (true) {
                                jobContext.ensureActive()
                                val count = zip.read(buffer)
                                if (count < 0) break
                                written += count
                                check(written <= expected) { "Dimensione inattesa del modello" }
                                output.write(buffer, 0, count)
                                _state.value = State.Downloading(counting.count, total)
                            }
                        }
                    }
                }
            }
            _state.value = State.Extracting
            for (name in listOf("encoder.onnx", "decoder.onnx")) {
                context.assets.open("whisper/model/$name").use { input ->
                    File(staging, name).outputStream().use { input.copyTo(it) }
                }
            }
            check(model.requiredSizes.all { (name, size) -> File(staging, name).length() == size }) {
                "Pacchetto Whisper incompleto o danneggiato"
            }
            jobContext.ensureActive()
            if (destination.exists()) check(destination.deleteRecursively())
            check(staging.renameTo(destination)) { "Impossibile salvare il modello." }
        } finally {
            staging.deleteRecursively()
        }
    }

    private class CountingInputStream(private val delegate: InputStream) : InputStream() {
        var count: Long = 0L
            private set

        override fun read(): Int = delegate.read().also { if (it >= 0) count++ }

        override fun read(b: ByteArray, off: Int, len: Int): Int =
            delegate.read(b, off, len).also { if (it > 0) count += it }

        override fun close() = delegate.close()
    }

    companion object {
        private const val TAG = "StudioWhisper"
    }
}
