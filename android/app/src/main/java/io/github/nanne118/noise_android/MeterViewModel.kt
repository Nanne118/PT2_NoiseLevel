package io.github.nanne118.noise_android

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.nanne118.noise_android.data.ChartData
import io.github.nanne118.noise_android.data.ChartRange
import io.github.nanne118.noise_android.data.PHONE
import io.github.nanne118.noise_android.data.Sample
import io.github.nanne118.noise_android.data.WATCH
import io.github.nanne118.noise_android.data.splitAtGaps
import io.github.nanne118.noise_android.data.toBuckets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class MeterState(
    val levelDb: Double? = null,
    val peakDb: Double? = null,
    val limitDb: Int = 80,
    val loud: Boolean = false,
    /** The mic delivers only zeros: Android silences it during calls or when it is blocked. */
    val silenced: Boolean = false,
    val error: String? = null,
)

data class WatchView(
    val live: Boolean = false,
    val levelDb: Double? = null,
    val peakDb: Double? = null,
    /** Waiting for the watch to react to a button on the phone. */
    val busy: Boolean = false,
    val message: String? = null,
)

/** "Loud" starts at the limit and ends only 1 dB below it, so it does not flicker. */
fun isLoud(levelDb: Double?, limitDb: Int, wasLoud: Boolean): Boolean =
    levelDb != null && levelDb >= if (wasLoud) limitDb - 1.0 else limitDb.toDouble()

class MeterViewModel(app: Application) : AndroidViewModel(app) {
    private val samples = getApplication<NoiseApp>().samples
    private val settings = getApplication<NoiseApp>().settings
    private val link = getApplication<NoiseApp>().watchLink
    private val microphone = Microphone(app)
    private var job: Job? = null

    private val _state = MutableStateFlow(MeterState(limitDb = settings.limitDb.value))
    val state = _state.asStateFlow()

    private data class Request(val busy: Boolean = false, val message: String? = null)
    private val request = MutableStateFlow(Request())

    // Ticks, because a watch that goes silent sends nothing that would update the screen.
    private val ticker = flow { while (true) { emit(Unit); delay(1_000) } }
    val watch = combine(link.state, request, ticker) { state, request, _ ->
        val live = state.isLive()
        WatchView(
            live, state.levelDb.takeIf { live }, state.peakDb.takeIf { live },
            request.busy, request.message.takeIf { !live },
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

    init {
        viewModelScope.launch {
            settings.limitDb.collect { db ->
                _state.update { it.copy(limitDb = db, loud = isLoud(it.levelDb, db, false)) }
            }
        }
    }

    fun start() {
        val previous = job
        job = viewModelScope.launch {
            previous?.cancelAndJoin()
            _state.update { it.copy(error = null, silenced = false) }
            val meter = LevelMeter(Microphone.SAMPLE_RATE, microphone.nominalOffsetDb)
            val seconds = SecondAverager(Microphone.SAMPLE_RATE)
            var blocks = 0
            var highest: Double? = null
            var onlyZeros = true
            try {
                microphone.capture { samples, count ->
                    meter.process(samples, count)
                    val zeros = (0 until count).all { samples[it].toInt() == 0 }
                    onlyZeros = onlyZeros && zeros
                    // A silenced microphone gives a gap in the graph, not a quiet room.
                    if (!zeros) meter.blockPower?.let { power ->
                        seconds.add(power, count, now())?.let { store(it.timestamp, meter.toDb(it.power)) }
                    }
                    meter.levelDb?.let { highest = maxOf(highest ?: it, it) }
                    if (++blocks % BLOCKS_PER_UPDATE == 0) {
                        publish(meter.levelDb, highest, onlyZeros)
                        highest = null
                        onlyZeros = true
                    }
                }
            } catch (e: IllegalStateException) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.update { it.copy(error = e.message, levelDb = null, loud = false) }
            }
        }
    }

    fun stop() {
        job?.cancel()
        _state.update { it.copy(levelDb = null, loud = false) }
    }

    fun resetPeak() = _state.update { it.copy(peakDb = it.levelDb) }

    fun setLimit(db: Int) = settings.setLimit(db)

    fun setRange(value: ChartRange) { range.value = value }

    fun openWatchApp() {
        if (request.value.busy) return
        viewModelScope.launch {
            request.value = Request(busy = true)
            request.value = Request(message = link.openWatchApp() ?: "Opened. Waiting for the first level...")
        }
    }

    private fun now() = System.currentTimeMillis() / 1000

    private fun store(timestamp: Long, db: Double) {
        viewModelScope.launch {
            samples.insert(listOf(Sample(PHONE, timestamp, (db * 10).roundToInt())))
        }
    }

    private suspend fun loadChart(range: ChartRange): ChartData {
        val from = now() - range.seconds
        suspend fun lines(source: String) =
            splitAtGaps(toBuckets(samples.since(source, from), range.bucket), range.bucket)
        return ChartData(range, from, lines(PHONE), lines(WATCH))
    }

    private fun publish(level: Double?, highest: Double?, silenced: Boolean) {
        if (job?.isActive != true) return
        _state.update {
            if (silenced) {
                it.copy(levelDb = null, loud = false, silenced = true)
            } else {
                it.copy(
                    levelDb = level,
                    peakDb = listOfNotNull(it.peakDb, highest).maxOrNull(),
                    loud = isLoud(level, it.limitDb, it.loud),
                    silenced = false,
                )
            }
        }
    }

    private companion object {
        const val BLOCKS_PER_UPDATE = 25 // 0.5 s, as on the watch
    }
}
