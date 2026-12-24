package io.github.nanne118.noise_android

import android.app.Application
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.nanne118.noise_android.data.COMPARE_WINDOW_SECONDS
import io.github.nanne118.noise_android.data.ChartData
import io.github.nanne118.noise_android.data.ChartRange
import io.github.nanne118.noise_android.data.Comparison
import io.github.nanne118.noise_android.data.Exposure
import io.github.nanne118.noise_android.data.PHONE
import io.github.nanne118.noise_android.data.WATCH
import io.github.nanne118.noise_android.data.compare
import io.github.nanne118.noise_android.data.exposureToday
import io.github.nanne118.noise_android.data.splitAtGaps
import io.github.nanne118.noise_android.data.toBuckets
import io.github.nanne118.noise_android.data.writeCsv
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class WatchView(
    val appOpen: Boolean = false,
    val live: Boolean = false,
    val levelDb: Double? = null,
    val peakDb: Double? = null,
    /** Waiting for the watch to react to a button on the phone. */
    val busy: Boolean = false,
    val message: String? = null,
    val offsetDb: Double? = null,
    val calibrated: Boolean = false,
    val comparison: Comparison = Comparison(),
)

data class ExportState(val busy: Boolean = false, val message: String? = null)

class MeterViewModel(app: Application) : AndroidViewModel(app) {
    private val samples = getApplication<NoiseApp>().samples
    private val settings = getApplication<NoiseApp>().settings
    private val link = getApplication<NoiseApp>().watchLink
    private val meter = getApplication<NoiseApp>().meter
    private val resolver = app.contentResolver
    val state = meter.state

    private data class Request(val busy: Boolean = false, val message: String? = null)
    private val request = MutableStateFlow(Request())

    // Ticks, because a watch that goes silent sends nothing that would update the screen.
    private val ticker = flow { while (true) { emit(Unit); delay(1_000) } }
    val watch = combine(link.state, request, ticker) { state, request, _ ->
        val live = state.isLive()
        WatchView(
            state.appOpen, live, state.levelDb.takeIf { live }, state.peakDb.takeIf { live },
            request.busy, request.message, state.offsetDb, state.calibrated,
            if (live) compareSince(maxOf(state.offsetSince, now() - COMPARE_WINDOW_SECONDS)) else Comparison(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), WatchView())

    private val range = MutableStateFlow(ChartRange.MINUTES_5)

    // Read again at a fixed pace, not on every insert: the time axis moves on without new data too.
    // WhileSubscribed stops this when the app is not on screen.
    @OptIn(ExperimentalCoroutinesApi::class)
    val chart = range.flatMapLatest { range ->
        flow { while (true) { emit(loadChart(range)); delay(range.refreshMs) } }
    }.flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), ChartData(range.value, now() - range.value.seconds))

    val exposure = combine(settings.limitDb, flow { while (true) { emit(Unit); delay(5_000) } }) { limit, _ ->
        samples.exposureToday(limit)
    }.flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), Exposure())

    private val _export = MutableStateFlow(ExportState())
    val export = _export.asStateFlow()

    init {
        // This app may have started after Noise on the watch, and missed what it said then.
        viewModelScope.launch { link.askCalibration() }
    }

    fun setVisible(visible: Boolean) = meter.setVisible(visible)

    fun retry() = meter.start()

    fun resetPeak() = meter.resetPeak()

    fun setLimit(db: Int) = settings.setLimit(db)

    fun setRange(value: ChartRange) { range.value = value }

    fun openWatchApp() {
        if (request.value.busy) return
        viewModelScope.launch {
            request.value = Request(busy = true)
            val error = link.openWatchApp()
            if (error != null) {
                show(error)
            } else {
                val waiting = Request(message = "Opened. Waiting for the first level...")
                request.value = waiting
                withTimeoutOrNull(10_000) { link.state.first { it.isLive() } }
                request.compareAndSet(waiting, Request())
            }
        }
    }

    /** Changes the watch's calibration by [db], starting from the offset the watch reported. */
    fun adjustWatch(db: Double) {
        val offset = link.state.value.offsetDb ?: return
        calibrate { link.setOffset((offset + db).coerceIn(0.0, 200.0)) } // the range the watch accepts
    }

    fun matchWatchToPhone() = watch.value.comparison.takeIf { it.steady }?.differenceDb?.let(::adjustWatch)

    fun resetWatchCalibration() = calibrate { link.clearOffset() }

    private fun calibrate(send: suspend () -> String?) {
        if (request.value.busy) return
        viewModelScope.launch {
            request.value = Request(busy = true, message = "Sending to the watch...")
            show(send() ?: "Confirmed by the watch.")
        }
    }

    /**
     * Shows a result long enough to read. It must not stay: "no watch is connected" may be out of
     * date seconds later, and the calibration card needs the room for the match.
     */
    private suspend fun show(message: String) {
        val result = Request(message = message)
        request.value = result
        delay(5_000)
        request.compareAndSet(result, Request())
    }

    /** Writes the stored levels to [uri], a new file that the user just chose a place for. */
    fun exportCsv(uri: Uri) {
        if (_export.value.busy) return
        _export.value = ExportState(busy = true)
        viewModelScope.launch {
            val message = withContext(Dispatchers.IO) {
                try {
                    val out = checkNotNull(resolver.openOutputStream(uri, "wt")) { "no output stream" }
                    val seconds = out.bufferedWriter().use { samples.writeCsv(it, now()) }
                    if (seconds == 0) deleteFile(uri)
                    if (seconds == 0) "Nothing to export yet." else "Saved: %,d seconds of levels.".format(seconds)
                } catch (e: Exception) {
                    deleteFile(uri) // half a file would look like a complete one
                    if (e is CancellationException) throw e
                    Log.w("MeterViewModel", "export failed", e)
                    "Could not save the file. Try another place."
                }
            }
            _export.value = ExportState(message = message)
        }
    }

    private fun deleteFile(uri: Uri) {
        // Not every storage app can delete.
        runCatching { DocumentsContract.deleteDocument(resolver, uri) }
    }

    private suspend fun compareSince(from: Long) = compare(samples.since(PHONE, from), samples.since(WATCH, from))

    private fun now() = System.currentTimeMillis() / 1000

    private suspend fun loadChart(range: ChartRange): ChartData {
        val from = now() - range.seconds
        suspend fun lines(source: String) =
            splitAtGaps(toBuckets(samples.since(source, from), range.bucket), range.bucket)
        return ChartData(range, from, lines(PHONE), lines(WATCH))
    }
}
