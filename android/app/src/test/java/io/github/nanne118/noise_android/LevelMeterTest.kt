package io.github.nanne118.noise_android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val RATE = 48_000
private const val BLOCK = 960

class LevelMeterTest {
    /** Feeds steady seconds from [from]; returns the seconds at which the alert went off. */
    private fun LoudAlert.feed(from: Long, seconds: Int, db: Double, limit: Int = 80, enabled: Boolean = true) =
        (from until from + seconds).filter { add(it, db, limit, enabled) != null }

    @Test
    fun alertOncePerLoudEpisode() {
        val alert = LoudAlert()
        assertEquals(listOf(149L), alert.feed(0, 1000, 80.0)) // at 150 seconds measured, then quiet
        assertEquals(emptyList<Long>(), alert.feed(1000, 400, 78.0)) // not yet 3 dB lower
        assertEquals(emptyList<Long>(), alert.feed(1400, 180, 85.0))
        assertEquals(emptyList<Long>(), alert.feed(1580, 400, 60.0))
        assertEquals(1, alert.feed(1980, 400, 85.0).size) // a new episode
        assertEquals(1, alert.feed(9000, 400, 85.0).size) // also after a long pause
    }

    @Test
    fun alertNeedsEnoughMeasuredAndTheSwitch() {
        // Every other second is missing: 90 of 180.
        val gaps = LoudAlert()
        assertTrue((0L until 1000 step 2).all { gaps.add(it, 95.0, 80, true) == null })
        val alert = LoudAlert()
        assertEquals(emptyList<Long>(), alert.feed(0, 400, 95.0, enabled = false))
        assertEquals(listOf(400L), alert.feed(400, 100, 95.0)) // switched on while it is loud
        // The clock goes back an hour: starts over instead of keeping seconds from the future.
        assertEquals(1, alert.feed(-3600, 200, 95.0).size)
        assertEquals(76.0, LoudAlert().run {
            feed(0, 90, 40.0); (90L until 180).firstNotNullOf { add(it, 80.0, 76, true) }
        }, 0.1) // energy, not decibels
    }

    private var phase = 0

    private fun LevelMeter.feed(seconds: Double, dbfs: Double, freq: Double = 1000.0) {
        val amplitude = 32768 * sqrt(2.0) * 10.0.pow(dbfs / 20)
        repeat((seconds * RATE / BLOCK).toInt()) {
            process(ShortArray(BLOCK) {
                (amplitude * sin(2 * PI * freq * phase++ / RATE)).toInt().toShort()
            }, BLOCK)
        }
    }

    @Test
    fun aWeightingMatchesTheStandard() {
        // Frequency, A-weighting in dB, class 1 tolerance above and below (IEC 61672-1)
        val table = listOf(
            doubleArrayOf(31.5, -39.4, 1.5, 1.5), doubleArrayOf(63.0, -26.2, 1.0, 1.0),
            doubleArrayOf(125.0, -16.1, 1.0, 1.0), doubleArrayOf(250.0, -8.6, 1.0, 1.0),
            doubleArrayOf(500.0, -3.2, 1.0, 1.0), doubleArrayOf(1000.0, 0.0, 0.7, 0.7),
            doubleArrayOf(2000.0, 1.2, 1.0, 1.0), doubleArrayOf(4000.0, 1.0, 1.0, 1.0),
            doubleArrayOf(8000.0, -1.1, 1.5, 2.5), doubleArrayOf(16000.0, -6.6, 2.5, 16.0),
        )
        for ((freq, expected, above, below) in table) {
            val filter = AWeighting(RATE)
            var sum = 0.0
            for (i in 0 until 2 * RATE) {
                val y = filter.process(sqrt(2.0) * sin(2 * PI * freq * i / RATE))
                if (i >= RATE) sum += y * y
            }
            val error = 10 * log10(sum / RATE) - expected
            assertTrue("$freq Hz is off by $error dB", error <= above && error >= -below)
        }
    }

    @Test
    fun levelIsFullScaleLevelPlusOffset() {
        val meter = LevelMeter(RATE, offsetDb = 130.0)
        meter.feed(4.0, dbfs = -36.0)
        assertEquals(94.0, meter.levelDb!!, 0.1)
    }

    @Test
    fun startUpNoiseIsIgnored() {
        val meter = LevelMeter(RATE, offsetDb = 130.0)
        meter.feed(0.3, dbfs = -10.0) // ends before the ignored 0.5 s, so the filter can settle
        meter.feed(0.6, dbfs = -60.0)
        assertNull(meter.levelDb)
        meter.feed(0.2, dbfs = -60.0)
        assertEquals(70.0, meter.levelDb!!, 0.3)
    }

    @Test
    fun levelFallsNineDbPerSecond() {
        val meter = LevelMeter(RATE, offsetDb = 130.0)
        meter.feed(5.0, dbfs = -30.0)
        meter.feed(1.0, dbfs = -90.0)
        assertEquals(100.0 - 8.7, meter.levelDb!!, 0.3)
    }

    @Test
    fun loudHasOneDbOfHysteresis() {
        assertFalse(isLoud(79.9, 80, wasLoud = false))
        assertTrue(isLoud(80.0, 80, wasLoud = false))
        assertTrue(isLoud(79.1, 80, wasLoud = true))
        assertFalse(isLoud(78.9, 80, wasLoud = true))
        assertFalse(isLoud(null, 80, wasLoud = true))
    }
}
