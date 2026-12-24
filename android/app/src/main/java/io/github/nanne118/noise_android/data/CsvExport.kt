package io.github.nanne118.noise_android.data

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One second, with the level of each source that measured it (dB x 10). */
data class SecondLevels(val timestamp: Long, val phone: Int?, val watch: Int?)

/** The watch is "db", not "dba": it only cuts the lowest tones, it does not A-weight. */
const val CSV_HEADER = "unix_time,local_time,phone_dba,watch_db\n"

private val LOCAL_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

private const val CHUNK_SECONDS = 6 * 3600L

/** Always a decimal point, also on a Dutch phone: a decimal comma would split the column. */
fun csvLine(row: SecondLevels, zone: ZoneId): String {
    fun db(x10: Int?) = x10?.let { (it / 10.0).toString() } ?: ""
    val local = LOCAL_TIME.format(Instant.ofEpochSecond(row.timestamp).atZone(zone))
    return "${row.timestamp},$local,${db(row.phone)},${db(row.watch)}\n"
}

/**
 * Writes the levels of the last [KEEP_DAYS] days, up to and including the second [now]. In parts,
 * so that a week does not have to fit in memory. Returns the number of seconds written.
 */
suspend fun SampleDao.writeCsv(out: Appendable, now: Long, zone: ZoneId = ZoneId.systemDefault()): Int {
    out.append(CSV_HEADER)
    var count = 0
    var from = now - KEEP_DAYS * 86_400L
    while (from <= now) {
        val to = minOf(from + CHUNK_SECONDS, now + 1)
        val rows = secondLevels(from, to)
        for (row in rows) out.append(csvLine(row, zone))
        count += rows.size
        from = to
    }
    return count
}
