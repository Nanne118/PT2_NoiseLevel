package io.github.nanne118.noise_android

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MeterState(
    val levelDb: Double? = null,
    val peakDb: Double? = null,
    val limitDb: Int = 80,
    val loud: Boolean = false,
    /** The mic delivers only zeros: Android silences it during calls or when it is blocked. */
    val silenced: Boolean = false,
    val error: String? = null,
)

/** "Loud" starts at the limit and ends only 1 dB below it, so it does not flicker. */
fun isLoud(levelDb: Double?, limitDb: Int, wasLoud: Boolean): Boolean =
    levelDb != null && levelDb >= if (wasLoud) limitDb - 1.0 else limitDb.toDouble()

class MeterViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val microphone = Microphone(app)
    private var job: Job? = null

    private val _state = MutableStateFlow(MeterState(limitDb = prefs.getInt("limit_db", 80)))
    val state = _state.asStateFlow()

    fun start() {
        val previous = job
        job = viewModelScope.launch {
            previous?.cancelAndJoin()
            _state.update { it.copy(error = null, silenced = false) }
            val meter = LevelMeter(Microphone.SAMPLE_RATE, microphone.nominalOffsetDb)
            var blocks = 0
            var highest: Double? = null
            var onlyZeros = true
            try {
                microphone.capture { samples, count ->
                    meter.process(samples, count)
                    onlyZeros = onlyZeros && (0 until count).all { samples[it].toInt() == 0 }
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

    fun setLimit(db: Int) {
        prefs.edit { putInt("limit_db", db) }
        _state.update { it.copy(limitDb = db, loud = isLoud(it.levelDb, db, false)) }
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
