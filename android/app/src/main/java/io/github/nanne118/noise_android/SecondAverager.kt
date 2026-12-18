package io.github.nanne118.noise_android

/**
 * Average sound power per second of wall-clock time. The watch uses the same seconds, so values
 * from both can be put side by side. Like on the watch, a second counts only if at least half of
 * it was measured.
 */
class SecondAverager(private val sampleRate: Int) {
    data class Second(val timestamp: Long, val power: Double)

    private var second = 0L
    private var energy = 0.0
    private var count = 0

    /** Adds a block; returns the previous second when [now] (unix seconds) starts a new one. */
    fun add(power: Double, samples: Int, now: Long): Second? {
        var finished: Second? = null
        if (now != second) {
            if (count >= sampleRate / 2) finished = Second(second, energy / count)
            second = now
            energy = 0.0
            count = 0
        }
        energy += power * samples
        count += samples
        return finished
    }
}
