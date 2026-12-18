package io.github.nanne118.noise_android

import io.github.nanne118.noise_android.data.Comparison
import io.github.nanne118.noise_android.data.PHONE
import io.github.nanne118.noise_android.data.Point
import io.github.nanne118.noise_android.data.Sample
import io.github.nanne118.noise_android.data.WATCH
import io.github.nanne118.noise_android.data.compare
import io.github.nanne118.noise_android.data.levelAt
import io.github.nanne118.noise_android.data.splitAtGaps
import io.github.nanne118.noise_android.data.toBuckets
import io.github.nanne118.noise_android.watch.WatchProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// PebbleKit classes need Java 21 to load, so tests here (JDK 17) stay away from its message types.
class HistoryTest {
    @Test
    fun secondsFollowTheClockAndNeedHalfCoverage() {
        val averager = SecondAverager(1000)
        repeat(50) { assertNull(averager.add(if (it % 2 == 0) 1.0 else 3.0, 20, now = 100)) }
        assertEquals(SecondAverager.Second(100, 2.0), averager.add(5.0, 20, now = 101))
        repeat(10) { averager.add(5.0, 20, now = 101) } // 0.22 s in total: too little
        assertNull(averager.add(5.0, 20, now = 102))
    }

    @Test
    fun bucketsAverageEnergyNotDecibels() {
        val points = toBuckets(listOf(Sample(PHONE, 100, 600), Sample(PHONE, 101, 800), Sample(PHONE, 110, 500)), 10)
        assertEquals(listOf(100L, 110L), points.map { it.time })
        assertEquals(77.04, points[0].db, 0.01)
        assertEquals(50.0, points[1].db, 0.001)
    }

    @Test
    fun linesBreakWhereDataIsMissing() {
        fun lengths(bucket: Long, vararg times: Long) =
            splitAtGaps(times.map { Point(it, 50.0) }, bucket).map { it.size }
        assertEquals(listOf(3), lengths(1, 1, 2, 5))
        assertEquals(listOf(2, 1), lengths(1, 1, 2, 6))
        assertEquals(listOf(2, 1), lengths(10, 10, 20, 40))
        assertEquals(emptyList<Int>(), lengths(1))
    }

    @Test
    fun levelAtNeedsAPointNearby() {
        val points = listOf(Point(100, 50.0), Point(105, 60.0))
        assertEquals(50.0, levelAt(points, 102, 5)!!, 0.0)
        assertEquals(60.0, levelAt(points, 113, 5)!!, 0.0)
        assertNull(levelAt(points, 114, 5)) // that source stopped: not "latest"
        assertNull(levelAt(emptyList(), 100, 5))
    }

    @Test
    fun watchLogIsLittleEndian() {
        val bytes = intArrayOf(0x04, 0x03, 0x02, 0x81, 0xD5, 0x02, 0x05, 0x03, 0x02, 0x81, 0xF1, 0xFF)
        assertEquals(
            listOf(Sample(WATCH, 0x81020304, 725), Sample(WATCH, 0x81020305, -15)),
            WatchProtocol.parseLog(ByteArray(bytes.size) { bytes[it].toByte() }),
        )
    }

    @Test
    fun comparisonIsTheMedianOfSharedLoudSeconds() {
        val phone = List(30) { Sample(PHONE, 100L + it, 700) } + Sample(PHONE, 200, 400)
        val watch = List(30) { Sample(WATCH, 105L + it, if (it == 3) 1000 else 655) } + Sample(WATCH, 200, 100)
        assertEquals(Comparison(25, 4.5), compare(phone, watch))
        assertEquals(Comparison(19), compare(phone, watch.take(19)))
    }

    @Test
    fun chartAlwaysShowsTheLimit() {
        assertEquals(30.0..90.0, chartBounds(emptyList(), 85))
        assertEquals(20.0..120.0, chartBounds(listOf(25.0, 112.0), 80))
    }
}
