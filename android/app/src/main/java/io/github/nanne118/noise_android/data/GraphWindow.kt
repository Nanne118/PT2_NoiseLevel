package io.github.nanne118.noise_android.data

import kotlin.math.ceil

const val MIN_WINDOW = 60.0
const val MAX_WINDOW = 86_400.0

/**
 * The part of time that the graph shows. [end] is null while it follows the present. Not whole
 * seconds: zoomed in, a finger moves by less than a second at a time.
 */
data class GraphWindow(val seconds: Double, val end: Double? = null) {
    fun endAt(now: Double) = end ?: now
    fun startAt(now: Double) = endAt(now) - seconds

    /** One point per this many seconds: at most 300 points, so that a line stays readable. */
    val bucket: Long get() = BUCKETS.first { seconds / it <= 300 || it == BUCKETS.last() }

    /** [factor] above 1 zooms in. The moment at [part] (0 is the left edge, 1 the right) stays in place. */
    fun zoom(factor: Double, part: Double, now: Double): GraphWindow {
        val new = (seconds / factor).coerceIn(MIN_WINDOW, MAX_WINDOW)
        // Near the present: keep following it, instead of stopping a few seconds before.
        if (end == null && part > 0.85) return GraphWindow(new)
        return at(new, endAt(now) + (new - seconds) * (1 - part), now)
    }

    /** Moves by [part] of the width; above 0 is back in time. */
    fun pan(part: Double, now: Double) = at(seconds, endAt(now) - part * seconds, now)

    companion object {
        private val BUCKETS = listOf<Long>(1, 2, 5, 10, 15, 30, 60, 120, 300)
        val NOW = GraphWindow(300.0)
        val DAY = GraphWindow(MAX_WINDOW)

        /** Between the present and the oldest level that is kept. */
        fun at(seconds: Double, end: Double, now: Double): GraphWindow {
            if (end >= now) return GraphWindow(seconds)
            return GraphWindow(seconds, maxOf(end, now - KEEP_DAYS * 86_400 + seconds))
        }
    }
}

private val TICKS = listOf<Long>(15, 30, 60, 120, 300, 600, 900, 1800, 3600, 7200, 10_800, 21_600)

/** Seconds between the times on the axis: round, and at most 5 of them. */
fun tickStep(seconds: Double): Long = TICKS.firstOrNull { seconds / it <= 5 } ?: TICKS.last()

/** The times for the axis, on round local time: 12:00 and 18:00, also where the zone is not UTC. */
fun ticks(from: Double, to: Double, offset: Long): List<Long> {
    val step = tickStep(to - from)
    val first = ceil((from + offset) / step).toLong() * step - offset
    return (first..to.toLong() step step).toList()
}
