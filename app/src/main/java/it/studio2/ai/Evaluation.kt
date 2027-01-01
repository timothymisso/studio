package it.studio2.ai

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Valutazione recall — porting di `evaluate_recall` e `check_answer` di ai_client.py.
 * Le risposte LLM vengono validate (chiavi richieste, liste di stringhe,
 * rimozione placeholder tipo "nessuna contraddizione").
 */
object Evaluation {

    @Serializable
    data class RecallResult(
        val score: Int = 0,
        val summary: String = "",
        val correct: List<String> = emptyList(),
        val missing: List<String> = emptyList(),
        val conflicts: List<String> = emptyList(),
        val inaccurate: List<String> = emptyList(),
        val suggestions: List<String> = emptyList(),
        val time_feedback: String? = null,
    )

    suspend fun evaluateRecall(
        client: AiClient,
        referenceText: String,
        userRecall: String,
        weakPoints: List<String>? = null,
        timeSeconds: Int? = null,
    ): RecallResult {
        val prompt = Prompts.evaluateRecallPrompt(referenceText, userRecall, weakPoints, timeSeconds) + """
            Per ciascun fatto usa una sola categoria. Se lo studente ha dato un valore errato,
            metti il fatto solo in inaccurate. Non ripeterlo in missing, neppure riformulato.
            Conta ogni errore una sola volta. In missing metti solo concetti importanti del tutto
            assenti, accorpati per argomento, al massimo cinque. Da una risposta breve ricava
            una sintesi dei nuclei da ripassare, non una lista di ogni frase omessa.
            Aggiungi al JSON conflicts (lista di stringhe). Se lo studente contesta un dato
            o trovi un possibile errore nella fonte, isola la discordanza solo in conflicts.
            Non penalizzarla né inserirla in missing o inaccurate. Se assente usa [].
        """
        val raw = client.callLlm(prompt)
        val result = JsonUtil.parseLenient<RecallResult>(raw)
            ?: throw AiClient.AiException("Il modello ha risposto in un formato non valido. Riprova.")

        // Pulizia placeholder: rimuove voci tipo "Nessuna inaccurtezza" da inaccurate
        val cleanedInaccurate = result.inaccurate.filter { item ->
            !Regex(
                """^(?:nessuna|non\s+(?:ci\s+sono|sono\s+presenti)).*(?:contraddizion|inesattezz|errore|imprecision)""",
                RegexOption.IGNORE_CASE,
            ).containsMatchIn(item)
        }
        return result.copy(
            score = result.score.coerceIn(0, 100),
            inaccurate = cleanedInaccurate,
        )
    }

}
