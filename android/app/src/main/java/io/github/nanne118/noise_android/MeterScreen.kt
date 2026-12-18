package io.github.nanne118.noise_android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.nanne118.noise_android.data.COMPARE_MAX_SPREAD_DB
import io.github.nanne118.noise_android.data.COMPARE_MIN_DB
import io.github.nanne118.noise_android.data.COMPARE_MIN_SECONDS
import io.github.nanne118.noise_android.data.ChartData
import io.github.nanne118.noise_android.data.ChartRange
import io.github.nanne118.noise_android.data.Exposure
import kotlin.math.roundToInt

internal val Ok = Color(0xFF5BD975)
internal val Loud = Color(0xFFFFE08A)
internal val Unlit = Color(0xFF3A3F44)
internal val Card = Color(0xFF1B1E21)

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

enum class Tab(val label: String, val icon: Int) {
    METER("Meter", R.drawable.ic_tab_meter),
    GRAPH("Graph", R.drawable.ic_tab_graph),
    SETTINGS("Settings", R.drawable.ic_tab_settings),
}

/** The bottom tabs, with [content] above them. */
@Composable
fun Tabs(selected: Tab, onSelect: (Tab) -> Unit, content: @Composable () -> Unit) = Scaffold(
    bottomBar = {
        NavigationBar {
            for (tab in Tab.entries) {
                NavigationBarItem(
                    tab == selected, { onSelect(tab) },
                    icon = { Icon(painterResource(tab.icon), contentDescription = null) }, // the label says it
                    label = { Text(tab.label) },
                )
            }
        }
    },
    contentWindowInsets = WindowInsets.safeDrawing,
) { padding ->
    // Consumed, so that Page does not leave room for the system bars a second time.
    Box(Modifier.padding(padding).consumeWindowInsets(padding)) { content() }
}

@Composable
fun GraphScreen(chart: ChartData, exposure: Exposure, limitDb: Int, onRange: (ChartRange) -> Unit) = Page {
    LevelChart(chart, limitDb, onRange)
    ExposureCard(exposure, limitDb)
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
    state: MeterState, watch: WatchView,
    onResetPeak: () -> Unit, onRetry: () -> Unit, onOpenWatch: () -> Unit,
) = Page {
    Row {
        Text(
            state.levelDb?.roundToInt()?.toString() ?: "--",
            Modifier.alignByBaseline(), fontSize = 112.sp, fontWeight = FontWeight.Bold,
        )
        Text(" dBA", Modifier.alignByBaseline(), fontSize = 32.sp, fontWeight = FontWeight.Bold)
    }
    Column {
        LevelBar(state.levelDb, state.peakDb, state.limitDb, if (state.loud) Loud else Ok, 44.dp)
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text("$BAR_MIN", color = Color.Gray)
            Text("$BAR_MAX", color = Color.Gray)
        }
    }
    WatchLevel(watch, state.limitDb, onOpenWatch)
    StatusCard(state)
    if (state.error != null) Button(onRetry) { Text("Try again") }

    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Column {
            Text(
                "Peak ${state.peakDb?.roundToInt()?.let { "$it dBA" } ?: "--"}",
                style = MaterialTheme.typography.titleLarge,
            )
            Text("Highest of the last minute", color = Color.Gray)
        }
        OutlinedButton(onResetPeak) { Text("Reset peak") }
    }
}

@Composable
fun SettingsScreen(
    limitDb: Int, watch: WatchView,
    onLimit: (Int) -> Unit, onOpenWatch: () -> Unit,
    onAdjustWatch: (Double) -> Unit, onMatchWatch: () -> Unit, onResetWatch: () -> Unit,
) = Page {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Limit", style = MaterialTheme.typography.titleLarge)
        // A custom limit can come from the watch; show it as a third choice.
        for (db in listOf(80, 85, limitDb).distinct()) {
            FilterChip(limitDb == db, { onLimit(db) }, { Text("$db dBA") })
        }
    }
    CalibrationCard(watch, onOpenWatch, onAdjustWatch, onMatchWatch, onResetWatch)
    Spacer(Modifier.height(8.dp))
    Text(
        "Approximate: this phone's microphone is not calibrated yet. Deep sounds read higher on the watch. " +
            "Noise measures only while it is open. It keeps one level per second on this phone for " +
            "the graph and the safe amount. Audio is never stored or sent.\n\n" +
            "${BuildConfig.VERSION_NAME} build ${BuildConfig.VERSION_CODE} (${BuildConfig.GIT_COMMIT})",
        style = MaterialTheme.typography.bodyMedium, color = Color.Gray,
    )
}

/**
 * The watch's level under the phone's, on the same scale so that the two can be compared. Smaller
 * and in the watch's colour from the graph, so that it is clear which one is the phone.
 */
@Composable
private fun WatchLevel(watch: WatchView, limitDb: Int, onOpenWatch: () -> Unit) = Column(
    verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Text("Watch", Modifier.alignByBaseline(), style = MaterialTheme.typography.titleMedium)
        // "dB", not "dBA": the watch only cuts the lowest tones, it does not A-weight.
        Text(
            "${watch.levelDb?.roundToInt() ?: "--"} dB",
            Modifier.alignByBaseline(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
        )
    }
    LevelBar(watch.levelDb, watch.peakDb, limitDb, WatchLine, 22.dp)
    if (!watch.live) {
        // A notification over the app takes the microphone away from it.
        val reason = if (watch.appOpen) {
            "Noise is open on the watch but not measuring. Something may be in front of it: press BACK on the watch."
        } else {
            watch.message ?: "Not measuring. Noise has to be open on the watch."
        }
        Text(reason, color = Color.Gray)
        OutlinedButton(onOpenWatch, enabled = !watch.busy) {
            Text(if (watch.busy) "Opening..." else "Open on the watch")
        }
    }
}

@Composable
private fun CalibrationCard(
    watch: WatchView, onOpenWatch: () -> Unit,
    onAdjust: (Double) -> Unit, onMatch: () -> Unit, onReset: () -> Unit,
) = Column(
    Modifier.fillMaxWidth().background(Card, RoundedCornerShape(20.dp)).padding(20.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    Text("Watch calibration", style = MaterialTheme.typography.titleLarge)
    val offsetDb = watch.offsetDb
    if (!watch.appOpen || offsetDb == null) {
        // The watch app takes and confirms a change only while it is open.
        Text(watch.message ?: "Noise has to be open on the watch to calibrate it.", color = Color.Gray)
        OutlinedButton(onOpenWatch, enabled = !watch.busy) {
            Text(if (watch.busy) "Opening..." else "Open on the watch")
        }
        return@Column
    }
    // Always what the watch reports, so this also shows whether a change got through.
    Text("Offset on the watch: %.1f dB (%s)".format(offsetDb, if (watch.calibrated) "set by phone" else "default"))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ onAdjust(-1.0) }, enabled = !watch.busy) { Text("−1 dB") }
        OutlinedButton({ onAdjust(1.0) }, enabled = !watch.busy) { Text("+1 dB") }
        OutlinedButton(onReset, enabled = !watch.busy && watch.calibrated) { Text("Reset") }
    }
    val comparison = watch.comparison
    Text(
        when {
            comparison.differenceDb == null ->
                "To match the watch to the phone, keep them side by side with steady sound above " +
                    "$COMPARE_MIN_DB dBA, such as a fan, for $COMPARE_MIN_SECONDS seconds (now ${comparison.seconds})."
            !comparison.steady ->
                ("Too unsteady to match: the difference between phone and watch varied by %.1f dB in the last " +
                    "minute, and %.0f is the most allowed. Use steady sound, such as a fan, and keep both still.")
                    .format(comparison.spreadDb, COMPARE_MAX_SPREAD_DB)
            else -> "Steady enough. The phone reads %+.1f dB compared to the watch, over %d seconds."
                .format(comparison.differenceDb, comparison.seconds)
        },
        color = Color.Gray,
    )
    Button(onMatch, enabled = !watch.busy && comparison.steady) { Text("Match to phone") }
    watch.message?.let { Text(it) }
}

@Composable
private fun LevelBar(levelDb: Double?, peakDb: Double?, limitDb: Int, lit: Color, height: Dp) =
    Canvas(Modifier.fillMaxWidth().height(height)) {
        val pitch = size.width / SEGMENTS
        fun fraction(db: Double) = ((db - BAR_MIN) / (BAR_MAX - BAR_MIN)).coerceIn(0.0, 1.0)
        val litCount = levelDb?.let { (fraction(it) * SEGMENTS).roundToInt() } ?: 0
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
        marker(limitDb.toDouble(), Loud, 1.5.dp.toPx())
        peakDb?.let { marker(it, Color.White, height.toPx() / 11) }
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
