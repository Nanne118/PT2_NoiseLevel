package io.github.nanne118.noise_android

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The limit can be changed on the phone and on the watch, so both go through here. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _limitDb = MutableStateFlow(prefs.getInt("limit_db", 80))
    val limitDb = _limitDb.asStateFlow()

    private val _alert = MutableStateFlow(prefs.getBoolean("alert", true))
    /** Warn after 3 loud minutes. Only for the phone: the watch has its own setting. */
    val alert = _alert.asStateFlow()

    fun setAlert(on: Boolean) {
        prefs.edit { putBoolean("alert", on) }
        _alert.value = on
    }

    fun setLimit(db: Int) {
        prefs.edit { putInt("limit_db", db) }
        _limitDb.value = db
    }
}
