package io.github.nanne118.noise_android.data

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.pow

const val MIN_WINDOW = 60.0
const val MAX_WINDOW = 86_400.0

/**
 * Where a pinch comes to rest: 1, 5, 15 and 30 minutes, 1, 2, 4 and 8 hours (owner's choice,
 * 2026-12-24), and the day.
 */
val STEPS = listOf(MIN_WINDOW, 300.0, 900.0, 1_800.0, 3_600.0, 7_200.0, 14_400.0, 28_800.0, MAX_WINDOW)

/**
 * The part of time that the graph shows. [end] is null while it follows the present. Not whole
 * seconds: zoomed in, a finger moves by less than a second at a time.
 */
data class GraphWindow(val seconds: Double, val end: Double? = null) {
    fun endAt(now: Double) = end ?: now
    fun startAt(now: Double) = endAt(now) - seconds

    /** The last minutes: zooming in here is for a closer look at the present, not at a moment before. */
    val live: Boolean get() = end == null && seconds <= 1_800

    /** One point per this many seconds: at most 300 points, so that a line stays readable. */
    val bucket: Long get() = BUCKETS.first { seconds / it <= 300 || it == BUCKETS.last() }

    /** [factor] above 1 zooms in. The moment at [part] (0 is the left edge, 1 the right) stays in place. */
    fun zoom(factor: Double, part: Double, now: Double) = zoomTo(seconds / factor, part, now)

    fun zoomTo(length: Double, part: Double, now: Double): GraphWindow {
        val new = length.coerceIn(MIN_WINDOW, MAX_WINDOW)
        // Keep following the present, instead of stopping a few seconds before.
        if (live || end == null && part > 0.85) return GraphWindow(new)
        return at(new, endAt(now) + (new - seconds) * (1 - part), now)
    }

    /**
     * A moment on the way to [length]: [done] goes from 0 to 1. A pinch is never exact, so when it
     * would end just before the present, it moves on to follow the present.
     */
    fun glide(length: Double, part: Double, done: Double, now: Double): GraphWindow {
        // By ratio, so that it moves evenly for the eye. At 1 exactly, so that a button lights up.
        val new = zoomTo(if (done >= 1) length else seconds * (length / seconds).pow(done), part, now)
        val behind = now - zoomTo(length, part, now).endAt(now)
        return if (behind > length * 0.05) new else at(new.seconds, new.endAt(now) + behind * done, now)
    }

    /** The step that is nearest by ratio, as fingers feel it: 2 hours is as far from 1 as from 4. */
    val nearestStep: Double get() = STEPS.minBy { abs(ln(it / seconds)) }

    /** The next step in, or the smallest. */
    val nextStep: Double get() = STEPS.last { it < seconds * 0.99 || it == STEPS.first() }

    /** Moves by [part] of the width; above 0 is back in time. */
    fun pan(part: Double, now: Double) = at(seconds, endAt(now) - part * seconds, now)

    companion object {
        private val BUCKETS = listOf<Long>(1, 2, 5, 10, 15, 30, 60, 120, 300)
        val NOW = GraphWindow(300.0)
        val DAY = GraphWindow(MAX_WINDOW)

        /** Between the present and the oldest level that is kept. */
        fun at(seconds: Double, end: Double, now: Double): GraphWindow {
            if (end >= now - 0.001) return GraphWindow(seconds)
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
