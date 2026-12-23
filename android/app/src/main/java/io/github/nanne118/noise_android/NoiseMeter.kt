package io.github.nanne118.noise_android

import android.content.Context
import android.os.SystemClock
import io.github.nanne118.noise_android.data.PHONE
import io.github.nanne118.noise_android.data.Sample
import io.github.nanne118.noise_android.data.SampleDao
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    /** [MeasureService] keeps measuring when the app is not on screen. */
    val background: Boolean = false,
)

/** "Loud" starts at the limit and ends only 1 dB below it, so it does not flicker. */
fun isLoud(levelDb: Double?, limitDb: Int, wasLoud: Boolean): Boolean =
    levelDb != null && levelDb >= if (wasLoud) limitDb - 1.0 else limitDb.toDouble()

/**
 * Measures while the app is on screen, or while [MeasureService] runs. There is one for the whole
 * app, so going from one to the other does not interrupt the measurement. Call it on the main thread.
 */
class NoiseMeter(context: Context, private val samples: SampleDao, private val settings: Settings) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val microphone = Microphone(context)
    private val peak = RollingPeak()
    private val alert = LoudAlert()
    private val notification = LoudNotification(context)
    private val unsaved = mutableListOf<Sample>()
    private var job: Job? = null
    private var visible = false

    private val _state = MutableStateFlow(MeterState(limitDb = settings.limitDb.value))
    val state = _state.asStateFlow()

    init {
        scope.launch {
            settings.limitDb.collect { db ->
                _state.update { it.copy(limitDb = db, loud = isLoud(it.levelDb, db, false)) }
            }
        }
    }

    fun setVisible(value: Boolean) {
        visible = value
        startOrStop()
        if (value) save() // the graph should show the latest seconds right away
    }

    fun setBackground(value: Boolean) {
        _state.update { it.copy(background = value) }
        startOrStop()
    }

    fun resetPeak() {
        peak.reset()
        _state.update { it.copy(peakDb = it.levelDb) }
    }

    private fun startOrStop() {
        val wanted = visible || state.value.background
        if (wanted && job?.isActive != true) {
            start()
        } else if (!wanted) {
            job?.cancel()
            save()
            _state.update { it.copy(levelDb = null, loud = false) }
        }
    }

    fun start() {
        val previous = job
        job = scope.launch {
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
                        seconds.add(power, count, System.currentTimeMillis() / 1000)
                            ?.let { store(it.timestamp, meter.toDb(it.power)) }
                    }
                    meter.levelDb?.let { highest = maxOf(highest ?: it, it) }
                    if (++blocks % BLOCKS_PER_UPDATE == 0) {
                        publish(meter.levelDb, highest, onlyZeros)
                        highest = null
                        onlyZeros = true
                    }
                }
            } catch (e: IllegalStateException) {
                if (e is CancellationException) throw e
                _state.update { it.copy(error = e.message, levelDb = null, loud = false) }
            }
        }
    }

    private fun store(timestamp: Long, db: Double) {
        scope.launch {
            unsaved += Sample(PHONE, timestamp, (db * 10).roundToInt())
            val limit = settings.limitDb.value
            alert.add(timestamp, db, limit, settings.alert.value)?.let { notification.show(it, limit) }
            // Nobody is looking at the graph in the background, so write less often to save battery.
            if (visible || unsaved.size >= BACKGROUND_BATCH) save()
        }
    }

    private fun save() {
        if (unsaved.isEmpty()) return
        val batch = unsaved.toList()
        unsaved.clear()
        scope.launch { samples.insert(batch) }
    }

    private fun publish(level: Double?, highest: Double?, silenced: Boolean) {
        if (job?.isActive != true) return
        val newPeak = highest?.let { peak.add(SystemClock.elapsedRealtime(), it) }
        _state.update {
            if (silenced) {
                it.copy(levelDb = null, loud = false, silenced = true)
            } else {
                it.copy(
                    levelDb = level,
                    peakDb = newPeak ?: it.peakDb,
                    loud = isLoud(level, it.limitDb, it.loud),
                    silenced = false,
                )
            }
        }
    }

    private companion object {
        const val BLOCKS_PER_UPDATE = 25 // 0.5 s, as on the watch
        const val BACKGROUND_BATCH = 30 // seconds
    }
}
