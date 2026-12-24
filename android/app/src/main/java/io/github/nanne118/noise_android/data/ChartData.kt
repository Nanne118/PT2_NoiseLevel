package io.github.nanne118.noise_android.data

import androidx.room.ColumnInfo
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/** The average level around [time], over [seconds] that were really measured. */
data class Point(val time: Long, val db: Double, val seconds: Long = 1)

/** What was read for a graph: more than the window shows, so that dragging has something to show. */
data class ChartData(
    /** When it was read. */
    val now: Double,
    val bucket: Long = 1,
    /** Per source, unbroken stretches of points: a line must not bridge time without data. */
    val phone: List<List<Point>> = emptyList(),
    val watch: List<List<Point>> = emptyList(),
)

/** How many seconds one level lasted within a bucket that starts at [time]. */
data class BucketLevel(val time: Long, @ColumnInfo(name = "db_x10") val dbX10: Int, val seconds: Long)

/**
 * One point per bucket, in its middle. Decibels are logarithmic, so this averages the sound energy:
 * 60 dB and 80 dB together are 77 dB, not 70.
 */
fun toPoints(levels: List<BucketLevel>, bucket: Long): List<Point> =
    levels.groupBy { it.time }.map { (time, group) ->
        val seconds = group.map { LevelSeconds(it.dbX10, it.seconds) }
        Point(time + bucket / 2, energyAverage(seconds)!!, seconds.sumOf { it.seconds })
    }

/** The average level of all [points] together, or null without any. */
fun average(points: List<Point>): Double? =
    energyAverage(points.map { LevelSeconds((it.db * 10).roundToInt(), it.seconds) })

/** The level of the average sound energy, or null without data. */
fun energyAverage(levels: List<LevelSeconds>): Double? {
    val seconds = levels.sumOf { it.seconds }
    if (seconds == 0L) return null
    return 10 * log10(levels.sumOf { it.seconds * 10.0.pow(it.dbX10 / 100.0) } / seconds)
}

/**
 * The level at [time], or null if there is none near it. A point stands for the
 * bucket around it and the watch's levels arrive a second or two late, hence bucket + 3.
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
