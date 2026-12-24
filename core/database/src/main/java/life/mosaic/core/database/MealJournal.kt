package life.mosaic.core.database

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import androidx.room.Index
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import life.mosaic.core.database.photos.PhotoDao
import life.mosaic.core.database.photos.PhotoEntity
import life.mosaic.core.model.MealAnalysis
import life.mosaic.core.model.MealItem
import life.mosaic.core.model.NutritionEstimate
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Entity(tableName = "meals")
data class MealEntity(
    @PrimaryKey val analysisId: String,
    val createdAtEpochMillis: Long,
    val status: String,
    val caloriesKcal: Int,
    val proteinG: Double,
    val carbohydratesG: Double,
    val fatG: Double,
    val itemsJson: String,
    val assumptionsJson: String,
    val questionsJson: String,
    val answersJson: String,
    val originalItemsJson: String,
    val originalNutritionJson: String,
    val userEdited: Boolean
)

@Dao
interface MealDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(meal: MealEntity)

    @Query("SELECT * FROM meals ORDER BY createdAtEpochMillis DESC")
    suspend fun all(): List<MealEntity>

    @Query("DELETE FROM meals WHERE analysisId = :analysisId")
    suspend fun delete(analysisId: String)
}

@Database(
    entities = [MealEntity::class, PhotoEntity::class, MemoryTranscriptEntity::class, MemoryEntity::class],
    version = 4,
    exportSchema = false
)
abstract class MosaicDatabase : RoomDatabase() {
    abstract fun mealDao(): MealDao
    abstract fun photoDao(): PhotoDao
    abstract fun memoryDao(): MemoryDao

    companion object {
        @Volatile private var instance: MosaicDatabase? = null

        private val migration1To2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE meals ADD COLUMN originalItemsJson TEXT NOT NULL DEFAULT '[]'")
                database.execSQL("ALTER TABLE meals ADD COLUMN originalNutritionJson TEXT NOT NULL DEFAULT '{}'")
                database.execSQL("ALTER TABLE meals ADD COLUMN userEdited INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val migration2To3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS photos (
                        mediaId INTEGER NOT NULL PRIMARY KEY,
                        contentUri TEXT NOT NULL,
                        displayName TEXT NOT NULL,
                        relativePath TEXT NOT NULL,
                        mimeType TEXT NOT NULL,
                        width INTEGER NOT NULL,
                        height INTEGER NOT NULL,
                        sizeBytes INTEGER NOT NULL,
                        dateAddedEpochSeconds INTEGER NOT NULL,
                        automaticCategory TEXT NOT NULL,
                        userDecision TEXT,
                        importanceScore REAL NOT NULL,
                        classificationReasons TEXT NOT NULL,
                        imageEmbeddingStatus TEXT NOT NULL,
                        faceEmbeddingStatus TEXT NOT NULL,
                        syncStatus TEXT NOT NULL,
                        scannedAtEpochMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val migration3To4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("CREATE TABLE IF NOT EXISTS memory_transcripts (id TEXT NOT NULL PRIMARY KEY, text TEXT NOT NULL, capturedAtEpochMillis INTEGER NOT NULL, source TEXT NOT NULL, processingStatus TEXT NOT NULL, processingError TEXT)")
                database.execSQL("CREATE TABLE IF NOT EXISTS memories (id TEXT NOT NULL PRIMARY KEY, transcriptId TEXT NOT NULL, content TEXT NOT NULL, category TEXT NOT NULL, confidence REAL NOT NULL, status TEXT NOT NULL, createdAtEpochMillis INTEGER NOT NULL, updatedAtEpochMillis INTEGER NOT NULL, supersedesId TEXT)")
                database.execSQL("CREATE INDEX IF NOT EXISTS index_memories_transcriptId ON memories(transcriptId)")
            }
        }

        fun get(context: Context): MosaicDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                MosaicDatabase::class.java,
                "mosaic-fit.db"
            ).addMigrations(migration1To2, migration2To3, migration3To4).build().also { instance = it }
        }
    }
}

@Entity(tableName = "memory_transcripts")
data class MemoryTranscriptEntity(
    @PrimaryKey val id: String,
    val text: String,
    val capturedAtEpochMillis: Long,
    val source: String,
    val processingStatus: String,
    val processingError: String?
)

@Entity(tableName = "memories", indices = [Index("transcriptId")])
data class MemoryEntity(
    @PrimaryKey val id: String,
    val transcriptId: String,
    val content: String,
    val category: String,
    val confidence: Double,
    val status: String,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val supersedesId: String?
)

@Dao
interface MemoryDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTranscript(transcript: MemoryTranscriptEntity)

    @Query("SELECT * FROM memory_transcripts WHERE id = :id")
    suspend fun transcript(id: String): MemoryTranscriptEntity?

    @Query("UPDATE memory_transcripts SET processingStatus = :decision WHERE id = :id AND processingStatus = 'archive'")
    suspend fun decide(id: String, decision: String): Int

    @Query("DELETE FROM memory_transcripts WHERE id = :id AND NOT EXISTS (SELECT 1 FROM memories WHERE transcriptId = :id)")
    suspend fun deleteUnlinkedTranscript(id: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertMemory(memory: MemoryEntity)

    @Query("SELECT * FROM memories WHERE id = :id")
    suspend fun memory(id: String): MemoryEntity?

    @Query("UPDATE memories SET status = 'superseded', updatedAtEpochMillis = :at WHERE id = :id AND status IN ('active', 'candidate')")
    suspend fun supersede(id: String, at: Long): Int

    @Query("SELECT * FROM memories WHERE status = 'active' ORDER BY updatedAtEpochMillis DESC")
    suspend fun confirmedMemories(): List<MemoryEntity>

    @Query("DELETE FROM memories WHERE id = :id")
    suspend fun deleteMemory(id: String)

    @Query("SELECT * FROM memory_transcripts ORDER BY capturedAtEpochMillis DESC")
    suspend fun transcripts(): List<MemoryTranscriptEntity>

    @Query("SELECT * FROM memories ORDER BY updatedAtEpochMillis DESC")
    suspend fun memories(): List<MemoryEntity>
}

class MealJournal(context: Context) {
    private val dao = MosaicDatabase.get(context).mealDao()

    suspend fun save(analysis: MealAnalysis) = dao.upsert(analysis.toEntity())
    suspend fun allMeals(): List<MealAnalysis> = dao.all().map { it.toModel() }
    suspend fun mealsFor(date: LocalDate, zoneId: ZoneId = ZoneId.systemDefault()): List<MealAnalysis> =
        allMeals().filter {
            Instant.ofEpochMilli(it.createdAtEpochMillis).atZone(zoneId).toLocalDate() == date
        }
    suspend fun delete(analysisId: String) = dao.delete(analysisId)
}

private fun itemsToJson(items: List<MealItem>) = JSONArray().apply {
    items.forEach { item ->
        put(JSONObject().apply {
            put("name", item.name)
            put("estimated_quantity", item.estimatedQuantity)
            put("confidence", item.confidence)
        })
    }
}.toString()

private fun nutritionToJson(nutrition: NutritionEstimate) = JSONObject().apply {
    put("calories_kcal", nutrition.caloriesKcal)
    put("protein_g", nutrition.proteinG)
    put("carbohydrates_g", nutrition.carbohydratesG)
    put("fat_g", nutrition.fatG)
}.toString()

private fun MealAnalysis.toEntity(): MealEntity {
    val sourceItems = originalItems.ifEmpty { items }
    val sourceNutrition = originalNutrition ?: nutrition
    return MealEntity(
        analysisId, createdAtEpochMillis, status,
        nutrition.caloriesKcal, nutrition.proteinG, nutrition.carbohydratesG, nutrition.fatG,
        itemsToJson(items), JSONArray(assumptions).toString(),
        JSONArray(confirmationQuestions).toString(), JSONObject(answers).toString(),
        itemsToJson(sourceItems), nutritionToJson(sourceNutrition), userEdited
    )
}

private fun parseItems(json: String): List<MealItem> {
    val array = JSONArray(json)
    return List(array.length()) { index ->
        val item = array.getJSONObject(index)
        MealItem(item.getString("name"), item.getString("estimated_quantity"), item.getDouble("confidence"))
    }
}

private fun parseNutrition(json: String, fallback: NutritionEstimate): NutritionEstimate {
    if (json.isBlank() || json == "{}") return fallback
    return runCatching {
        val value = JSONObject(json)
        NutritionEstimate(
            value.getInt("calories_kcal"), value.getDouble("protein_g"),
            value.getDouble("carbohydrates_g"), value.getDouble("fat_g")
        )
    }.getOrDefault(fallback)
}

private fun MealEntity.toModel(): MealAnalysis {
    val questions = JSONArray(questionsJson)
    val assumptions = JSONArray(assumptionsJson)
    val answersObject = JSONObject(answersJson)
    val finalNutrition = NutritionEstimate(caloriesKcal, proteinG, carbohydratesG, fatG)
    val finalItems = parseItems(itemsJson)
    val sourceItems = runCatching { parseItems(originalItemsJson) }.getOrDefault(finalItems)
    return MealAnalysis(
        analysisId, status, finalItems, finalNutrition,
        List(assumptions.length()) { assumptions.getString(it) },
        List(questions.length()) { questions.getString(it) },
        answersObject.keys().asSequence().associateWith { answersObject.getString(it) },
        createdAtEpochMillis, sourceItems,
        parseNutrition(originalNutritionJson, finalNutrition), userEdited
    )
}
