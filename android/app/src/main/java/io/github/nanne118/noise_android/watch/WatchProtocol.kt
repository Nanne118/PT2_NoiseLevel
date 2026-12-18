package io.github.nanne118.noise_android.watch

import io.github.nanne118.noise_android.data.Sample
import io.github.nanne118.noise_android.data.WATCH
import io.rebble.pebblekit2.common.model.PebbleDictionary
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/** The phone's side of docs/protocol.md. Change that file first. Levels are dB x 10. */
object WatchProtocol {
    val APP_UUID: UUID = UUID.fromString("4f73ee5b-0f05-400a-9426-d441cfb43a85")
    const val DB = 1u
    const val PEAK = 2u
    const val TIMESTAMP = 3u
    const val THRESHOLD = 10u
    const val CAL_OFFSET = 11u
    const val CALIBRATED = 14u

    const val LOG_TAG = 0xDB01L
    const val LOG_ITEM_SIZE = 6

    /** PebbleKit delivers every number as Int32 or UInt32, whatever the watch wrote. */
    fun PebbleDictionary.number(key: UInt): Long? = when (val item = this[key]) {
        is PebbleDictionaryItem.Int32 -> item.value.toLong()
        is PebbleDictionaryItem.UInt32 -> item.value.toLong()
        else -> null
    }

    /** Log items are 6 bytes, little-endian: uint32 unix seconds, int16 level. */
    fun parseLog(data: ByteArray): List<Sample> {
        val bytes = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        return List(data.size / LOG_ITEM_SIZE) {
            val timestamp = bytes.getInt().toUInt().toLong()
            Sample(WATCH, timestamp, bytes.getShort().toInt())
        }
    }
}
