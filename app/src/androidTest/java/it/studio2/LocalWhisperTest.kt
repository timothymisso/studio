package it.studio2

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import it.studio2.ai.AiClient
import it.studio2.ai.SttCorrection
import it.studio2.audio.LocalWhisper
import it.studio2.audio.WhisperModel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalWhisperTest {
    private val instr = InstrumentationRegistry.getInstrumentation()

    private fun initEngine() {
        LocalWhisper.init(instr.targetContext)
        assumeTrue("Modello Whisper locale non scaricato sul dispositivo", LocalWhisper.isModelReady())
    }

    @Test
    fun transcribeJfk() {
        initEngine()
        val wav = instr.context.assets.open("jfk16k.wav").use { it.readBytes() }
        val t0 = System.currentTimeMillis()
        val text = runBlocking { LocalWhisper.transcribe(wav, prompt = "", language = "en") }
        Log.i("StudioWhisper", "TEST_RESULT(${System.currentTimeMillis() - t0}ms): $text")
        assertTrue(text.contains("country", ignoreCase = true))
    }

    /** Oltre i 30 s: Whisper lavora a finestre, il codice deve concatenare i blocchi. */
    @Test
    fun transcribeLongAudio() {
        initEngine()
        val wav = instr.context.assets.open("jfk16k.wav").use { it.readBytes() }
        val longWav = repeatWav(wav, 3)
        val t0 = System.currentTimeMillis()
        val text = runBlocking { LocalWhisper.transcribe(longWav, prompt = "", language = "en") }
        Log.i("StudioWhisper", "TEST_LONG(${System.currentTimeMillis() - t0}ms): $text")
        val count = Regex("country", RegexOption.IGNORE_CASE).findAll(text).count()
        assertTrue("Attese almeno 2 occorrenze, trovate $count: $text", count >= 2)
    }


    /** File audio fornito dall'utente (italiano, 38 s): verifica end-to-end con language=it. */
    @Test
    fun transcribeSampleIt() {
        initEngine()
        val wav = instr.context.assets.open("sample_it.wav").use { it.readBytes() }
        val t0 = System.currentTimeMillis()
        val text = runBlocking { LocalWhisper.transcribe(wav, prompt = "", language = "it") }
        Log.i("StudioWhisper", "TEST_SAMPLE(${System.currentTimeMillis() - t0}ms): $text")
        assertTrue(text.isNotBlank())
    }

    @Test
    fun transcribeItalianWithPdfContext() {
        initEngine()
        val wav = instr.context.assets.open("sample_it.wav").use { it.readBytes() }
        val prompt = it.studio2.audio.SttPrompt.clamp(
            "Anatomia umana. Artrologia, articolazioni fibrose e sinoviali. ".repeat(15)
        )
        val text = runBlocking { LocalWhisper.transcribe(wav, prompt = prompt, language = "it") }
        val clean = it.studio2.audio.SttFilters.clean(text)
        assertTrue(clean, clean.contains("articolazioni", ignoreCase = true))
        assertTrue(clean, clean.contains("strutturale", ignoreCase = true))
        assertTrue(clean, clean.contains("fibrose", ignoreCase = true))
    }

    @Test
    fun correctTechnicalTermsAndPreserveOralAnswerOffline() {
        val text = "Non sono cavi articolari."
        val reference = "I capi articolari."
        val proposal = SttCorrection.validate(text, reference, listOf(
            SttCorrection.Edit("cavi", "capi"),
            SttCorrection.Edit("Non sono", "sono"),
        ))
        assertTrue(proposal.revised == "Non sono capi articolari.")
        val offline = AiClient(getSelectedProvider = { null })
        runBlocking {
            val oral = SttCorrection.correct(offline, text, reference, 1)
            assertTrue(oral.revised == text)
            val study = SttCorrection.correct(offline, text, reference, 1, allowLocalEdits = true)
            assertTrue(study.original == text && study.revised == "Non sono capi articolari.")
            assertTrue(study.edits.single() == SttCorrection.Edit("cavi", "capi"))
        }
    }

    @Test
    fun transcribeItalianOnBase() = checkItalianOnCpu(WhisperModel.BASE)

    @Test
    fun transcribeItalianOnSmall() = checkItalianOnCpu(WhisperModel.SMALL)

    private fun checkItalianOnCpu(model: WhisperModel) {
        LocalWhisper.init(instr.targetContext)
        assumeTrue("Scarica Whisper ${model.label} per il test CPU", LocalWhisper.isModelReady(model))
        val wav = instr.context.assets.open("sample_it.wav").use { it.readBytes() }
        val topic = "Anatomia delle articolazioni. Artrologia, sindesmologia. Criterio strutturale e funzionale, " +
            "capi articolari. Articolazioni fibrose, cartilaginee e sinoviali. Sinfibrosi."
        val text = runBlocking {
            LocalWhisper.warmUp(model)
            val firstSeconds = repeatWav(wav, times = 1, maxBytes = 3 * 32000)
            val draft = LocalWhisper.transcribe(firstSeconds, prompt = topic.take(96), model = model, preview = true)
            assertTrue("Anteprima ${model.label} vuota", draft.isNotBlank())
            LocalWhisper.transcribe(wav, prompt = topic, model = model)
        }
        Log.i("StudioWhisper", "TEST_CPU ${model.label}: $text")
        assertTrue(text, text.contains("articolazioni", ignoreCase = true))
        assertTrue(text, text.contains("classificate", ignoreCase = true))
        assertTrue(text, text.contains("fibrose", ignoreCase = true))
    }

    @Test
    fun finishAfterCancelledCpuPreview() {
        LocalWhisper.init(instr.targetContext)
        assumeTrue(LocalWhisper.isModelReady(WhisperModel.BASE))
        val wav = instr.context.assets.open("jfk16k.wav").use { it.readBytes() }
        runBlocking {
            LocalWhisper.warmUp(WhisperModel.BASE)
            val preview = launch {
                LocalWhisper.transcribe(wav, language = "en", model = WhisperModel.BASE, preview = true)
            }
            delay(150)
            preview.cancelAndJoin()
            val text = LocalWhisper.transcribe(wav, language = "en", model = WhisperModel.BASE)
            assertTrue(text, text.contains("country", ignoreCase = true))
            if (LocalWhisper.isModelReady(WhisperModel.TURBO)) {
                val turbo = LocalWhisper.transcribe(wav, language = "en", model = WhisperModel.TURBO)
                assertTrue(turbo, turbo.contains("country", ignoreCase = true))
            }
        }
    }

    private fun repeatWav(wav: ByteArray, times: Int, maxBytes: Int = Int.MAX_VALUE): ByteArray {
        var off = 12
        var dataStart = -1
        var dataLen = 0
        while (off + 8 <= wav.size) {
            val id = String(wav, off, 4, Charsets.ISO_8859_1)
            val size = (wav[off + 4].toInt() and 0xFF) or
                ((wav[off + 5].toInt() and 0xFF) shl 8) or
                ((wav[off + 6].toInt() and 0xFF) shl 16) or
                ((wav[off + 7].toInt() and 0xFF) shl 24)
            if (id == "data") {
                dataStart = off + 8
                dataLen = minOf(size, wav.size - dataStart, maxBytes)
                break
            }
            off += 8 + size + (size and 1)
        }
        require(dataStart >= 0 && dataLen > 0) { "WAV senza chunk data" }
        val header = wav.copyOfRange(0, dataStart)
        val out = ByteArray(header.size + dataLen * times)
        header.copyInto(out)
        val newSize = dataLen * times
        out[4] = ((header.size + newSize - 8) and 0xFF).toByte()
        out[5] = (((header.size + newSize - 8) shr 8) and 0xFF).toByte()
        out[6] = (((header.size + newSize - 8) shr 16) and 0xFF).toByte()
        out[7] = (((header.size + newSize - 8) shr 24) and 0xFF).toByte()
        val ds = dataStart - 8
        out[ds + 4] = (newSize and 0xFF).toByte()
        out[ds + 5] = ((newSize shr 8) and 0xFF).toByte()
        out[ds + 6] = ((newSize shr 16) and 0xFF).toByte()
        out[ds + 7] = ((newSize shr 24) and 0xFF).toByte()
        for (i in 0 until times) wav.copyInto(out, dataStart + i * dataLen, dataStart, dataStart + dataLen)
        return out
    }
}
