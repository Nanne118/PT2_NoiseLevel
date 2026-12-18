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
import io.rebble.pebblekit2.common.model.PebbleDictionaryItem
import io.rebble.pebblekit2.common.model.TransmissionResult
import io.rebble.pebblekit2.common.model.WatchIdentifier
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

data class WatchState(
    /** Noise is open on the watch. It can be open without measuring, see [isLive]. */
    val appOpen: Boolean = false,
    val levelDb: Double? = null,
    val peakDb: Double? = null,
    /** When the last level came in, on the clock that never jumps. */
    val receivedAt: Long = 0,
    /** The calibration the watch says it uses now, or null if it has not said so yet. */
    val offsetDb: Double? = null,
    val calibrated: Boolean = false,
    /** Unix time from which the watch's levels use [offsetDb]. */
    val offsetSince: Long = 0,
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
    private val calibrationReports = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val state = _state.asStateFlow()

    suspend fun onMessage(data: PebbleDictionary) {
        // Any message proves that the app is open, also when this process missed the opening.
        _state.update { it.copy(appOpen = true) }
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
        data.number(WatchProtocol.CAL_OFFSET)?.let { offset ->
            _state.update {
                val changed = it.offsetDb != offset / 10.0
                it.copy(
                    offsetDb = offset / 10.0,
                    calibrated = data.number(WatchProtocol.CALIBRATED) == 1L,
                    // The second being measured now may still mix both offsets, so skip it.
                    offsetSince = if (changed) System.currentTimeMillis() / 1000 + 2 else it.offsetSince,
                )
            }
            Log.i(TAG, "watch reports offset $offset, calibrated ${data.number(WatchProtocol.CALIBRATED)}")
            calibrationReports.tryEmit(Unit)
        }
        // Sent only when the user picked another limit on the watch. The watch forgets that change
        // once we ack, so it has to be kept here.
        data.number(WatchProtocol.THRESHOLD)?.let { settings.setLimit((it / 10).toInt()) }
    }

    suspend fun onLog(data: ByteArray) = samples.insert(WatchProtocol.parseLog(data))

    fun onAppOpened() = _state.update { it.copy(appOpen = true) }

    fun onAppClosed() = _state.update { it.copy(appOpen = false, levelDb = null, peakDb = null) }

    /** Opens Noise on the watch. Returns what went wrong, or null. */
    suspend fun openWatchApp(): String? {
        val error = send { startAppOnTheWatch(WatchProtocol.APP_UUID, null) }
        // If it was already open, the watch does not announce it again, so ask.
        if (error == null) askCalibration()
        return error
    }

    /**
     * Asks which offset the watch uses. The answer comes in as a normal message. Fails harmlessly
     * when Noise is not open on the watch.
     */
    suspend fun askCalibration() {
        send { sendDataToPebble(WatchProtocol.APP_UUID, calibrated(1), null) }
    }

    private fun calibrated(value: Int) = mapOf(WatchProtocol.CALIBRATED to PebbleDictionaryItem.UInt8(value))

    /** Sends a calibration offset. Returns what went wrong, or null once the watch confirmed. */
    suspend fun setOffset(db: Double) = calibrate(
        mapOf(WatchProtocol.CAL_OFFSET to PebbleDictionaryItem.Int16((db * 10).roundToInt().toShort()))
    )

    /** Back to the watch's default offset. */
    suspend fun clearOffset() = calibrate(calibrated(0))

    /**
     * "Success" only says that the message arrived. The watch may still refuse the value, so wait
     * until it reports which offset it uses now.
     */
    private suspend fun calibrate(data: PebbleDictionary): String? = coroutineScope {
        // Start listening before sending: the report can come in before the send returns.
        val report = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(10_000) { calibrationReports.first() }
        }
        val error = send { sendDataToPebble(WatchProtocol.APP_UUID, data, null) }
        if (error != null) {
            report.cancel()
            error
        } else if (report.await() == null) {
            "The watch did not confirm. It may need the latest version of Noise."
        } else {
            null
        }
    }

    private suspend fun send(
        request: suspend PebbleSender.() -> Map<WatchIdentifier, TransmissionResult>?,
    ): String? {
        // A sender keeps the Pebble app bound, and sending is rare, so close it every time.
        val sender = DefaultPebbleSender(context)
        val results = try {
            sender.request()
        } finally {
            try {
                sender.close()
            } catch (e: IllegalArgumentException) {
                // PebbleKit 1.3.2 unbinds even when there is no Pebble app that it could bind to.
                Log.i(TAG, "no Pebble app to disconnect from")
            }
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
