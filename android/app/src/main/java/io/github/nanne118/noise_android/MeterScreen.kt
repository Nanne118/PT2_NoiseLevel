package io.github.nanne118.noise_android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.nanne118.noise_android.data.COMPARE_MIN_DB
import io.github.nanne118.noise_android.data.COMPARE_MIN_SECONDS
import io.github.nanne118.noise_android.data.ChartData
import io.github.nanne118.noise_android.data.ChartRange
import kotlin.math.roundToInt

private val Ok = Color(0xFF5BD975)
private val Loud = Color(0xFFFFE08A)
private val Unlit = Color(0xFF3A3F44)
private val Card = Color(0xFF1B1E21)

private const val BAR_MIN = 30
private const val BAR_MAX = 120
private const val SEGMENTS = 30 // 3 dB each

@Composable
fun NoiseTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Ok, onPrimary = Color.Black, background = Color.Black, surface = Color.Black,
    ),
) {
    Surface(Modifier.fillMaxSize(), content = content)
}

@Composable
private fun Page(content: @Composable () -> Unit) = Column(
    Modifier
        .fillMaxSize()
        .safeDrawingPadding()
        .verticalScroll(rememberScrollState())
        .padding(24.dp),
    verticalArrangement = Arrangement.spacedBy(20.dp),
) {
    Text("Noise", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    content()
}

@Composable
fun MeterScreen(
    state: MeterState, watch: WatchView, chart: ChartData,
    onLimit: (Int) -> Unit, onResetPeak: () -> Unit, onRetry: () -> Unit,
    onRange: (ChartRange) -> Unit, onOpenWatch: () -> Unit,
    onAdjustWatch: (Double) -> Unit, onMatchWatch: () -> Unit, onResetWatch: () -> Unit,
) = Page {
    Row {
        Text(
            state.levelDb?.roundToInt()?.toString() ?: "--",
            Modifier.alignByBaseline(), fontSize = 112.sp, fontWeight = FontWeight.Bold,
        )
        Text(" dBA", Modifier.alignByBaseline(), fontSize = 32.sp, fontWeight = FontWeight.Bold)
    }
    LevelBar(state)
    StatusCard(state)
    if (state.error != null) Button(onRetry) { Text("Try again") }

    WatchCard(watch, onOpenWatch)
    LevelChart(chart, state.limitDb, onRange)
    if (watch.appOpen && watch.offsetDb != null) {
        CalibrationCard(watch, watch.offsetDb, onAdjustWatch, onMatchWatch, onResetWatch)
    }

    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(
            "Peak ${state.peakDb?.roundToInt()?.let { "$it dBA" } ?: "--"}",
            style = MaterialTheme.typography.titleLarge,
        )
        OutlinedButton(onResetPeak) { Text("Reset peak") }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Limit", style = MaterialTheme.typography.titleLarge)
        // A custom limit can come from the watch; show it as a third choice.
        for (db in listOf(80, 85, state.limitDb).distinct()) {
            FilterChip(state.limitDb == db, { onLimit(db) }, { Text("$db dBA") })
        }
    }
    Spacer(Modifier.height(8.dp))
    Text(
        "Approximate: this phone's microphone is not calibrated yet. " +
            "Noise measures only while it is open. It keeps one level per second on this phone for " +
            "the graph. Audio is never stored or sent.\n\n" +
            "${BuildConfig.VERSION_NAME} build ${BuildConfig.VERSION_CODE} (${BuildConfig.GIT_COMMIT})",
        style = MaterialTheme.typography.bodyMedium, color = Color.Gray,
    )
}

@Composable
private fun WatchCard(watch: WatchView, onOpenWatch: () -> Unit) = Column(
    Modifier.fillMaxWidth().background(Card, RoundedCornerShape(20.dp)).padding(20.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text("Watch", style = MaterialTheme.typography.titleLarge)
        // "dB", not "dBA": the watch only cuts the lowest tones, it does not A-weight.
        if (watch.live) {
            Text(
                "${watch.levelDb?.roundToInt()} dB",
                style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
            )
        }
    }
    if (watch.live) {
        Text(
            "Peak ${watch.peakDb?.roundToInt() ?: "--"} dB. Deep sounds read higher than on the phone.",
            color = Color.Gray,
        )
    } else {
        // A notification over the app takes the microphone away from it.
        val reason = if (watch.appOpen) {
            "Noise is open on the watch but not measuring. Something may be in front of it: press BACK on the watch."
        } else {
            watch.message ?: "Not measuring. Noise has to be open on the watch."
        }
        Text(reason, color = Color.Gray)
        Button(onOpenWatch, enabled = !watch.busy) {
            Text(if (watch.busy) "Opening..." else "Open on the watch")
        }
    }
}

@Composable
private fun CalibrationCard(
    watch: WatchView, offsetDb: Double,
    onAdjust: (Double) -> Unit, onMatch: () -> Unit, onReset: () -> Unit,
) = Column(
    Modifier.fillMaxWidth().background(Card, RoundedCornerShape(20.dp)).padding(20.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    Text("Watch calibration", style = MaterialTheme.typography.titleLarge)
    // Always what the watch reports, so this also shows whether a change got through.
    Text("Offset on the watch: %.1f dB (%s)".format(offsetDb, if (watch.calibrated) "set by phone" else "default"))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ onAdjust(-1.0) }, enabled = !watch.busy) { Text("−1 dB") }
        OutlinedButton({ onAdjust(1.0) }, enabled = !watch.busy) { Text("+1 dB") }
        OutlinedButton(onReset, enabled = !watch.busy && watch.calibrated) { Text("Reset") }
    }
    val difference = watch.comparison.differenceDb
    Text(
        if (difference == null) {
            "To match the watch to the phone, keep them side by side with steady sound above " +
                "$COMPARE_MIN_DB dBA for $COMPARE_MIN_SECONDS seconds (now ${watch.comparison.seconds})."
        } else {
            "The phone reads %+.1f dB compared to the watch, over %d seconds.".format(difference, watch.comparison.seconds)
        },
        color = Color.Gray,
    )
    Button(onMatch, enabled = !watch.busy && difference != null) { Text("Match to phone") }
    watch.message?.let { Text(it) }
}

@Composable
private fun LevelBar(state: MeterState) = Column {
    val lit = if (state.loud) Loud else Ok
    Canvas(Modifier.fillMaxWidth().height(44.dp)) {
        val pitch = size.width / SEGMENTS
        fun fraction(db: Double) = ((db - BAR_MIN) / (BAR_MAX - BAR_MIN)).coerceIn(0.0, 1.0)
        val litCount = state.levelDb?.let { (fraction(it) * SEGMENTS).roundToInt() } ?: 0
        for (i in 0 until SEGMENTS) {
            drawRoundRect(
                if (i < litCount) lit else Unlit,
                Offset(i * pitch, size.height * 0.15f), Size(pitch * 0.7f, size.height * 0.7f),
                CornerRadius(pitch * 0.2f),
            )
        }
        fun marker(db: Double, color: Color, width: Float) = drawRect(
            color, Offset((fraction(db).toFloat() * size.width - width / 2).coerceIn(0f, size.width - width), 0f),
            Size(width, size.height),
        )
        marker(state.limitDb.toDouble(), Loud, 1.5.dp.toPx())
        state.peakDb?.let { marker(it, Color.White, 4.dp.toPx()) }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Text("$BAR_MIN", color = Color.Gray)
        Text("$BAR_MAX", color = Color.Gray)
    }
}

@Composable
private fun StatusCard(state: MeterState) {
    val (title, text) = when {
        state.error != null -> "Microphone problem" to state.error
        state.silenced -> "Microphone is silent" to
            "Android is blocking it, for example during a call or when microphone access is off."
        state.levelDb == null -> "Starting..." to "Listening to the room."
        state.loud -> "⚠ Loud" to "At or above your limit of ${state.limitDb} dBA."
        else -> "✓ OK" to "Below your limit of ${state.limitDb} dBA."
    }
    val color = when {
        state.levelDb == null -> Color.LightGray
        state.loud -> Loud
        else -> Ok
    }
    Column(
        Modifier.fillMaxWidth().background(color, RoundedCornerShape(20.dp)).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, color = Color.Black, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(text, color = Color.Black, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun PermissionScreen(refused: Boolean, onAllow: () -> Unit, onOpenSettings: () -> Unit) = Page {
    Text("Noise needs the microphone", style = MaterialTheme.typography.headlineMedium)
    Text(
        "It listens to work out how loud it is around you. Audio is never stored or sent.",
        style = MaterialTheme.typography.bodyLarge,
    )
    Button(onAllow) { Text("Allow microphone") }
    if (refused) {
        Text("If nothing happens, allow the microphone under Permissions in the app settings.")
        OutlinedButton(onOpenSettings) { Text("Open app settings") }
    }
}
