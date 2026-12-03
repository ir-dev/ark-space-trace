package ark.spacetrace.app.feature.journal

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * What a journal entry records. "Predicted pass" is a prediction the family saved; "I think I saw
 * it" and "Observed together" are the family's own notes. None of them is a scientific
 * confirmation, and the app never upgrades one to another by itself.
 */
enum class ObservationStatus(val label: String) {
    EXPLORED("Explored"),
    PREDICTED_PASS("Predicted pass"),
    THINK_I_SAW("I think I saw it"),
    OBSERVED_TOGETHER("Observed together"),
}

enum class EntryKind { OBJECT, LESSON_COMPLETED, LAB_TRIED, EXPLAINED_TOGETHER }

@Entity(tableName = "journal_entry")
data class JournalEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAtMillis: Long,
    val kind: EntryKind,
    val status: ObservationStatus? = null,
    val objectId: Long? = null,
    val objectName: String? = null,
    val lessonId: String? = null,
    val labId: String? = null,
    /** Optional typed note; stays on this device. */
    val note: String? = null,
    /** The context the entry was made in: data source and snapshot, demo/live, city, predicted
     *  time, element epoch. Kept so the entry can say what it was based on. */
    val snapshotId: String? = null,
    val demoData: Boolean = false,
    val cityName: String? = null,
    val predictedAtMillis: Long? = null,
    val elementEpoch: String? = null,
)

@Entity(tableName = "favourite")
data class Favourite(@PrimaryKey val objectId: Long, val name: String, val addedAtMillis: Long)

@Entity(tableName = "lesson_progress")
data class LessonProgress(
    @PrimaryKey val lessonId: String,
    val lessonVersion: Int,
    val screenIndex: Int,
    val completed: Boolean,
    val completedAtMillis: Long? = null,
    val updatedAtMillis: Long,
)

@Dao
interface JournalDao {
    @Query("SELECT * FROM journal_entry ORDER BY createdAtMillis DESC")
    fun entries(): Flow<List<JournalEntry>>

    @Insert
    suspend fun insert(e: JournalEntry): Long

    @Query("UPDATE journal_entry SET status = :status, note = :note WHERE id = :id")
    suspend fun updateEntry(id: Long, status: ObservationStatus?, note: String?)

    @Query("DELETE FROM journal_entry WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM favourite ORDER BY addedAtMillis DESC")
    fun favourites(): Flow<List<Favourite>>

    @Upsert
    suspend fun addFavourite(f: Favourite)

    @Query("DELETE FROM favourite WHERE objectId = :objectId")
    suspend fun removeFavourite(objectId: Long)

    @Query("SELECT * FROM lesson_progress")
    fun progress(): Flow<List<LessonProgress>>

    @Upsert
    suspend fun saveProgress(p: LessonProgress)

    @Query("DELETE FROM journal_entry")
    suspend fun clearEntries()

    @Query("DELETE FROM favourite")
    suspend fun clearFavourites()

    @Query("DELETE FROM lesson_progress")
    suspend fun clearProgress()
}

@Database(entities = [JournalEntry::class, Favourite::class, LessonProgress::class], version = 1, exportSchema = true)
abstract class JournalDatabase : RoomDatabase() {
    abstract fun dao(): JournalDao

    companion object {
        const val NAME = "journal.db"
        fun open(context: Context): JournalDatabase =
            Room.databaseBuilder(context, JournalDatabase::class.java, NAME).build()
    }
}

/** Deterministic discovery badges: earned from what is in the journal, never random, no streaks. */
data class Badge(val id: String, val title: String, val description: String, val earned: Boolean)

object Badges {
    fun compute(entries: List<JournalEntry>, progress: List<LessonProgress>, favourites: List<Favourite>, totalLessons: Int): List<Badge> {
        val done = progress.count { it.completed }
        return listOf(
            Badge("first-lesson", "First lesson", "Finished a lesson.", done >= 1),
            Badge("curious-mind", "Curious mind", "Explained an idea to a grown-up.", entries.any { it.kind == EntryKind.EXPLAINED_TOGETHER }),
            Badge("explorer", "Explorer", "Saved a real object to the journal.", entries.any { it.kind == EntryKind.OBJECT }),
            Badge("sky-planner", "Sky planner", "Saved a predicted pass.", entries.any { it.status == ObservationStatus.PREDICTED_PASS }),
            Badge("lab-scientist", "Lab scientist", "Tried a lab.", entries.any { it.kind == EntryKind.LAB_TRIED }),
            Badge("collector", "Collector", "Has three favourites.", favourites.size >= 3),
            Badge("half-way", "Half way", "Finished half of the lessons.", totalLessons > 0 && done * 2 >= totalLessons),
            Badge("all-lessons", "Space guide", "Finished every lesson.", totalLessons > 0 && done >= totalLessons),
        )
    }
}
