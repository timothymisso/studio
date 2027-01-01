package it.studio2.data

import it.studio2.ai.Chat
import java.time.LocalDate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class Review(val topic: String, val first: Int, val last: Int,
                  val due: Long, val step: Int = 0, val state: String = "Da ripetere")

class Reviews(private val settings: SettingsRepository) {
    private val lock = Mutex()
    companion object {
        internal fun key(id: String) = "oral_reviews_$id"
    }

    suspend fun read(id: String): List<Review> {
        val raw = settings.get(key(id), "[]")
        return try {
            Json.decodeFromString<List<Review>>(raw).sortedBy { it.due }
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
    }

    suspend fun update(id: String, first: Int, last: Int, result: Chat.Evaluation) = lock.withLock {
        val today = LocalDate.now().toEpochDay()
        val entries = read(id).associateBy { it.topic.lowercase() to (it.first to it.last) }.toMutableMap()
        fun record(topics: List<String>, state: String) {
            for (topic in topics.map { it.trim() }.filter { it.isNotEmpty() }.distinct()) {
                val key = topic.lowercase() to (first to last)
                val old = entries[key]
                if (state == "Corretto" && old != null && old.due > today) continue
                val step = if (state == "Corretto") ((old?.step ?: 0)+1).coerceAtMost(4) else 0
                entries[key] = Review(topic, first, last, today + listOf(0,1,3,7,14)[step], step, state)
            }
        }
        record(result.strengths, "Corretto")
        record(result.incomplete, "Incompleto")
        record(result.weaknesses, "Errato")
        for (conflict in result.conflicts) entries.remove(conflict.trim().lowercase() to (first to last))
        settings.save(key(id), Json.encodeToString(entries.values.toList()))
    }
}
