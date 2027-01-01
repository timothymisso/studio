package it.studio2.audio

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import java.io.IOException

/** Gestisce l'anteprima e il risultato finale di una singola dettatura. */
class Dictation {
    private var finalAudio: CompletableDeferred<ByteArray?>? = null
    private var worker: Job? = null

    fun start(scope: CoroutineScope, recorder: VoiceRecorder, key: String,
              model: String = GroqStt.MODEL_AUTO,
              prompt: String = "",
              live: Boolean = false,
              finishOnPause: Boolean = false,
              localModel: WhisperModel? = null,
              language: String = "it",
              onDraft: (String) -> Unit, onStop: () -> Unit,
              onResult: suspend (String, String?) -> Unit): Boolean {
        cancel()
        val useLocal = localModel != null
        val complete = CompletableDeferred<ByteArray?>()
        finalAudio = complete
        val snapshots = Channel<Int>(Channel.CONFLATED)
        val endOnMain: () -> Unit = {
            scope.launch { if (finalAudio === complete) onStop() }
        }
        val snapshot: (Int) -> Unit = { snapshots.trySend(it) }
        val started = recorder.start(
            intervalSeconds = if (useLocal) 1 else 2,
            onSpeechEnd = if (finishOnPause) endOnMain else null,
            onSnapshot = if (live) snapshot else null,
        )
        if (!started) {
            cancel()
            return false
        }
        worker = scope.launch {
            var failureMessage: String? = null
            var draft = ""

            // Ritorna il testo ripulito della trascrizione, o null in caso di errore.
            suspend fun transcribe(wav: ByteArray, transcriptionPrompt: String, preview: Boolean = false): String? {
                val text = try {
                    val raw = if (localModel != null) {
                        LocalWhisper.transcribe(wav, transcriptionPrompt, language, localModel, preview)
                    } else {
                        GroqStt.transcribe(wav, key, model = model, prompt = transcriptionPrompt, language = language)
                    }
                    SttFilters.clean(raw)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: GroqStt.GroqException) {
                    failureMessage = e.userMessage
                    android.util.Log.e("StudioGroq", e.message ?: "Groq request failed")
                    return null
                } catch (e: LocalWhisper.LocalWhisperException) {
                    failureMessage = e.userMessage
                    android.util.Log.e("StudioWhisper", e.message ?: "Whisper locale fallito")
                    return null
                } catch (e: IOException) {
                    failureMessage = if (useLocal) {
                        "Errore nella trascrizione locale (${e.javaClass.simpleName})."
                    } else {
                        "Connessione a Groq non riuscita (${e.javaClass.simpleName}). Controlla la rete e riprova."
                    }
                    android.util.Log.e("StudioGroq", failureMessage, e)
                    return null
                } catch (e: Exception) {
                    failureMessage = if (useLocal) {
                        "Errore durante la trascrizione locale (${e.javaClass.simpleName})."
                    } else {
                        "Errore durante la trascrizione Groq (${e.javaClass.simpleName})."
                    }
                    android.util.Log.e("StudioGroq", failureMessage, e)
                    return null
                }
                return text
            }

            val preview = if (live) launch {
                if (localModel != null) LocalWhisper.warmUp(localModel)
                val previewPrompt = if (useLocal && prompt.length > 96) {
                    prompt.take(96).substringBeforeLast(' ')
                } else prompt
                val window = 12 * VoiceRecorder.BYTES_PER_SECOND
                var start = 0
                var committed = ""
                for (available in snapshots) {
                    // Recupera anche una finestra intera se il decoder è rimasto indietro.
                    while (available - start >= VoiceRecorder.BYTES_PER_SECOND && !complete.isCompleted) {
                        val end = minOf(available, start + window)
                        val wav = recorder.previewWav(start, end)
                        val text = transcribe(wav, previewPrompt, preview = true) ?: break
                        if (complete.isCompleted) break
                        val stripped = SttFilters.stripStopCommand(text)
                        if (stripped.isNotBlank()) {
                            draft = "$committed $stripped".trim()
                            onDraft(draft)
                        }
                        if (stripped != text) {
                            onStop()
                            break
                        }
                        if (end - start < window) break
                        committed = draft
                        start = end
                    }
                }
            } else null

            val wav = complete.await()
            preview?.cancelAndJoin()
            snapshots.cancel()
            // Solo un errore sull'audio finale deve bloccare la consegna del risultato.
            failureMessage = null
            val text = wav?.let { transcribe(it, prompt) }
            val result = text?.let(SttFilters::stripStopCommand) ?: draft
            onResult(result, failureMessage)
        }
        return true
    }

    fun finish(recorder: VoiceRecorder) {
        val complete = finalAudio ?: return
        finalAudio = null
        complete.complete(recorder.stop())
    }

    fun cancel() {
        worker?.cancel()
        worker = null
        finalAudio = null
    }
}
