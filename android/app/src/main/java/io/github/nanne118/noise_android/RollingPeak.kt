package io.github.nanne118.noise_android

/**
 * The highest level of the last [windowMs]. It slides along instead of resetting every minute: a
 * reset could wipe a peak one second after it happened. Synchronized, because the microphone adds
 * from its own thread while the reset button comes from the screen.
 */
class RollingPeak(private val windowMs: Long = 60_000) {
    private val levels = ArrayDeque<Pair<Long, Double>>()

    @Synchronized
    fun add(now: Long, db: Double): Double {
        while (levels.isNotEmpty() && now - levels.first().first >= windowMs) levels.removeFirst()
        // Lower and older than this one: can never be the peak again.
        while (levels.isNotEmpty() && levels.last().second <= db) levels.removeLast()
        levels.addLast(now to db)
        return levels.first().second
    }

    @Synchronized
    fun reset() = levels.clear()
}
