package io.github.nanne118.noise_android.data

/** [differenceDb] is how much higher the phone reads, or null while [seconds] is too few. */
data class Comparison(val seconds: Int = 0, val differenceDb: Double? = null)

const val COMPARE_MIN_SECONDS = 20

// In a quiet room both microphones mostly hear their own noise, which says nothing about sound.
const val COMPARE_MIN_DB = 60

/**
 * Compares the seconds that phone and watch both measured. The median ignores the odd second where
 * something touched one of the microphones. A first, simple version: it assumes that both are near
 * each other and uncovered, and that the phone is right, though the phone is not calibrated itself.
 */
fun compare(phone: List<Sample>, watch: List<Sample>): Comparison {
    val phoneLevels = phone.associate { it.timestamp to it.dbX10 }
    val differences = watch.mapNotNull { sample ->
        phoneLevels[sample.timestamp]?.takeIf { it >= COMPARE_MIN_DB * 10 }?.let { (it - sample.dbX10) / 10.0 }
    }.sorted()
    val n = differences.size
    if (n < COMPARE_MIN_SECONDS) return Comparison(n)
    return Comparison(n, (differences[(n - 1) / 2] + differences[n / 2]) / 2)
}
