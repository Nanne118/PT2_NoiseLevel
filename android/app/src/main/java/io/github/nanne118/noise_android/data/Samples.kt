package io.github.nanne118.noise_android.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

const val PHONE = "phone"
const val WATCH = "watch"

/** Older levels are kept only as [DayLevel] (owner's choice, 2026-12-19). */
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

/**
 * What is left of a day after [KEEP_DAYS]: how many seconds each level lasted, in whole dB. Small
 * (well under 100 rows a day per source), and the average, the dose and the time above any limit
 * can still be worked out from it.
 */
@Entity(tableName = "day_levels", primaryKeys = ["day", "source", "db"])
data class DayLevel(
    /** Local date when it was summarised, such as 2026-12-19 */
    val day: String,
    val source: String,
    val db: Int,
    val seconds: Long,
)

@Dao
interface SampleDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(samples: List<Sample>)

    // Per source, so that the primary key serves as the index.
    @Query("SELECT * FROM samples WHERE source = :source AND timestamp >= :from ORDER BY timestamp")
    suspend fun since(source: String, from: Long): List<Sample>

    /**
     * For the graph: seconds per bucket and level, counted here because a day has 86,400 rows. Levels
     * are rounded to [step] (dB x 10), which keeps the result small.
     */
    @Query(
        "SELECT timestamp / :bucket * :bucket AS time, (db_x10 + :step / 2) / :step * :step AS db_x10, " +
            "COUNT(*) AS seconds FROM samples WHERE source = :source AND timestamp >= :from AND timestamp < :before " +
            "GROUP BY 1, 2 ORDER BY 1"
    )
    suspend fun buckets(source: String, from: Long, before: Long, bucket: Long, step: Int): List<BucketLevel>

    /**
     * Moves levels from before [before] into the daily summaries. One transaction, so that a level is
     * always in exactly one of the two. Returns how many were moved.
     */
    @Transaction
    suspend fun summarizeBefore(before: Long): Int {
        addToDays(before)
        return deleteBefore(before)
    }

    // Adds to what the day already has: the limit passes through a day bit by bit, and the watch's
    // log can arrive late. (SQLite has a shorter way to write this, but not yet on Android 10.)
    @Query(
        """
        INSERT OR REPLACE INTO day_levels (day, source, db, seconds)
        SELECT new.day, new.source, new.db, new.seconds + COALESCE(old.seconds, 0)
        FROM (
            SELECT date(timestamp, 'unixepoch', 'localtime') AS day, source,
                CAST(ROUND(db_x10 / 10.0) AS INTEGER) AS db, COUNT(*) AS seconds
            FROM samples WHERE source IN ('$PHONE', '$WATCH') AND timestamp < :before
            GROUP BY 1, 2, 3
        ) AS new
        LEFT JOIN day_levels AS old ON old.day = new.day AND old.source = new.source AND old.db = new.db
        """
    )
    suspend fun addToDays(before: Long)

    // Names the sources, so that the primary key serves as the index here too.
    @Query("DELETE FROM samples WHERE source IN ('$PHONE', '$WATCH') AND timestamp < :before")
    suspend fun deleteBefore(before: Long): Int

    // Counted per level, so that a whole day does not have to be read into memory.
    @Query(
        "SELECT db_x10, COUNT(*) AS seconds FROM samples " +
            "WHERE source = :source AND timestamp >= :from AND timestamp < :before AND db_x10 >= :minDbX10 GROUP BY db_x10"
    )
    suspend fun secondsPerLevel(source: String, from: Long, before: Long, minDbX10: Int): List<LevelSeconds>

    /** For the export: one row per second, from [from] up to but not including [to]. */
    @Query(
        """
        SELECT timestamp,
            MAX(CASE WHEN source = '$PHONE' THEN db_x10 END) AS phone,
            MAX(CASE WHEN source = '$WATCH' THEN db_x10 END) AS watch
        FROM samples WHERE source IN ('$PHONE', '$WATCH') AND timestamp >= :from AND timestamp < :to
        GROUP BY timestamp ORDER BY timestamp
        """
    )
    suspend fun secondLevels(from: Long, to: Long): List<SecondLevels>
}

/** Adds the daily summaries; the levels themselves stay as they are. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) = db.execSQL(
        "CREATE TABLE IF NOT EXISTS `day_levels` (`day` TEXT NOT NULL, `source` TEXT NOT NULL, " +
            "`db` INTEGER NOT NULL, `seconds` INTEGER NOT NULL, PRIMARY KEY(`day`, `source`, `db`))"
    )
}

@Database(entities = [Sample::class, DayLevel::class], version = 2, exportSchema = false)
abstract class NoiseDatabase : RoomDatabase() {
    abstract fun samples(): SampleDao
}
