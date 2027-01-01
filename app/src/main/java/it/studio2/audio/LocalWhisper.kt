package it.studio2.audio

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.qnnpluginep.getEpName
import ai.onnxruntime.qnnpluginep.getLibraryPath
import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jtransforms.fft.DoubleFFT_1D
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.Base64

/** Sessione locale condivisa. Carica solo il motore selezionato e serializza l'inferenza. */
object LocalWhisper {

    class LocalWhisperException(message: String, val userMessage: String) : Exception(message)

    private const val TAG = "StudioWhisper"

    // Feature extraction (identica a WhisperFeatureExtractor di HF / whisper.cpp)
    private const val N_FFT = 400
    private const val HOP = 160
    private const val N_MELS = 128
    private const val N_FRAMES = 3000
    private const val N_SAMPLES = 480_000
    private const val N_BINS = N_FFT / 2 + 1

    // Decoder
    private const val MAX_DECODE = 200
    private const val CACHE_LEN = 199
    private const val LAYERS = 4
    private const val HEADS = 20
    private const val HEAD_DIM = 64
    private const val CROSS_LEN = 1500
    private const val SELF_LEN = 199
    private const val MASK_NEG = -100f
    private const val MAX_PROMPT_TOKENS = 64

    // Token speciali (vocabolario multilingual, base 50257)
    private const val EOT = 50257
    private const val SOT = 50258
    private const val TRANSCRIBE = 50360
    private const val SOT_PREV = 50362
    private const val NO_TIMESTAMPS = 50364
    private const val BASE_VOCAB = 50257
    private const val LANGUAGE_BASE = 50259

    /** Ordine ufficiale di whisper/tokenizer.py (large-v3): 100 lingue. */
    private val LANGUAGES = listOf(
        "en", "zh", "de", "es", "ru", "ko", "fr", "ja", "pt", "tr", "pl", "ca", "nl", "ar", "sv", "it",
        "id", "hi", "fi", "vi", "he", "uk", "el", "ms", "cs", "ro", "da", "hu", "ta", "no", "th", "ur",
        "hr", "bg", "lt", "la", "mi", "ml", "cy", "sk", "te", "fa", "lv", "bn", "sr", "az", "sl", "kn",
        "et", "mk", "br", "eu", "is", "hy", "ne", "mn", "bs", "kk", "sq", "sw", "gl", "mr", "pa", "si",
        "km", "sn", "yo", "so", "af", "oc", "ka", "be", "tg", "sd", "gu", "am", "yi", "lo", "uz", "fo",
        "ht", "ps", "tk", "nn", "mt", "sa", "lb", "my", "bo", "tl", "mg", "as", "tt", "haw", "ln", "ha",
        "ba", "jw", "su", "yue",
    )

    private val mutex = Mutex()

    @Volatile private var appContext: Context? = null
    private var engine: Engine? = null
    private var cpu: CpuWhisper? = null
    @Volatile private var epRegistered = false

    /** Da chiamare una volta all'avvio dell'app (AppContainer). */
    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun isModelReady(model: WhisperModel = WhisperModel.TURBO): Boolean =
        appContext?.let { model.ready(it) } == true

    suspend fun warmUp(model: WhisperModel) = withContext(Dispatchers.IO) {
        val ctx = appContext ?: return@withContext
        mutex.withLock {
            if (!isModelReady(model)) return@withLock
            try {
                prepare(ctx, model)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Inizializzazione anticipata fallita", e)
            } catch (e: LinkageError) {
                Log.w(TAG, "Runtime locale non disponibile", e)
            }
        }
        Unit
    }

    suspend fun transcribe(
        wav: ByteArray,
        prompt: String = "",
        language: String = "it",
        model: WhisperModel = WhisperModel.TURBO,
        preview: Boolean = false,
    ): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            val ctx = appContext ?: throw LocalWhisperException(
                "Whisper locale non inizializzato", "Trascrizione locale non disponibile. Riavvia l'app.",
            )
            if (!isModelReady(model)) {
                throw LocalWhisperException(
                    "Modello Whisper locale mancante",
                    "Modello locale non scaricato. Vai in Impostazioni e scarica Whisper ${model.label}.",
                )
            }
            try {
                prepare(ctx, model)
                val pcm = pcmFromWav(wav)
                when (model) {
                    WhisperModel.BASE, WhisperModel.SMALL -> checkNotNull(cpu).transcribe(pcm, prompt, language, preview)
                    WhisperModel.TURBO -> checkNotNull(engine).transcribe(pcm, prompt, language)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: LocalWhisperException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "Trascrizione locale fallita", e)
                throw LocalWhisperException(
                    e.message ?: "errore sconosciuto",
                    "Errore nella trascrizione locale: ${e.message ?: e.javaClass.simpleName}",
                )
            }
        }
    }

    private fun prepare(context: Context, model: WhisperModel) {
        if (model == WhisperModel.TURBO) {
            releaseCpu()
            if (engine == null) engine = Engine(context)
        } else {
            releaseTurbo()
            val file = File(model.directory(context), model.requiredSizes.keys.single())
            if (cpu?.model != file) {
                releaseCpu()
                cpu = CpuWhisper(file)
            }
        }
    }

    private fun releaseCpu() {
        cpu?.release()
        cpu = null
    }

    private fun releaseTurbo() {
        engine?.release()
        engine = null
    }

    suspend fun release(model: WhisperModel) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (model == WhisperModel.TURBO) releaseTurbo()
            else if (cpu?.model?.name in model.requiredSizes.keys) releaseCpu()
        }
    }

    private fun ensureQnnRegistered(env: OrtEnvironment, context: Context) {
        if (epRegistered) return
        val nativeDir = context.applicationInfo.nativeLibraryDir
        // Librerie DSP vendore + native libs dell'APK (dove stanno le Skel/Stub HTP del pacchetto QNN).
        try {
            android.system.Os.setenv(
                "ADSP_LIBRARY_PATH",
                "$nativeDir;/vendor/dsp;/system/vendor/lib/rfsa/adsp;/system/lib/rfsa/adsp;/dsp",
                true,
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Impossibile impostare ADSP_LIBRARY_PATH", t)
        }
        val epName = getEpName()
        val lib = File(nativeDir, getLibraryPath())
        if (!lib.exists()) {
            throw LocalWhisperException(
                "Provider QNN mancante: ${lib.absolutePath}",
                "Trascrizione locale non disponibile su questo dispositivo (libreria QNN assente).",
            )
        }
        env.registerExecutionProviderLibrary(epName, lib.absolutePath)
        epRegistered = true
    }

    // ── WAV → PCM16 ───────────────────────────────────────────────────

    internal fun pcmFromWav(wav: ByteArray): ShortArray {
        if (wav.size < 44) throw IllegalArgumentException("WAV troppo corto")
        var off = 12
        var dataStart = -1
        var dataLen = 0
        while (off <= wav.size - 8) {
            val id = String(wav, off, 4, Charsets.ISO_8859_1)
            val size = leInt(wav, off + 4)
            require(size in 0..(wav.size - off - 8)) { "Dimensione chunk WAV non valida" }
            if (id == "data") {
                dataStart = off + 8
                dataLen = size
                break
            }
            off += 8 + size + (size and 1)
        }
        if (dataStart < 0 || dataLen <= 0) throw IllegalArgumentException("Chunk WAV 'data' non trovato")
        val n = dataLen / 2
        val out = ShortArray(n)
        for (i in 0 until n) {
            val lo = wav[dataStart + 2 * i].toInt() and 0xFF
            val hi = wav[dataStart + 2 * i + 1].toInt()
            out[i] = ((hi shl 8) or lo).toShort()
        }
        return out
    }

    private fun leInt(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or
            ((b[off + 3].toInt() and 0xFF) shl 24)

    private class Engine(context: Context) {
        private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
        private val encoder: OrtSession
        private val decoder: OrtSession
        private val melFilters: FloatArray
        private val tokenizer: Tokenizer
        private val options: OrtSession.SessionOptions
        private val window = DoubleArray(N_FFT) { 0.5 * (1.0 - kotlin.math.cos(2.0 * Math.PI * it / N_FFT)) }
        private val fft = DoubleFFT_1D(N_FFT.toLong())

        init {
            ensureQnnRegistered(env, context)
            val nativeDir = context.applicationInfo.nativeLibraryDir

            val devices = env.epDevices.filter { it.epName == getEpName() }
            if (devices.isEmpty()) {
                throw LocalWhisperException(
                    "Dispositivo QNN non trovato",
                    "Trascrizione locale non disponibile su questo dispositivo (serve uno Snapdragon con NPU QNN).",
                )
            }
            melFilters = loadMelFilters(context)
            tokenizer = loadTokenizer(context)
            val dir = WhisperModel.TURBO.directory(context)
            options = OrtSession.SessionOptions()
            try {
                options.addExecutionProvider(
                    devices,
                    mapOf(
                        "backend_path" to File(nativeDir, "libQnnHtp.so").absolutePath,
                        "htp_performance_mode" to "balanced",
                        "qnn_context_priority" to "high",
                        "htp_graph_finalization_optimization_mode" to "3",
                        // Snapdragon 8 Elite (Galaxy S25 Ultra): SoC model 69, HTP v79
                        // (valori presi da metadata.json del pacchetto Qualcomm).
                        "soc_model" to "69",
                        "htp_arch" to "79",
                        "enable_htp_fp16_precision" to "0",
                        "offload_graph_io_quantization" to "0",
                    ),
                )
                encoder = createSession(dir, "encoder")
                try {
                    decoder = createSession(dir, "decoder")
                } catch (failure: Throwable) {
                    encoder.close()
                    throw failure
                }
            } catch (failure: Throwable) {
                options.close()
                throw failure
            }
        }

        private fun createSession(dir: File, name: String): OrtSession = try {
            env.createSession(File(dir, "$name.onnx").absolutePath, options)
        } catch (e: Exception) {
            throw LocalWhisperException(
                "Creazione sessione $name fallita: ${e.message}",
                "Whisper locale non disponibile: inizializzazione NPU fallita (${e.message ?: "errore"}).",
            )
        }

        fun release() {
            try {
                decoder.close()
            } finally {
                try {
                    encoder.close()
                } finally {
                    options.close()
                }
            }
        }

        suspend fun transcribe(pcm: ShortArray, prompt: String, language: String): String {
            if (pcm.size <= N_SAMPLES) {
                return runModel(computeMel(pcm), prompt, language)
            }
            // Whisper lavora su finestre di 30 s: audio più lunghi vengono divisi in
            // blocchi e concatenati (il prompt iniziale vale solo per il primo blocco).
            val out = StringBuilder()
            var start = 0
            while (start < pcm.size) {
                val end = minOf(start + N_SAMPLES, pcm.size)
                val chunk = pcm.copyOfRange(start, end)
                val text = runModel(computeMel(chunk), if (start == 0) prompt else "", language)
                if (text.isNotBlank()) {
                    if (out.isNotEmpty()) out.append(' ')
                    out.append(text)
                }
                start = end
            }
            return out.toString()
        }

        // ── Esecuzione encoder + decoder ──────────────────────────────────

        private suspend fun runModel(mel: FloatArray, prompt: String, language: String): String {
            currentCoroutineContext().ensureActive()
            val kCrossShape = longArrayOf(HEADS.toLong(), 1, HEAD_DIM.toLong(), CROSS_LEN.toLong())
            val vCrossShape = longArrayOf(HEADS.toLong(), 1, CROSS_LEN.toLong(), HEAD_DIM.toLong())
            val kSelfShape = longArrayOf(HEADS.toLong(), 1, HEAD_DIM.toLong(), SELF_LEN.toLong())
            val vSelfShape = longArrayOf(HEADS.toLong(), 1, SELF_LEN.toLong(), HEAD_DIM.toLong())

            // Le sessioni sono serializzate dal mutex. Gli stessi buffer diretti
            // restano validi per tutta la decodifica di questa finestra.
            val inputs = mutableMapOf<String, OnnxTensor>()
            try {
                OnnxTensor.createTensor(
                    env, FloatBuffer.wrap(mel), longArrayOf(1, N_MELS.toLong(), N_FRAMES.toLong()),
                ).use { input ->
                    encoder.run(mapOf("input_features" to input)).use { result ->
                        for (layer in 0 until LAYERS) {
                            for ((key, shape) in listOf("k" to kCrossShape, "v" to vCrossShape)) {
                                val name = "${key}_cache_cross_$layer"
                                val buffer = outputBytes(result, name)
                                inputs[name] = OnnxTensor.createTensor(env, buffer, shape, OnnxJavaType.UINT8)
                            }
                        }
                    }
                }

                val self = mutableMapOf<String, ByteBuffer>()
                val zeros = ByteArray(HEADS * HEAD_DIM * SELF_LEN) { 128.toByte() }
                for (layer in 0 until LAYERS) {
                    for ((key, shape) in listOf("k" to kSelfShape, "v" to vSelfShape)) {
                        val name = "${key}_cache_self_$layer"
                        val buffer = ByteBuffer.allocateDirect(zeros.size).order(ByteOrder.nativeOrder())
                        buffer.put(zeros)
                        buffer.rewind()
                        self["${name}_out"] = buffer
                        inputs["${name}_in"] = OnnxTensor.createTensor(env, buffer, shape, OnnxJavaType.UINT8)
                    }
                }

                val prefix = buildPrefix(tokenizer, prompt, language)
                val feed = ArrayList<Long>(CACHE_LEN)
                feed.addAll(prefix)
                val generated = ArrayList<Long>(CACHE_LEN)

                val attention = ByteBuffer.allocateDirect(MAX_DECODE * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
                attention.put(FloatArray(MAX_DECODE) { MASK_NEG })
                attention.rewind()
                val token = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).asIntBuffer()
                val position = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).asIntBuffer()
                inputs["input_ids"] = OnnxTensor.createTensor(env, token, longArrayOf(1, 1))
                inputs["position_ids"] = OnnxTensor.createTensor(env, position, longArrayOf(1))
                inputs["attention_mask"] = OnnxTensor.createTensor(env, attention, longArrayOf(1, 1, 1, MAX_DECODE.toLong()))

                var step = 0
                while (step < CACHE_LEN) {
                    currentCoroutineContext().ensureActive()
                    attention.put(MAX_DECODE - 1 - step, 0f)
                    token.put(0, feed[step].toInt())
                    position.put(0, step)
                    val predicted = decoder.run(inputs).use { result ->
                        for ((name, buffer) in self) {
                            val output = outputBytes(result, name)
                            check(output.remaining() == buffer.capacity()) { "Cache Whisper non valida" }
                            buffer.rewind()
                            buffer.put(output)
                            buffer.rewind()
                        }
                        if (step >= prefix.size - 1) argmax(result, "logits") else -1
                    }

                    if (predicted >= 0) {
                        if (predicted == EOT) break
                        generated.add(predicted.toLong())
                        if (prefix.size + generated.size >= CACHE_LEN) break
                        feed.add(predicted.toLong())
                    }
                    step++
                }
                return tokenizer.decode(generated)
            } finally {
                inputs.values.forEach { it.close() }
            }
        }

        private fun outputBytes(result: OrtSession.Result, name: String): ByteBuffer {
            val tensor = result.get(name).orElseThrow { IllegalStateException("Output $name mancante") } as OnnxTensor
            return tensor.byteBuffer.also { it.rewind() }
        }

        private fun argmax(res: OrtSession.Result, name: String): Int {
            val t = res.get(name).orElseThrow { IllegalStateException("Output $name mancante") } as OnnxTensor
            val fb = t.floatBuffer
            fb.rewind()
            var best = 0
            var bestVal = -Float.MAX_VALUE
            var i = 0
            while (fb.hasRemaining()) {
                val v = fb.get()
                if (v > bestVal) {
                    bestVal = v
                    best = i
                }
                i++
            }
            return best
        }

        // ── Mel spettrogramma (fedele a WhisperFeatureExtractor) ──────────

        private fun computeMel(pcm: ShortArray): FloatArray {
            val samples = FloatArray(N_SAMPLES)
            val n = minOf(pcm.size, N_SAMPLES)
            for (i in 0 until n) samples[i] = pcm[i] / 32768f

            // Pad riflesso di 200 campioni a sinistra e a destra (torch.stft center=True, reflect)
            val padded = FloatArray(N_SAMPLES + 2 * (N_FFT / 2))
            for (p in padded.indices) {
                val i = p - N_FFT / 2
                padded[p] = when {
                    i < 0 -> samples[-i]
                    i >= N_SAMPLES -> samples[N_SAMPLES - 2 - (i - N_SAMPLES)]
                    else -> samples[i]
                }
            }

            val buf = DoubleArray(N_FFT)
            val power = FloatArray(N_BINS)
            val mel = FloatArray(N_MELS * N_FRAMES)

            for (t in 0 until N_FRAMES) {
                val start = t * HOP
                for (i in 0 until N_FFT) buf[i] = padded[start + i] * window[i]
                fft.realForward(buf)
                power[0] = (buf[0] * buf[0]).toFloat()
                power[N_FFT / 2] = (buf[1] * buf[1]).toFloat()
                for (k in 1 until N_FFT / 2) {
                    val re = buf[2 * k]
                    val im = buf[2 * k + 1]
                    power[k] = (re * re + im * im).toFloat()
                }
                for (m in 0 until N_MELS) {
                    var s = 0f
                    val base = m * N_BINS
                    for (b in 0 until N_BINS) s += melFilters[base + b] * power[b]
                    mel[m * N_FRAMES + t] = s
                }
            }

            // log10, clamp al max-8, normalizzazione (x+4)/4
            var maxLog = -1e30f
            for (i in mel.indices) {
                val v = kotlin.math.log10(mel[i].coerceAtLeast(1e-10f)).toFloat()
                mel[i] = v
                if (v > maxLog) maxLog = v
            }
            val floor = maxLog - 8f
            for (i in mel.indices) {
                val v = if (mel[i] < floor) floor else mel[i]
                mel[i] = (v + 4f) / 4f
            }
            return mel
        }

        // ── Prompt per il decoder ─────────────────────────────────────────

        private fun buildPrefix(tokenizer: Tokenizer, prompt: String, language: String): List<Long> {
            val out = ArrayList<Long>(MAX_PROMPT_TOKENS + 8)
            val langIdx = LANGUAGES.indexOf(language).let { if (it >= 0) it else LANGUAGES.indexOf("it") }
            val langToken = LANGUAGE_BASE + langIdx

            val p = prompt.trim()
            if (p.isNotEmpty()) {
                // Come in Whisper: il prompt è preceduto da uno spazio e si tengono
                // i token più recenti (l'ultima parte del contesto).
                val promptIds = tokenizer.encode(" $p").takeLast(MAX_PROMPT_TOKENS)
                if (promptIds.isNotEmpty()) {
                    out.add(SOT_PREV.toLong())
                    for (id in promptIds) out.add(id.toLong())
                }
            }
            out.add(SOT.toLong())
            out.add(langToken.toLong())
            out.add(TRANSCRIBE.toLong())
            out.add(NO_TIMESTAMPS.toLong())
            return out
        }
    }

    // ── Asset: filtri mel + tokenizer ─────────────────────────────────────

    private fun loadMelFilters(context: Context): FloatArray {
        val bytes = context.assets.open("whisper/mel_128.bin").use { it.readBytes() }
        val expected = N_MELS * N_BINS * 4
        if (bytes.size != expected) throw IllegalStateException("mel_128.bin inatteso (${bytes.size} byte)")
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val out = FloatArray(N_MELS * N_BINS)
        bb.asFloatBuffer().get(out)
        return out
    }

    private fun loadTokenizer(context: Context): Tokenizer {
        val byRank = HashMap<String, Int>(60_000)
        val bytesById = arrayOfNulls<ByteArray>(BASE_VOCAB)
        context.assets.open("whisper/multilingual.tiktoken").bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (line in lines) {
                if (line.isBlank()) continue
                val sp = line.indexOf(' ')
                if (sp <= 0) continue
                val rawToken = line.substring(0, sp)
                // Il token 50256 (endoftext) nel file tiktoken è codificato come "=" (bytes vuoti).
                val bytes = if (rawToken == "=") ByteArray(0) else Base64.getDecoder().decode(rawToken)
                val rank = line.substring(sp + 1).trim().toIntOrNull() ?: continue
                byRank[String(bytes, Charsets.ISO_8859_1)] = rank
                if (rank in 0 until BASE_VOCAB) bytesById[rank] = bytes
            }
        }
        if (byRank.size < BASE_VOCAB) throw IllegalStateException("Tokenizer multilingual incompleto")
        return Tokenizer(byRank, bytesById)
    }

    private class Tokenizer(
        private val byRank: Map<String, Int>,
        private val bytesById: Array<ByteArray?>,
    ) {
        private val pattern = Regex(
            "'(?:[sdmt]|ll|ve|re)| ?\\p{L}+| ?\\p{N}+| ?[^\\s\\p{L}\\p{N}]+|\\s+(?!\\S)|\\s+",
        )

        private fun byteStr(b: Byte): String = String(charArrayOf((b.toInt() and 0xFF).toChar()))

        fun encode(text: String): List<Int> {
            val out = ArrayList<Int>()
            for (match in pattern.findAll(text)) {
                val bytes = match.value.toByteArray(Charsets.UTF_8)
                if (bytes.isEmpty()) continue
                var parts = ArrayList<String>(bytes.size)
                for (b in bytes) parts.add(byteStr(b))
                while (parts.size > 1) {
                    var bestIdx = -1
                    var bestRank = Int.MAX_VALUE
                    for (i in 0 until parts.size - 1) {
                        val merged = parts[i] + parts[i + 1]
                        val r = byRank[merged] ?: continue
                        if (r < bestRank) {
                            bestRank = r
                            bestIdx = i
                        }
                    }
                    if (bestIdx < 0) break
                    val next = ArrayList<String>(parts.size - 1)
                    var i = 0
                    while (i < parts.size) {
                        if (i == bestIdx) {
                            next.add(parts[i] + parts[i + 1])
                            i += 2
                        } else {
                            next.add(parts[i])
                            i++
                        }
                    }
                    parts = next
                }
                for (p in parts) byRank[p]?.let { out.add(it) }
            }
            return out
        }

        fun decode(ids: List<Long>): String {
            val baos = ByteArrayOutputStream()
            for (id in ids) {
                if (id in 0 until BASE_VOCAB) {
                    val b = bytesById[id.toInt()] ?: continue
                    baos.write(b)
                }
            }
            return String(baos.toByteArray(), Charsets.UTF_8).trim()
        }
    }
}
