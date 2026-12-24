package io.github.nanne118.noise_android

import io.github.nanne118.noise_android.data.BucketLevel
import io.github.nanne118.noise_android.data.Comparison
import io.github.nanne118.noise_android.data.DayLevels
import io.github.nanne118.noise_android.data.GraphWindow
import io.github.nanne118.noise_android.data.LevelSeconds
import io.github.nanne118.noise_android.data.MAX_WINDOW
import io.github.nanne118.noise_android.data.PHONE
import io.github.nanne118.noise_android.data.Point
import io.github.nanne118.noise_android.data.Sample
import io.github.nanne118.noise_android.data.SecondLevels
import io.github.nanne118.noise_android.data.WATCH
import io.github.nanne118.noise_android.data.average
import io.github.nanne118.noise_android.data.compare
import io.github.nanne118.noise_android.data.daySummary
import io.github.nanne118.noise_android.data.csvLine
import io.github.nanne118.noise_android.data.exposure
import io.github.nanne118.noise_android.data.levelAt
import io.github.nanne118.noise_android.data.safeSeconds
import io.github.nanne118.noise_android.data.splitAtGaps
import io.github.nanne118.noise_android.data.ticks
import io.github.nanne118.noise_android.data.toPoints
import io.github.nanne118.noise_android.watch.WatchProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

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
        val points = toPoints(listOf(BucketLevel(100, 600, 1), BucketLevel(100, 800, 1), BucketLevel(110, 500, 2)), 10)
        assertEquals(listOf(105L, 115L), points.map { it.time }) // the middle of the bucket
        assertEquals(74.09, average(points)!!, 0.1) // by seconds measured, not per point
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
    fun zoomKeepsTheMomentUnderTheFingers() {
        val now = 1_000_000.0
        val zoomed = GraphWindow.DAY.zoom(6.0, 0.25, now)
        assertEquals(14_400.0, zoomed.seconds, 0.001)
        fun GraphWindow.moment(part: Double) = startAt(now) + part * seconds
        assertEquals(GraphWindow.DAY.moment(0.25), zoomed.moment(0.25), 0.001)
        // At the right edge it keeps following the present, and zooming out ends there too.
        assertNull(GraphWindow.DAY.zoom(2.0, 0.9, now).end)
        assertNull(GraphWindow.NOW.zoom(2.0, 0.3, now).end) // the last minutes: anywhere
        assertEquals(GraphWindow.DAY, zoomed.zoom(0.01, 0.2, now))
        assertEquals(60.0, GraphWindow.NOW.zoom(100.0, 0.5, now).seconds, 0.0)
    }

    @Test
    fun zoomRestsOnTheNearestStep() {
        fun nearest(minutes: Int) = GraphWindow(minutes * 60.0).nearestStep / 60
        assertEquals(listOf(1.0, 5.0, 15.0, 60.0, 240.0, 480.0, 1440.0), listOf(2, 3, 20, 80, 180, 600, 900).map(::nearest))
        assertEquals(28_800.0, GraphWindow.DAY.nextStep, 0.0)
        assertEquals(60.0, GraphWindow.NOW.nextStep, 0.0)
        assertEquals(60.0, GraphWindow(60.0).nextStep, 0.0)
        // Ends exactly on the step, so that it is the same as pressing Now.
        assertEquals(GraphWindow.NOW, GraphWindow(412.7).zoomTo(300.0, 1.0, 1_000_000.0))
    }

    @Test
    fun glideEndsOnTheStepAndFollowsThePresentWhenClose() {
        val now = 1_000_000.0
        val close = GraphWindow(1_500.0, now - 20)
        assertEquals(close, close.glide(1_800.0, 0.5, 0.0, now))
        assertEquals(GraphWindow(1_800.0), close.glide(1_800.0, 0.5, 1.0, now))
        val past = GraphWindow(1_500.0, now - 9_000).glide(1_800.0, 0.5, 1.0, now)
        assertEquals(1_800.0, past.seconds, 0.0)
        assertEquals(now - 8_850, past.end!!, 0.001) // around the middle
        assertEquals(GraphWindow.DAY, GraphWindow.NOW.glide(MAX_WINDOW, 1.0, 1.0, now))
    }

    @Test
    fun draggingStaysBetweenThePresentAndTheOldestLevel() {
        val now = 1_000_000.0
        val back = GraphWindow.NOW.pan(0.001, now) // less than a second
        assertEquals(now - 0.3, back.end!!, 0.0001)
        assertEquals(GraphWindow.NOW, back.pan(-1.0, now))
        assertEquals(now - 7 * 86_400, GraphWindow.DAY.pan(50.0, now).startAt(now), 0.001)
    }

    @Test
    fun pointsAndTicksFitEveryWindow() {
        for ((seconds, bucket) in listOf(60 to 1L, 300 to 1L, 1200 to 5L, 14_400 to 60L, 28_800 to 120L, 86_400 to 300L)) {
            assertEquals(bucket, GraphWindow(seconds.toDouble()).bucket)
            assertTrue(ticks(1000.0, 1000.0 + seconds, 3600).size in 2..6)
        }
        // Every 6 hours in local time, an hour ahead of UTC: 01:00 local is 0.
        assertEquals(listOf(18_000L, 39_600L, 61_200L, 82_800L), ticks(0.0, 86_400.0, 3600))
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
        assertEquals(Comparison(25, 4.5, 0.0), compare(phone, watch))
        assertTrue(compare(phone, watch).steady)
        assertEquals(Comparison(19), compare(phone, watch.take(19)))
        assertFalse(Comparison(19).steady)
    }

    @Test
    fun unsteadySoundIsNotMatched() {
        val phone = List(30) { Sample(PHONE, 100L + it, 700) }
        fun spread(step: Int) = compare(phone, List(30) { Sample(WATCH, 100L + it, 600 + it % 3 * step) })
        assertEquals(2.0, spread(10).spreadDb!!, 0.001)
        assertTrue(spread(10).steady)
        assertFalse(spread(11).steady)
    }

    @Test
    fun peakForgetsAfterAMinute() {
        val peak = RollingPeak()
        assertEquals(110.0, peak.add(0, 110.0), 0.0) // a bump
        assertEquals(110.0, peak.add(10_000, 70.0), 0.0)
        assertEquals(110.0, peak.add(59_999, 50.0), 0.0)
        assertEquals(70.0, peak.add(60_000, 45.0), 0.0) // the highest after the bump, not the latest
        assertEquals(50.0, peak.add(70_000, 45.0), 0.0)
        peak.reset()
        assertEquals(40.0, peak.add(70_500, 40.0), 0.0)
    }

    @Test
    fun doseFollowsNiosh() {
        for ((db, hours) in listOf(85 to 8.0, 88 to 4.0, 91 to 2.0, 100 to 0.25)) {
            assertEquals(hours * 3600, safeSeconds(db.toDouble()), 0.001)
        }
        // 2 of 8 hours at 85 and 1 of 4 at 88 is half. 79.9 dBA does not count.
        val today = listOf(LevelSeconds(799, 50_000), LevelSeconds(850, 7200), LevelSeconds(880, 3600))
        val result = exposure(today, 86, recentDb = 91.0)
        assertEquals(0.5, result.dose, 0.0001)
        assertEquals(3600.0, result.secondsLeft!!, 0.001)
        assertEquals(3600L, result.secondsAboveLimit)
        assertEquals(88.0, result.averageAboveLimit!!, 0.001)
        assertEquals(0.5, exposure(today, 100, 60.0).dose, 0.0001) // a high limit hides nothing
        assertNull(exposure(today, 100, 60.0).averageAboveLimit)
        assertNull(exposure(today, 100, 60.0).secondsLeft)
        assertEquals(0.0, exposure(listOf(LevelSeconds(1000, 2000)), 80, 85.0).secondsLeft!!, 0.0)
    }

    @Test
    fun durationsAreRounded() {
        assertEquals("less than a minute", duration(59.0))
        assertEquals("59 min", duration(59 * 60.0))
        assertEquals("1 h", duration(3600.0))
        assertEquals("1 h 45 min", duration(6400.0))
        assertEquals("more than 8 hours", duration(90_000.0))
        assertEquals("13 h 20 min", length(48_000.0))
    }

    @Test
    fun daySummaryCoversTheWholeDay() {
        val day = LocalDate.of(2026, 12, 24)
        val levels = listOf(LevelSeconds(400, 3600), LevelSeconds(850, 7200), LevelSeconds(880, 3600))
        val result = daySummary(DayLevels(day, levels), limitDb = 85)
        assertEquals(14_400L, result.seconds)
        assertEquals(40.0, result.lowestDb!!, 0.0)
        assertEquals(88.0, result.highestDb!!, 0.0)
        assertEquals(85.0, result.averageDb!!, 0.01) // the quiet hour counts in the average
        assertEquals(10_800L, result.secondsAboveLimit)
        assertEquals(0.5, result.dose, 0.0001)

        val empty = daySummary(DayLevels(day, emptyList()), 85)
        assertEquals(0L, empty.seconds)
        assertNull(empty.averageDb)
        assertEquals(0.0, empty.dose, 0.0)
    }

    @Test
    fun csvHasADecimalPointAndEmptyCells() {
        val before = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("nl-NL"))
        try {
            val zone = ZoneId.of("Europe/Amsterdam")
            assertEquals(
                "1766581385,2025-12-24 14:03:05,72.5,-1.5\n", csvLine(SecondLevels(1766581385, 725, -15), zone),
            )
            assertEquals("1766581385,2025-12-24 14:03:05,,60.0\n", csvLine(SecondLevels(1766581385, null, 600), zone))
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun chartAlwaysShowsTheLimit() {
        assertEquals(30.0..90.0, chartBounds(emptyList(), 85))
        assertEquals(20.0..120.0, chartBounds(listOf(25.0, 112.0), 80))
    }
}
