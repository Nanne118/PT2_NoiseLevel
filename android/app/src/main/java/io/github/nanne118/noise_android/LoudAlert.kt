package io.github.nanne118.noise_android

import kotlin.math.log10
import kotlin.math.pow

/**
 * Decides when to warn: once when the average of the last 3 minutes reaches the limit, and again
 * only after it dropped 3 dB below. Same rules as on the watch (design/04 §5.8).
 */
class LoudAlert {
    private val window = ArrayDeque<Pair<Long, Double>>() // unix second, power
    private var armed = true

    /** Adds one second. Returns the average when it is time to warn, otherwise null. */
    fun add(timestamp: Long, db: Double, limitDb: Int, enabled: Boolean): Double? {
        // Both sides, because the clock of the phone can be set back.
        window.removeAll { it.first <= timestamp - WINDOW || it.first >= timestamp }
        // Nothing measured for 3 minutes: whatever comes now is a new episode.
        if (window.isEmpty()) armed = true
        window.addLast(timestamp to 10.0.pow(db / 10))
        if (window.size < MIN_PRESENT) return null

        val average = 10 * log10(window.sumOf { it.second } / window.size)
        if (!armed) {
            if (average < limitDb - REARM_DB) armed = true
        } else if (enabled && average >= limitDb) {
            armed = false
            return average
        }
        return null
    }

    private companion object {
        const val WINDOW = 180
        const val MIN_PRESENT = 150 // a pause must not give a false alert
        const val REARM_DB = 3
    }
}
