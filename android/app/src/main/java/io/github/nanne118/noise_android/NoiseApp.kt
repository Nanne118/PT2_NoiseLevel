package io.github.nanne118.noise_android

import android.app.Application
import android.util.Log
import androidx.room.Room
import io.github.nanne118.noise_android.data.KEEP_DAYS
import io.github.nanne118.noise_android.data.MIGRATION_1_2
import io.github.nanne118.noise_android.data.NoiseDatabase
import io.github.nanne118.noise_android.watch.WatchLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Holds what the screen and the watch service share. The Pebble app can start the watch service
 * without any screen open, so these cannot live in a ViewModel.
 */
class NoiseApp : Application() {
    val settings by lazy { Settings(this) }
    val samples by lazy {
        Room.databaseBuilder(this, NoiseDatabase::class.java, "noise.db")
            .addMigrations(MIGRATION_1_2).build().samples()
    }
    val meter by lazy { NoiseMeter(this, samples, settings) }
    val watchLink by lazy { WatchLink(this, samples, settings) }

    override fun onCreate() {
        super.onCreate()
        // Here and not in the meter: levels from the watch also come in without it. Repeated,
        // because measuring in the background can keep the app running for days.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            while (true) {
                val moved = samples.summarizeBefore(System.currentTimeMillis() / 1000 - KEEP_DAYS * 86_400L)
                if (moved > 0) Log.i("NoiseApp", "summarised and deleted $moved levels older than $KEEP_DAYS days")
                delay(3_600_000)
            }
        }
    }
}
