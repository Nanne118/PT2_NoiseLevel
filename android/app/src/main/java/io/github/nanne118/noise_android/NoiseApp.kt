package io.github.nanne118.noise_android

import android.app.Application
import androidx.room.Room
import io.github.nanne118.noise_android.data.NoiseDatabase
import io.github.nanne118.noise_android.watch.WatchLink

/**
 * Holds what the screen and the watch service share. The Pebble app can start the watch service
 * without any screen open, so these cannot live in a ViewModel.
 */
class NoiseApp : Application() {
    val settings by lazy { Settings(this) }
    val samples by lazy {
        Room.databaseBuilder(this, NoiseDatabase::class.java, "noise.db").build().samples()
    }
    val meter by lazy { NoiseMeter(this, samples, settings) }
    val watchLink by lazy { WatchLink(this, samples, settings) }
}
