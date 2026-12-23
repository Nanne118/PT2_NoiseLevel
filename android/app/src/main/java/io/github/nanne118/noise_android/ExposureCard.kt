package io.github.nanne118.noise_android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.nanne118.noise_android.data.DOSE_MIN_DB
import io.github.nanne118.noise_android.data.Exposure
import kotlin.math.roundToInt

/** Safe time left. More than the 8 hours of a working day says nothing extra. */
fun duration(seconds: Double): String =
    if ((seconds / 60).roundToInt() >= 8 * 60) "more than 8 hours" else length(seconds)

/** Rounded, because an estimate that counts down by the second looks more exact than it is. */
fun length(seconds: Double): String {
    val minutes = (seconds / 60).roundToInt()
    return when {
        seconds < 60 -> "less than a minute"
        minutes < 60 -> "$minutes min"
        else -> (minutes / 5 * 5).let { "${it / 60} h" + if (it % 60 == 0) "" else " ${it % 60} min" }
    }
}

/** Only the number and the bar. Tapping it opens the details and the explanation. */
@Composable
fun ExposureCard(exposure: Exposure, limitDb: Int) {
    var details by rememberSaveable { mutableStateOf(false) }
    val used = exposure.dose >= 1
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Card).clickable { details = true }.padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text(
                if (used) "⚠ Safe amount used up" else "Safe amount used today",
                Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
            )
            Text(
                "${(exposure.dose * 100).toInt()}%",
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
            )
            Icon(painterResource(R.drawable.ic_info), "Details", Modifier.size(20.dp), tint = Color.Gray)
        }
        LinearProgressIndicator(
            { exposure.dose.toFloat().coerceIn(0f, 1f) }, Modifier.fillMaxWidth(),
            color = if (used) Loud else Ok, trackColor = Unlit, drawStopIndicator = {},
        )
    }
    if (details) InfoDialog("Safe amount today", exposureDetails(exposure, limitDb)) { details = false }
}

private fun exposureDetails(exposure: Exposure, limitDb: Int): List<Pair<String, String>> {
    val recent = exposure.recentDb
    val left = exposure.secondsLeft
    val average = exposure.averageAboveLimit
    return listOf(
        "Time left" to when {
            exposure.dose >= 1 -> "Today's safe amount is used up. Avoid loud sound or protect your ears."
            recent == null -> "Listening for a moment to work it out."
            left == null -> "The last minute was ${recent.roundToInt()} dBA on average, too quiet to count."
            else -> "${duration(left)} at ${recent.roundToInt()} dBA, the average of the last minute."
        },
        "Above your limit of $limitDb dBA" to
            if (average == null) "Not today."
            else "${duration(exposure.secondsAboveLimit.toDouble())} today, ${average.roundToInt()} dBA on average.",
        "How it works" to "NIOSH guideline: 8 hours a day at 85 dBA, and half as long for every 3 dB more. Sound " +
            "below $DOSE_MIN_DB dBA does not count. Only what this phone measured is included.",
    )
}

/** Explanations live here, so that the screens themselves can stay short. */
@Composable
fun InfoDialog(title: String, sections: List<Pair<String, String>>, onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    confirmButton = { TextButton(onClose) { Text("Close") } },
    title = { Text(title) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(16.dp)) {
            for ((heading, text) in sections) {
                Column {
                    Text(heading, color = Color.White, fontWeight = FontWeight.Bold)
                    Text(text)
                }
            }
        }
    },
    containerColor = Card,
)
