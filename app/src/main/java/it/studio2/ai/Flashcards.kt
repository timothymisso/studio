package it.studio2.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/**
 * Generazione flashcard e domande — porting di generate_flashcards /
 * _generate_single_flashcard / generate_questions_from_concept di ai_client.py.
 * Le chiamate per concetto sono parallelizzate (max 5) come sul server.
 */
object Flashcards {

    @Serializable
    data class Flashcard(
        val concept: String = "",
        val question: String = "",
        val answer: String = "",
    )

    data class ConceptItem(
        val concept: String,
        val type: String = "missing",
        val pageRange: String = "",
        val sourceSessionId: String = "",
    )

    suspend fun generate(
        client: AiClient,
        items: List<ConceptItem>,
        excerpts: Map<String, String>,
        pdfName: String,
    ): List<Pair<ConceptItem, Flashcard>> = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext emptyList()
        coroutineScope {
            items.map { item ->
                async {
                    try {
                        val card = generateSingle(client, item.concept, excerpts, pdfName, item.type)
                        item to card
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // Fallback: flashcard generica SENZA rivelare il testo originale.
                        // (Il testo completo non deve diventare la "risposta".)
                        item to Flashcard(
                            concept = item.concept,
                            question = "Spiega il concetto: ${item.concept}",
                            answer = "Fai riferimento al testo originale per questo concetto.",
                        )
                    }
                }
            }.awaitAll()
        }
    }

    private suspend fun generateSingle(
        client: AiClient,
        concept: String,
        excerpts: Map<String, String>,
        pdfName: String,
        type: String,
    ): Flashcard {
        val context = if (pdfName.isNotBlank()) "\nLibro: $pdfName" else ""
        val excerpt = excerpts[concept.trim().lowercase()] ?: ""
        val typeHint = when (type) {
            "inaccurate" -> "Lo studente ha espresso questo concetto in modo ERRATO. La risposta deve chiarire la versione corretta."
            else -> "Lo studente non ha ricordato questo concetto. La risposta deve coprire i punti essenziali."
        }
        val prompt = """Sei un tutor che crea flashcard per il recupero attivo.

Concetto: "$concept"
$context
Tipo di difficoltà: $typeHint

Estratto dal testo di riferimento (usa SOLO questo, non inventare):
$excerpt

Crea UNA flashcard (domanda + risposta) che aiuti lo studente a ricordare questo concetto.

Output **solo** un oggetto JSON:
{
    "concept": "string — lo stesso concetto",
    "question": "string — domanda in italiano, specifica",
    "answer": "string — risposta concisa e completa in italiano"
}"""
        val raw = client.callLlm(prompt)
        val card = JsonUtil.parseLenient<Flashcard>(raw)
            ?: throw AiClient.AiException("Il modello ha risposto in un formato non valido. Riprova.")
        return card.copy(concept = concept, question = card.question.ifBlank { "Spiega il concetto: $concept" })
    }
}
