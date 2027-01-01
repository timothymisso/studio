package it.studio2.audio

import android.content.Context
import android.util.Log
import it.studio2.net.Http
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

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
        if (job?.isActive == true) return
        _state.value = if (modelReady()) State.Ready else State.Idle
    }

    fun download(scope: CoroutineScope) {
        if (job?.isActive == true) return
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
                Log.e(TAG, "Download modello Whisper locale fallito", e)
                _state.value = State.Error(e.message ?: "Download non riuscito")
            }
        }
    }

    fun delete() {
        if (job?.isActive == true) return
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
        val digest = MessageDigest.getInstance("SHA-256")
        _state.value = State.Downloading(0, expected)
        try {
            Http.client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                check(response.isSuccessful) { "Download fallito (HTTP ${response.code})." }
                val input = checkNotNull(response.body).byteStream()
                val buffer = ByteArray(128 * 1024)
                var total = 0L
                tmp.outputStream().buffered().use { output ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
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
            check(tmp.renameTo(File(dir, name))) { "Impossibile salvare il modello." }
        } finally {
            tmp.delete()
        }
    }

    private fun downloadAndExtract() {
        val dir = dir
        val tmpDir = File(dir, ".tmp")
        if (dir.exists()) dir.deleteRecursively()
        tmpDir.mkdirs()
        if (!tmpDir.isDirectory) throw IllegalStateException("Spazio insufficiente o cartella non scrivibile")

        val request = Request.Builder().url(modelUrl).build()
        Http.client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Download modello fallito (HTTP ${resp.code})")
            }
            val body = resp.body ?: throw IllegalStateException("Risposta vuota dal server")
            val total = body.contentLength().takeIf { it > 0 } ?: 825_757_593L
            val counting = CountingInputStream(body.byteStream())
            ZipInputStream(counting).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val localName = entryMap.entries.firstOrNull { entry.name.endsWith(it.key) }?.value
                    if (localName == null) {
                        // Entry non necessaria: ZipInputStream salta i dati al successivo nextEntry.
                        _state.value = State.Downloading(counting.count, total)
                        continue
                    }
                    _state.value = State.Extracting
                    val out = File(tmpDir, localName)
                    out.outputStream().use { os -> zip.copyTo(os, 256 * 1024) }
                    val expected = model.requiredSizes[localName] ?: 0L
                    if (expected > 0 && out.length() != expected) {
                        throw IllegalStateException("File \"$localName\" corrotto o incompleto (${out.length()} byte)")
                    }
                    out.renameTo(File(dir, localName))
                    _state.value = State.Downloading(counting.count, total)
                }
            }
        }
        // Wrapper ONNX con I/O float, presi dagli asset dell'APK.
        for (name in listOf("encoder.onnx", "decoder.onnx")) {
            context.assets.open("whisper/model/$name").use { ins ->
                File(dir, name).outputStream().use { os -> ins.copyTo(os, 64 * 1024) }
            }
        }
        tmpDir.deleteRecursively()
        if (!modelReady()) {
            throw IllegalStateException("Il pacchetto scaricato non contiene i file attesi")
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
