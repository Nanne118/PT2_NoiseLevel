package io.github.nanne118.noise_android

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * Reads the phone's microphone in 20 ms blocks. Samples live only in memory for one block:
 * audio is never stored or sent.
 */
class Microphone(context: Context) {
    // Unprocessed has no automatic gain, which would distort levels. Not every phone offers it.
    private val unprocessed = context.getSystemService(AudioManager::class.java)
        .getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"

    /**
     * Nominal dB between digital full scale and real sound, from the sensitivity that Android's
     * compatibility rules ask for: 94 dB gives -36 dBFS (unprocessed), 90 dB gives -22.35 dBFS
     * (voice recognition). Real phones differ by several dB; calibration comes later.
     */
    val nominalOffsetDb = if (unprocessed) 130.0 else 112.35

    /** Runs until cancelled. Throws IllegalStateException if the mic cannot be used. */
    @SuppressLint("MissingPermission") // the caller has checked RECORD_AUDIO
    suspend fun capture(onBlock: (samples: ShortArray, count: Int) -> Unit) = withContext(Dispatchers.IO) {
        val minBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        check(minBytes > 0) { "48 kHz recording is not supported" }
        val record = AudioRecord(
            if (unprocessed) MediaRecorder.AudioSource.UNPROCESSED
            else MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBytes, BLOCK * 2 * 10),
        )
        try {
            check(record.state == AudioRecord.STATE_INITIALIZED) { "The microphone did not start" }
            record.startRecording()
            check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "The microphone is busy" }
            val block = ShortArray(BLOCK)
            while (currentCoroutineContext().isActive) {
                val n = record.read(block, 0, BLOCK)
                check(n >= 0) { "Reading the microphone failed ($n)" }
                onBlock(block, n)
            }
        } finally {
            record.release()
        }
    }

    companion object {
        const val SAMPLE_RATE = 48_000
        const val BLOCK = SAMPLE_RATE / 50
    }
}
