package io.github.nanne118.noise_android.data

/**
 * [differenceDb] is how much higher the phone reads, and [spreadDb] how much that varied. Both are
 * null while [seconds] is too few.
 */
data class Comparison(val seconds: Int = 0, val differenceDb: Double? = null, val spreadDb: Double? = null) {
    /** Only then does one offset fit all seconds, so only then may the watch be matched. */
    val steady get() = spreadDb != null && spreadDb <= COMPARE_MAX_SPREAD_DB
}

const val COMPARE_MIN_SECONDS = 20

// In a quiet room both microphones mostly hear their own noise, which says nothing about sound.
const val COMPARE_MIN_DB = 60

// Only recent sound, so that earlier talking does not spoil a match with steady sound now.
const val COMPARE_WINDOW_SECONDS = 60

// Speech and bumps reach the two microphones differently. A wrong match on 2026-12-18 had a spread
// of 2.5 to 17 dB, usually about 7.
const val COMPARE_MAX_SPREAD_DB = 2.0

/**
 * Compares the seconds that phone and watch both measured. The median, and a spread that leaves out
 * the lowest and highest tenth, ignore the odd second where something touched a microphone. It
 * assumes that the phone is right, though the phone is not calibrated itself.
 */
fun compare(phone: List<Sample>, watch: List<Sample>): Comparison {
    val phoneLevels = phone.associate { it.timestamp to it.dbX10 }
    val differences = watch.mapNotNull { sample ->
        phoneLevels[sample.timestamp]?.takeIf { it >= COMPARE_MIN_DB * 10 }?.let { (it - sample.dbX10) / 10.0 }
    }.sorted()
    val n = differences.size
    if (n < COMPARE_MIN_SECONDS) return Comparison(n)
    return Comparison(
        n, (differences[(n - 1) / 2] + differences[n / 2]) / 2,
        differences[(n - 1) * 9 / 10] - differences[(n - 1) / 10],
    )
}
