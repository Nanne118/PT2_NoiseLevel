package io.github.nanne118.noise_android.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase

const val PHONE = "phone"
const val WATCH = "watch"

/** Older levels are deleted (owner's choice, 2026-12-19). */
const val KEEP_DAYS = 7

/**
 * The average level (Leq) over one second. [timestamp] is the start of that second in unix time.
 * One value per source per second: the watch may deliver the same second twice, live and from its
 * log, and the primary key makes the second copy harmless.
 */
@Entity(tableName = "samples", primaryKeys = ["source", "timestamp"])
data class Sample(
    val source: String,
    val timestamp: Long,
    /** dB x 10, as in docs/protocol.md */
    @ColumnInfo(name = "db_x10") val dbX10: Int,
)

@Dao
interface SampleDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(samples: List<Sample>)

    // Per source, so that the primary key serves as the index.
    @Query("SELECT * FROM samples WHERE source = :source AND timestamp >= :from ORDER BY timestamp")
    suspend fun since(source: String, from: Long): List<Sample>

    // Names the sources, so that the primary key serves as the index here too.
    @Query("DELETE FROM samples WHERE source IN ('$PHONE', '$WATCH') AND timestamp < :before")
    suspend fun deleteBefore(before: Long): Int

    // Counted per level, so that a whole day does not have to be read into memory.
    @Query(
        "SELECT db_x10, COUNT(*) AS seconds FROM samples " +
            "WHERE source = :source AND timestamp >= :from AND db_x10 >= :minDbX10 GROUP BY db_x10"
    )
    suspend fun secondsPerLevel(source: String, from: Long, minDbX10: Int): List<LevelSeconds>
}

@Database(entities = [Sample::class], version = 1, exportSchema = false)
abstract class NoiseDatabase : RoomDatabase() {
    abstract fun samples(): SampleDao
}
