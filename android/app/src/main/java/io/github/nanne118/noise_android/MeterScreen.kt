package io.github.nanne118.noise_android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.nanne118.noise_android.data.COMPARE_MAX_SPREAD_DB
import io.github.nanne118.noise_android.data.COMPARE_MIN_DB
import io.github.nanne118.noise_android.data.COMPARE_MIN_SECONDS
import io.github.nanne118.noise_android.data.ChartData
import io.github.nanne118.noise_android.data.Exposure
import io.github.nanne118.noise_android.data.GraphWindow
import io.github.nanne118.noise_android.data.KEEP_DAYS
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

private val ABOUT = listOf(
    "Accuracy" to "Levels are approximate: this phone's microphone is not calibrated yet, and real phones differ " +
        "by several dB. The watch reads deep sounds higher than the phone.",
    "When it measures" to "While Noise is open, or in the background if you switch that on. In a pocket or bag " +
        "the phone reads lower than what you hear.",
    "Alert" to "A notification when the average of the last 3 minutes reaches your limit. The next one comes only " +
        "after it has been 3 dB below the limit. Works while Noise measures. One very loud bang can also set it off.",
    "Privacy" to "Audio is never stored or sent. Noise keeps one level per second on this phone. " +
        "After $KEEP_DAYS days only a daily summary is left: how long each level lasted.",
)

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
fun GraphScreen(
    chart: ChartData, window: GraphWindow, exposure: Exposure, limitDb: Int,
    onView: (GraphView) -> Unit, control: WindowControl,
) = BoxWithConstraints {
    // The graph fills what is left, so nothing scrolls. Only a low window, as in landscape, has to.
    val fits = maxHeight >= 480.dp
    Page(scroll = !fits) {
        LevelChart(
            chart, window, limitDb, if (fits) Modifier.weight(1f) else Modifier.height(340.dp), onView, control,
        )
        ExposureCard(exposure, limitDb)
    }
}

@Composable
internal fun Page(scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier
        .fillMaxSize()
        .safeDrawingPadding()
        .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
        .padding(horizontal = 24.dp, vertical = 16.dp),
    verticalArrangement = Arrangement.spacedBy(20.dp),
) {
    Text("Noise", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    content()
}

@Composable
fun MeterScreen(
    state: MeterState, watch: WatchView,
    onResetPeak: () -> Unit, onRetry: () -> Unit, onOpenWatch: () -> Unit, onBackground: (Boolean) -> Unit,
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
    SwitchRow("Measure in background", state.background, onBackground)
}

@Composable
private fun SwitchRow(text: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange),
    Arrangement.SpaceBetween, Alignment.CenterVertically,
) {
    Text(text, style = MaterialTheme.typography.titleMedium)
    Switch(on, onCheckedChange = null) // the whole row reacts to a tap
}

@Composable
fun SettingsScreen(
    limitDb: Int, alert: Boolean, watch: WatchView, export: ExportState,
    onLimit: (Int) -> Unit, onAlert: (Boolean) -> Unit, onOpenWatch: () -> Unit,
    onAdjustWatch: (Double) -> Unit, onMatchWatch: () -> Unit, onResetWatch: () -> Unit, onExport: () -> Unit,
) = Page {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Limit", style = MaterialTheme.typography.titleLarge)
        // A custom limit can come from the watch; show it as a third choice.
        for (db in listOf(80, 85, limitDb).distinct()) {
            FilterChip(limitDb == db, { onLimit(db) }, { Text("$db dBA") })
        }
    }
    SwitchRow("Alert after 3 loud minutes", alert, onAlert)
    CalibrationCard(watch, onOpenWatch, onAdjustWatch, onMatchWatch, onResetWatch)
    ExportCard(export, onExport)
    var about by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Card).clickable { about = true }.padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "Version ${BuildConfig.VERSION_NAME} build ${BuildConfig.VERSION_CODE} (${BuildConfig.GIT_COMMIT})",
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
        )
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text("About the measurements")
            Icon(painterResource(R.drawable.ic_info), "Details", Modifier.size(20.dp), tint = Color.Gray)
        }
    }
    if (about) InfoDialog("About the measurements", ABOUT) { about = false }
}

@Composable
private fun ExportCard(export: ExportState, onExport: () -> Unit) = Column(
    Modifier.fillMaxWidth().background(Card, RoundedCornerShape(20.dp)).padding(20.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    Text("Export", style = MaterialTheme.typography.titleMedium)
    Text(
        export.message ?: "The levels of the last $KEEP_DAYS days, phone and watch, as a CSV file for a spreadsheet.",
        color = Color.Gray, minLines = 2, style = MaterialTheme.typography.bodyMedium,
    )
    OutlinedButton(onExport, enabled = !export.busy) { Text(if (export.busy) "Saving..." else "Save as CSV") }
}

/**
 * The watch's level under the phone's, on the same scale so that the two can be compared. Smaller
 * and in the watch's colour from the graph, so that it is clear which one is the phone. It keeps
 * its height when the watch stops, so that the rest of the screen does not jump.
 */
@Composable
private fun WatchLevel(watch: WatchView, limitDb: Int, onOpenWatch: () -> Unit) = Column(
    verticalArrangement = Arrangement.spacedBy(4.dp),
) {
    Row(Modifier.fillMaxWidth().height(48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Text("Watch", style = MaterialTheme.typography.titleMedium)
        if (watch.live) {
            // "dB", not "dBA": the watch only cuts the lowest tones, it does not A-weight.
            Text(
                "${watch.levelDb?.roundToInt() ?: "--"} dB", Modifier.weight(1f), textAlign = TextAlign.End,
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
            )
        } else {
            // A notification over the app takes the microphone away from it.
            val reason = watch.message ?: if (watch.appOpen) "Covered: press BACK on the watch" else "Not measuring"
            Text(reason, Modifier.weight(1f), Color.Gray, maxLines = 2, style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onOpenWatch, enabled = !watch.busy) { Text(if (watch.busy) "Opening..." else "Open") }
        }
    }
    LevelBar(watch.levelDb, watch.peakDb, limitDb, WatchLine, 22.dp)
}

/** Always the same rows, with room for the longest text, so that nothing jumps while it changes. */
@Composable
private fun CalibrationCard(
    watch: WatchView, onOpenWatch: () -> Unit,
    onAdjust: (Double) -> Unit, onMatch: () -> Unit, onReset: () -> Unit,
) = Column(
    Modifier.fillMaxWidth().background(Card, RoundedCornerShape(20.dp)).padding(20.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    // The watch app takes and confirms a change only while it is open.
    val ready = watch.appOpen && watch.offsetDb != null
    val enabled = ready && !watch.busy
    val comparison = watch.comparison
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Text("Watch calibration", Modifier.alignByBaseline(), style = MaterialTheme.typography.titleMedium)
        // Always what the watch reports, so this also shows whether a change got through.
        Text(
            if (ready) "%.1f dB".format(watch.offsetDb) else "--", Modifier.alignByBaseline(),
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ onAdjust(-1.0) }, enabled = enabled) { Text("−1 dB") }
        OutlinedButton({ onAdjust(1.0) }, enabled = enabled) { Text("+1 dB") }
        OutlinedButton(onReset, enabled = enabled && watch.calibrated) { Text("Reset") }
    }
    Text(
        when {
            watch.message != null -> watch.message
            !ready -> "Noise has to be open on the watch to calibrate it."
            comparison.differenceDb == null ->
                "Lay the watch next to the phone, with steady sound above $COMPARE_MIN_DB dBA such as a fan: " +
                    "${comparison.seconds} of $COMPARE_MIN_SECONDS seconds."
            !comparison.steady ->
                "Too unsteady to match: the difference varied by %.1f dB (%.0f at most). Keep both still, with steady sound."
                    .format(comparison.spreadDb, COMPARE_MAX_SPREAD_DB)
            else -> "Steady. The phone reads %+.1f dB compared to the watch.".format(comparison.differenceDb)
        },
        color = Color.Gray, minLines = 3, style = MaterialTheme.typography.bodyMedium,
    )
    if (ready) {
        Button(onMatch, enabled = enabled && comparison.steady) { Text("Match to phone") }
    } else {
        Button(onOpenWatch, enabled = !watch.busy) { Text(if (watch.busy) "Opening..." else "Open on the watch") }
    }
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
