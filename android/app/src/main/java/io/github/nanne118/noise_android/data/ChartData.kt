package io.github.nanne118.noise_android.data

import kotlin.math.log10
import kotlin.math.pow

/** [seconds] shown; one point per [bucket] seconds (a screen has no room for 86,400 points). */
enum class ChartRange(val label: String, val seconds: Long, val bucket: Long, val refreshMs: Long) {
    MINUTE("1 min", 60, 1, 1_000),
    MINUTES_5("5 min", 300, 1, 1_000),
    HOUR("1 hour", 3_600, 10, 5_000),
    DAY("24 hours", 86_400, 240, 30_000),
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
        Point(time, 10 * log10(group.sumOf { 10.0.pow(it.dbX10 / 100.0) } / group.size))
    }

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
