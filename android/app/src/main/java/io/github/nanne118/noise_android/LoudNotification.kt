package io.github.nanne118.noise_android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.compose.ui.graphics.toArgb
import kotlin.math.roundToInt

/** Tells that it has been loud for 3 minutes. Sound and vibration follow the phone's own settings. */
class LoudNotification(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    /** False when the user blocked notifications, for the app or only for this alert. */
    fun isAllowed() = manager.areNotificationsEnabled() &&
        manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    fun show(averageDb: Double, limitDb: Int) {
        // Its own channel, so that it can be heard while the level in the status bar stays silent.
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Loud for 3 minutes", NotificationManager.IMPORTANCE_HIGH)
                .apply { enableVibration(true) }
        )
        val text = "The last 3 minutes were ${averageDb.roundToInt()} dBA on average. Your limit is $limitDb dBA."
        manager.notify(
            ID,
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_tab_meter)
                .setContentTitle("Loud for 3 minutes")
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setColor(Loud.toArgb())
                .setCategory(Notification.CATEGORY_STATUS)
                .setContentIntent(openApp(context))
                .setAutoCancel(true)
                .build(),
        )
    }

    private companion object {
        const val ID = 2 // 1 is MeasureService
        const val CHANNEL = "loud"
    }
}

/** Brings Noise to the front, as its icon does. */
fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
    context, 0,
    Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN)
        .addCategory(Intent.CATEGORY_LAUNCHER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    PendingIntent.FLAG_IMMUTABLE,
)
