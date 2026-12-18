package io.github.nanne118.noise_android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.graphics.toArgb
import io.github.nanne118.noise_android.data.exposureToday
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Keeps measuring while the app is not on screen. Android allows that only with a notification, and
 * only when it is started from the screen; so after a restart of the phone it stays off.
 *
 * The notification asks to be a "Live Update" (Android 16 and later): a chip with the level in the
 * status bar. Whether it is shown that way is up to the phone and the user's settings.
 */
class MeasureService : Service() {
    private val app get() = application as NoiseApp
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var updates: Job? = null

    private data class Content(val level: String, val text: String, val loud: Boolean)

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            startForeground(
                ID, notification(Content("--", "Starting...", false)),
                if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                else ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST,
            )
        } catch (e: RuntimeException) {
            // Not allowed: no microphone permission, or not started from the screen.
            Log.w(TAG, "cannot measure in the background", e)
            stopSelf()
            return START_NOT_STICKY
        }
        app.meter.setBackground(true)
        if (updates == null) updates = scope.launch { keepUpToDate() }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        app.meter.setBackground(false)
    }

    private suspend fun keepUpToDate() {
        val power = getSystemService(PowerManager::class.java)
        val manager = getSystemService(NotificationManager::class.java)
        var shown: Content? = null
        var dose = 0
        var doseAt: Long? = null
        while (true) {
            // With the screen off nobody sees it, and every update costs battery.
            if (power.isInteractive) {
                val state = app.meter.state.value
                val now = SystemClock.elapsedRealtime()
                if (doseAt == null || now - doseAt > 60_000) {
                    dose = (app.samples.exposureToday(state.limitDb).dose * 100).toInt()
                    doseAt = now
                }
                val status = when {
                    state.error != null -> "Microphone problem. Open Noise to try again."
                    state.silenced -> "The microphone is blocked, for example by a call."
                    state.loud -> "Loud: at or above your limit of ${state.limitDb} dBA."
                    else -> "OK: below your limit of ${state.limitDb} dBA."
                }
                val content = Content(
                    state.levelDb?.roundToInt()?.toString() ?: "--",
                    "$status Safe amount used today: $dose%", state.loud,
                )
                if (content != shown) {
                    manager.notify(ID, notification(content))
                    shown = content
                }
            }
            delay(2_000)
        }
    }

    private fun notification(content: Content): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            // Low: no sound. Not lower, because then Android does not show it as a Live Update.
            NotificationChannel(CHANNEL, "Background measuring", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, MeasureService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val icon = Icon.createWithResource(this, R.drawable.ic_tab_meter)
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(icon)
            .setContentTitle("${content.level} dBA")
            .setContentText(content.text)
            .setStyle(Notification.BigTextStyle().bigText(content.text))
            .setColor((if (content.loud) Loud else Ok).toArgb())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(icon, "Stop", stop).build())
            // Swiping it away also stops: never measure without anything to show for it.
            .setDeleteIntent(stop)
            // As an extra, because the function for it is newer than Android 16 itself.
            .addExtras(Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
        if (Build.VERSION.SDK_INT >= 31) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        if (Build.VERSION.SDK_INT >= 36) builder.setShortCriticalText("${content.level} dBA")
        return builder.build()
    }

    companion object {
        private const val TAG = "MeasureService"
        private const val ID = 1
        private const val CHANNEL = "measuring"
        private const val ACTION_STOP = "stop"

        fun start(context: Context) {
            context.startForegroundService(Intent(context, MeasureService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MeasureService::class.java))
        }
    }
}
