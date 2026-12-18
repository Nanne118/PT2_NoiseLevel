package io.github.nanne118.noise_android

import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max

/**
 * Turns microphone samples into a smoothed A-weighted level, like the watch app does:
 * power averaged over 0.5 s, with the first 0.5 s after the mic starts ignored.
 * [offsetDb] converts dB below full scale to dBA.
 */
class LevelMeter(sampleRate: Int, private val offsetDb: Double) {
    private val filter = AWeighting(sampleRate)
    private val skipSamples = sampleRate / 2
    private val blocksPerSecond = { count: Int -> sampleRate.toDouble() / count }
    private var skipped = 0
    private var power = 0.0
    private var blocks = 0

    /** Smoothed level in dBA, or null until half a second has been averaged. */
    var levelDb: Double? = null
        private set

    /** A-weighted power of the last block, or null while the microphone is still settling. */
    var blockPower: Double? = null
        private set

    /** Converts a power, relative to full scale, to dBA. */
    fun toDb(power: Double) = max(10 * log10(power + 1e-20) + offsetDb, 0.0)

    fun process(samples: ShortArray, count: Int) {
        blockPower = null
        if (count <= 0) return
        var sum = 0.0
        for (i in 0 until count) {
            val y = filter.process(samples[i] / 32768.0)
            sum += y * y
        }
        if (skipped < skipSamples) {
            skipped += count
            return
        }
        blockPower = sum / count
        // Plain average at first, so one loud block does not set the level on its own.
        blocks++
        val alpha = max(1 - exp(-1 / (blocksPerSecond(count) * SMOOTH_SECONDS)), 1.0 / blocks)
        power += alpha * (sum / count - power)
        if (blocks >= blocksPerSecond(count) * SMOOTH_SECONDS) {
            levelDb = toDb(power)
        }
    }

    private companion object {
        const val SMOOTH_SECONDS = 0.5
    }
}
