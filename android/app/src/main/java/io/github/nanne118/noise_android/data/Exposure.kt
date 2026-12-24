package io.github.nanne118.noise_android.data

import androidx.room.ColumnInfo
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.pow

/** How many seconds were measured at one level. */
data class LevelSeconds(@ColumnInfo(name = "db_x10") val dbX10: Int, val seconds: Long)

// Quieter sound does not count, as is usual with NIOSH (design/06).
const val DOSE_MIN_DB = 80

/** Seconds per day that are safe at [db], by NIOSH: 8 hours at 85 dBA, halved for every 3 dB more. */
fun safeSeconds(db: Double): Double = 8 * 3600 / 2.0.pow((db - 85) / 3)

data class Exposure(
    /** Part of today's safe amount that is used: 1.0 is all of it. */
    val dose: Double = 0.0,
    val secondsAboveLimit: Long = 0,
    val averageAboveLimit: Double? = null,
    /** Average of the last minute, or null with too little measured. */
    val recentDb: Double? = null,
) {
    /** Safe time left today at the level of the last minute, or null if that does not count. */
    val secondsLeft: Double? =
        recentDb?.takeIf { it >= DOSE_MIN_DB }?.let { (1 - dose).coerceAtLeast(0.0) * safeSeconds(it) }
}

/**
 * The limit only decides what counts as "above your limit". The dose does not depend on it:
 * otherwise a limit of 100 would make an hour of 95 dBA look harmless.
 */
fun exposure(today: List<LevelSeconds>, limitDb: Int, recentDb: Double?): Exposure {
    val above = today.filter { it.dbX10 >= limitDb * 10 }
    return Exposure(
        dose = today.filter { it.dbX10 >= DOSE_MIN_DB * 10 }.sumOf { it.seconds / safeSeconds(it.dbX10 / 10.0) },
        secondsAboveLimit = above.sumOf { it.seconds },
        averageAboveLimit = energyAverage(above),
        recentDb = recentDb,
    )
}

/**
 * From midnight, local time. Phone only: the watch is not A-weighted, and one bump against it can
 * read above 110 dB, which would use up a large part of the day's safe amount in a second.
 */
suspend fun SampleDao.exposureToday(limitDb: Int): Exposure {
    val midnight = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toEpochSecond()
    val today = secondsPerLevel(PHONE, midnight, Long.MAX_VALUE, minOf(limitDb, DOSE_MIN_DB) * 10)
    val recent = since(PHONE, System.currentTimeMillis() / 1000 - 60).map { LevelSeconds(it.dbX10, 1) }
    return exposure(today, limitDb, recent.takeIf { it.size >= 20 }?.let(::energyAverage))
}
