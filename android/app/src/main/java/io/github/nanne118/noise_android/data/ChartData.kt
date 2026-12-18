package io.github.nanne118.noise_android.data

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow

/** [seconds] shown; one point per [bucket] seconds, so that the longer lines stay readable. */
enum class ChartRange(val label: String, val seconds: Long, val bucket: Long, val refreshMs: Long) {
    MINUTE("1 min", 60, 1, 1_000),
    MINUTES_5("5 min", 300, 1, 1_000),
    MINUTES_10("10 min", 600, 2, 2_000),
    MINUTES_20("20 min", 1_200, 5, 5_000),
}

data class Point(val time: Long, val db: Double)

data class ChartData(
    val range: ChartRange,
    val from: Long,
    /** Per source, unbroken stretches of points: a line must not bridge time without data. */
    val phone: List<List<Point>> = emptyList(),
    val watch: List<List<Point>> = emptyList(),
)

/**
 * Averages samples (sorted by time) per bucket. Decibels are logarithmic, so this averages the
 * sound energy: 60 dB and 80 dB together are 77 dB, not 70.
 */
fun toBuckets(samples: List<Sample>, bucket: Long): List<Point> =
    samples.groupBy { it.timestamp / bucket * bucket }.map { (time, group) ->
        Point(time, energyAverage(group.map { LevelSeconds(it.dbX10, 1) })!!)
    }

/** The level of the average sound energy, or null without data. */
fun energyAverage(levels: List<LevelSeconds>): Double? {
    val seconds = levels.sumOf { it.seconds }
    if (seconds == 0L) return null
    return 10 * log10(levels.sumOf { it.seconds * 10.0.pow(it.dbX10 / 100.0) } / seconds)
}

/**
 * The level at [time], or null if there is none near it. A point carries the start time of its
 * bucket and the watch's levels arrive a second or two late, hence bucket + 3.
 */
fun levelAt(points: List<Point>, time: Long, bucket: Long): Double? =
    points.minByOrNull { abs(it.time - time) }?.takeIf { abs(it.time - time) <= bucket + 3 }?.db

/** Splits where data is missing. A second or two may be lost on the way from the watch. */
fun splitAtGaps(points: List<Point>, bucket: Long): List<List<Point>> {
    val parts = mutableListOf<MutableList<Point>>()
    for (point in points) {
        val last = parts.lastOrNull()?.last()
        if (last == null || point.time - last.time > maxOf(bucket, 3)) parts += mutableListOf(point)
        else parts.last() += point
    }
    return parts
}
