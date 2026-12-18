package io.github.nanne118.noise_android

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.nanne118.noise_android.data.DOSE_MIN_DB
import io.github.nanne118.noise_android.data.Exposure
import kotlin.math.roundToInt

/** Rounded, because an estimate that counts down by the second looks more exact than it is. */
fun duration(seconds: Double): String {
    val minutes = (seconds / 60).roundToInt()
    return when {
        seconds < 60 -> "less than a minute"
        minutes < 60 -> "$minutes min"
        minutes >= 8 * 60 -> "more than 8 hours"
        else -> (minutes / 5 * 5).let { "${it / 60} h" + if (it % 60 == 0) "" else " ${it % 60} min" }
    }
}

@Composable
fun ExposureCard(exposure: Exposure, limitDb: Int) = Column(
    Modifier.fillMaxWidth().background(Card, RoundedCornerShape(20.dp)).padding(20.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    val used = exposure.dose >= 1
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Text("Safe amount used today", Modifier.alignByBaseline(), style = MaterialTheme.typography.titleMedium)
        Text(
            "${(exposure.dose * 100).toInt()}%", Modifier.alignByBaseline(),
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
        )
    }
    LinearProgressIndicator(
        { exposure.dose.toFloat().coerceIn(0f, 1f) }, Modifier.fillMaxWidth(),
        color = if (used) Loud else Ok, trackColor = Unlit,
    )
    val recent = exposure.recentDb
    val left = exposure.secondsLeft
    Text(
        when {
            used -> "⚠ Today's safe amount is used up. Avoid loud sound or protect your ears."
            recent == null -> "Listening for a moment to work out the time left."
            left == null -> "The last minute was ${recent.roundToInt()} dBA on average: too quiet to count."
            else -> "Time left today at ${recent.roundToInt()} dBA, the level of the last minute: ${duration(left)}."
        },
    )
    val average = exposure.averageAboveLimit
    Text(
        if (average == null) "No time above your limit of $limitDb dBA today."
        else "Above your limit of $limitDb dBA today: ${duration(exposure.secondsAboveLimit.toDouble())}, " +
            "${average.roundToInt()} dBA on average.",
    )
    Text(
        "NIOSH guideline: 8 hours a day at 85 dBA, and half as long for every 3 dB more. Counts from " +
            "$DOSE_MIN_DB dBA, and only what this phone measured while Noise was open. An estimate: the " +
            "phone's microphone is not calibrated.",
        color = Color.Gray, style = MaterialTheme.typography.bodySmall,
    )
}
