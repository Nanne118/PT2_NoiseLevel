package io.github.nanne118.noise_android.data

import java.time.LocalDate
import java.time.ZoneId

const val WEEK_DAYS = 7

/** How long each level lasted on one day. */
data class DayLevels(val day: LocalDate, val levels: List<LevelSeconds>)

data class DaySummary(
    val day: LocalDate,
    /** How long was measured: without it, a day that was barely measured looks like a quiet one. */
    val seconds: Long,
    val lowestDb: Double?,
    val highestDb: Double?,
    val averageDb: Double?,
    val secondsAboveLimit: Long,
    /** Part of the day's safe amount that was used: 1.0 is all of it. */
    val dose: Double,
)

fun daySummary(day: DayLevels, limitDb: Int): DaySummary {
    val exposure = exposure(day.levels, limitDb, recentDb = null)
    return DaySummary(
        day.day,
        seconds = day.levels.sumOf { it.seconds },
        lowestDb = day.levels.minOfOrNull { it.dbX10 }?.let { it / 10.0 },
        highestDb = day.levels.maxOfOrNull { it.dbX10 }?.let { it / 10.0 },
        averageDb = energyAverage(day.levels),
        secondsAboveLimit = exposure.secondsAboveLimit,
        dose = exposure.dose,
    )
}

/**
 * Today and the 6 days before it, oldest first, by local date. These are all newer than [KEEP_DAYS],
 * so the seconds themselves are still there. Phone only, like the dose.
 */
suspend fun SampleDao.levelsOfWeek(today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): List<DayLevels> {
    // Not a fixed 86,400 seconds: a day can last 23 or 25 hours.
    fun start(day: LocalDate) = day.atStartOfDay(zone).toEpochSecond()
    return (WEEK_DAYS - 1L downTo 0L).map { today.minusDays(it) }.map { day ->
        DayLevels(day, secondsPerLevel(PHONE, start(day), start(day.plusDays(1)), Int.MIN_VALUE))
    }
}
