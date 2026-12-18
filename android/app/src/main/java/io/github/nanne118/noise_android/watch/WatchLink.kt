package io.github.nanne118.noise_android.watch

import android.content.Context
import android.os.SystemClock
import android.util.Log
import io.github.nanne118.noise_android.Settings
import io.github.nanne118.noise_android.data.Sample
import io.github.nanne118.noise_android.data.SampleDao
import io.github.nanne118.noise_android.data.WATCH
import io.github.nanne118.noise_android.watch.WatchProtocol.number
import io.rebble.pebblekit2.client.DefaultPebbleSender
import io.rebble.pebblekit2.client.PebbleSender
import io.rebble.pebblekit2.common.model.PebbleDictionary
import io.rebble.pebblekit2.common.model.TransmissionResult
import io.rebble.pebblekit2.common.model.WatchIdentifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class WatchState(
    val levelDb: Double? = null,
    val peakDb: Double? = null,
    /** When the last level came in, on the clock that never jumps. */
    val receivedAt: Long = 0,
) {
    /** The watch sends every second; after a few silent ones the value is no longer "now". */
    fun isLive(now: Long = SystemClock.elapsedRealtime()) = levelDb != null && now - receivedAt < 5_000
}

/** What the phone knows about the watch, and the way to talk back to it. */
class WatchLink(
    private val context: Context,
    private val samples: SampleDao,
    private val settings: Settings,
) {
    private val _state = MutableStateFlow(WatchState())
    val state = _state.asStateFlow()

    suspend fun onMessage(data: PebbleDictionary) {
        val level = data.number(WatchProtocol.DB)
        val timestamp = data.number(WatchProtocol.TIMESTAMP)
        if (level != null && timestamp != null) {
            _state.update {
                it.copy(
                    levelDb = level / 10.0,
                    peakDb = data.number(WatchProtocol.PEAK)?.div(10.0),
                    receivedAt = SystemClock.elapsedRealtime(),
                )
            }
            samples.insert(listOf(Sample(WATCH, timestamp, level.toInt())))
        }
        // Sent only when the user picked another limit on the watch. The watch forgets that change
        // once we ack, so it has to be kept here.
        data.number(WatchProtocol.THRESHOLD)?.let { settings.setLimit((it / 10).toInt()) }
    }

    suspend fun onLog(data: ByteArray) = samples.insert(WatchProtocol.parseLog(data))

    fun onAppClosed() = _state.update { it.copy(levelDb = null, peakDb = null) }

    /** Opens Noise on the watch. Returns what went wrong, or null. */
    suspend fun openWatchApp(): String? = send { startAppOnTheWatch(WatchProtocol.APP_UUID, null) }

    private suspend fun send(
        request: suspend PebbleSender.() -> Map<WatchIdentifier, TransmissionResult>?,
    ): String? {
        // A sender keeps the Pebble app bound, and sending is rare, so close it every time.
        val sender = DefaultPebbleSender(context)
        val results = try {
            sender.request()
        } finally {
            sender.close()
        }
        Log.i(TAG, "sent to watch: $results")
        return when {
            results == null -> "The Pebble app is not installed or does not respond."
            results.isEmpty() -> "No watch is connected to the Pebble app."
            // With several watches connected, one that answers is enough.
            TransmissionResult.Success in results.values -> null
            else -> when (results.values.first()) {
                TransmissionResult.FailedDifferentAppOpen -> "Noise is not open on the watch."
                TransmissionResult.FailedWatchNotConnected -> "The watch is not connected."
                TransmissionResult.FailedTimeout -> "The watch did not answer in time."
                TransmissionResult.FailedNoPermissions -> "The Pebble app does not allow this app to reach the watch."
                else -> "The watch did not accept the message."
            }
        }
    }

    private companion object {
        const val TAG = "WatchLink"
    }
}
