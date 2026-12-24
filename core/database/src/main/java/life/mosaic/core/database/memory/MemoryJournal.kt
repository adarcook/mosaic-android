package life.mosaic.core.database.memory

import android.content.Context
import androidx.room.withTransaction
import life.mosaic.core.database.MemoryEntity
import life.mosaic.core.database.MemoryTranscriptEntity
import life.mosaic.core.database.MosaicDatabase
import java.util.UUID

/** Room is authoritative for source transcripts and all memory revisions. */
class MemoryJournal(context: Context) {
    private val database = MosaicDatabase.get(context)
    private val dao = database.memoryDao()

    suspend fun captureTranscript(text: String, source: String, at: Long): String {
        require(text.isNotBlank())
        val id = UUID.randomUUID().toString()
        dao.insertTranscript(MemoryTranscriptEntity(id, text, at, source, "archive", null))
        return id
    }

    suspend fun store(transcriptId: String, content: String, candidate: Boolean = false) {
        val value = content.trim()
        require(value.isNotEmpty())
        database.withTransaction {
            check(dao.decide(transcriptId, if (candidate) "candidate" else "store") == 1)
            val now = System.currentTimeMillis()
            dao.insertMemory(MemoryEntity(UUID.randomUUID().toString(), transcriptId, value,
                if (candidate) "user_marked_inference" else "user_confirmed",
                if (candidate) 0.5 else 1.0, if (candidate) "candidate" else "active", now, now, null))
        }
    }

    suspend fun revise(memoryId: String, content: String, correctionTranscriptId: String? = null) {
        val value = content.trim()
        require(value.isNotEmpty())
        database.withTransaction {
            val previous = checkNotNull(dao.memory(memoryId))
            val now = System.currentTimeMillis()
            check(dao.supersede(memoryId, now) == 1)
            if (correctionTranscriptId != null) check(dao.decide(correctionTranscriptId, "update") == 1)
            val sourceId = correctionTranscriptId ?: UUID.randomUUID().toString().also { id ->
                dao.insertTranscript(MemoryTranscriptEntity(id, value, now, "user_edit", "update", null))
            }
            dao.insertMemory(MemoryEntity(UUID.randomUUID().toString(), sourceId, value,
                "user_confirmed", 1.0, "active", now, now, previous.id))
        }
    }

    suspend fun discard(transcriptId: String) = dao.deleteUnlinkedTranscript(transcriptId) == 1

    suspend fun forget(memoryId: String) {
        database.withTransaction {
            val current = checkNotNull(dao.memory(memoryId))
            check(current.status == "active" || current.status == "candidate")
            var revision: MemoryEntity? = current
            while (revision != null) {
                dao.deleteMemory(revision.id)
                revision = revision.supersedesId?.let { dao.memory(it) }
            }
        }
    }

    suspend fun memories() = dao.memories()
    suspend fun transcripts() = dao.transcripts()

    /** Returns exact, user-confirmed records at the highest matching score. */
    suspend fun retrieve(query: String): List<MemoryEntity> {
        val terms = terms(query)
        if (terms.isEmpty()) return emptyList()
        val matches = dao.confirmedMemories().map { it to terms(it.content).intersect(terms).size }
        val best = matches.maxOfOrNull { it.second } ?: return emptyList()
        return if (best == 0) emptyList() else matches.filter { it.second == best }.take(3).map { it.first }
    }

    private fun terms(text: String): Set<String> = words.findAll(text.lowercase()).map { it.value }
        .filter { it.length >= 2 && it !in stopWords }.toSet()

    private companion object {
        val words = Regex("[\\p{L}\\p{N}]+")
        val stopWords = setOf("מה", "מהי", "מהו", "מתי", "איפה", "היה", "היא", "הוא", "אני", "שלי",
            "את", "של", "על", "האם", "תגיד", "תזכיר", "זוכר", "זכור", "תבדוק", "היכן", "בבקשה")
    }
}
