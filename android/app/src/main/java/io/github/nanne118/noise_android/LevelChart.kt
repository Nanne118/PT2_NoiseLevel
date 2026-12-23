package io.github.nanne118.noise_android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.nanne118.noise_android.data.ChartData
import io.github.nanne118.noise_android.data.GraphWindow
import io.github.nanne118.noise_android.data.Point
import io.github.nanne118.noise_android.data.average
import io.github.nanne118.noise_android.data.levelAt
import io.github.nanne118.noise_android.data.tickStep
import io.github.nanne118.noise_android.data.ticks
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

// Blue and orange stay apart for colour-blind eyes, and neither is used for OK or Loud.
internal val PhoneLine = Color(0xFF338CED)
internal val WatchLine = Color(0xFFE76624)
internal val Grid = Color(0xFF2A2D30)
internal val Ink = Color(0xFFB0B4B8)

private val Clock = DateTimeFormatter.ofPattern("HH:mm:ss")
private val ShortClock = DateTimeFormatter.ofPattern("HH:mm")
private val DayDate = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
internal val ShortDay = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)

/** The buttons above the graph. In between, pinch. */
enum class GraphView(val label: String, val window: GraphWindow?) {
    NOW("Now", GraphWindow.NOW), DAY("Day", GraphWindow.DAY), WEEK("Week", null),
}

/** Whole tens around the data and the limit, so that the axis does not move with every sound. */
fun chartBounds(levels: List<Double>, limitDb: Int): ClosedFloatingPointRange<Double> {
    val low = minOf(levels.minOrNull() ?: 30.0, limitDb - 40.0)
    val high = maxOf(levels.maxOrNull() ?: 90.0, limitDb + 5.0)
    return floor(low / 10) * 10..ceil(high / 10) * 10
}

/**
 * Phone and watch on one time axis. Drawn on a Canvas, like the level bar: two lines with gaps are
 * little code, and a chart library would be one more thing to keep up to date.
 * The graph takes the height that [modifier] leaves after the rest.
 */
@Composable
fun LevelChart(
    chart: ChartData, window: GraphWindow, limitDb: Int, modifier: Modifier,
    onView: (GraphView) -> Unit, onZoom: (factor: Double, part: Double) -> Unit, onPan: (part: Double) -> Unit,
) = Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val from = window.startAt(chart.now)
    val to = window.endAt(chart.now)
    fun visible(lines: List<List<Point>>) = lines.flatten().filter { it.time >= from && it.time <= to }
    val phone = visible(chart.phone)
    val watch = visible(chart.watch)
    // Tap the graph to read a moment.
    var touched by remember { mutableStateOf<Double?>(null) }
    val moment = touched?.takeIf { it in from..to }

    ViewChips(GraphView.entries.find { it.window == window }, span(window, from, to)) { touched = null; onView(it) }
    // Without a tap: the newest level when looking at the last minutes, otherwise the average.
    val latest = window.end == null && window.seconds <= 1_200
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        fun value(points: List<Point>): String {
            val at = moment ?: to.takeIf { latest }
            val db = if (at == null) average(points) else levelAt(points, at.toLong(), chart.bucket)
            return db?.roundToInt()?.toString() ?: "--"
        }
        Legend(PhoneLine, "Phone ${value(phone)} dBA")
        Legend(WatchLine, "Watch ${value(watch)} dB")
        Text(
            when {
                moment != null -> clock(moment.toLong(), if (chart.bucket < 60) Clock else ShortClock)
                !latest -> "Average"
                chart.bucket > 1 -> "Latest"
                else -> "Now"
            },
            color = Ink, maxLines = 1,
        )
    }

    val measurer = rememberTextMeasurer()
    val background = MaterialTheme.colorScheme.background
    val labelStyle = TextStyle(color = Ink, fontSize = 12.sp)
    val start by rememberUpdatedState(from)
    val seconds by rememberUpdatedState(window.seconds)
    val zoom by rememberUpdatedState(onZoom)
    val pan by rememberUpdatedState(onPan)
    val description = "Graph, ${span(window, from, to).replace("\n", ", ")}: " + listOf("phone" to phone, "watch" to watch)
        .joinToString { (name, points) ->
            if (points.isEmpty()) "$name no data"
            else "$name ${points.minOf { it.db }.roundToInt()} to ${points.maxOf { it.db }.roundToInt()} decibels"
        }
    Canvas(
        Modifier.fillMaxWidth().weight(1f)
            .semantics { contentDescription = description }
            .pointerInput(Unit) {
                val left = AXIS_WIDTH.dp.toPx()
                detectZoomAndDrag { x, dx, factor ->
                    val width = size.width - left
                    if (factor != 1f) zoom(factor.toDouble(), ((x - left) / width).coerceIn(0f, 1f).toDouble())
                    if (dx != 0f) pan((dx / width).toDouble())
                }
            }
            .pointerInput(Unit) {
                val left = AXIS_WIDTH.dp.toPx()
                fun part(x: Float) = ((x - left) / (size.width - left)).coerceIn(0f, 1f).toDouble()
                detectTapGestures(onDoubleTap = { zoom(3.0, part(it.x)) }) { offset ->
                    val tapped = start + part(offset.x) * seconds
                    // A tap on the line takes it away again.
                    touched = tapped.takeUnless { old -> touched?.let { abs(it - old) < seconds * 0.05 } == true }
                }
            },
    ) {
        val left = AXIS_WIDTH.dp.toPx()
        val top = 8.dp.toPx() // room for the upper half of the top label
        val bottom = size.height - 20.dp.toPx()
        val zone = ZoneId.systemDefault()
        val bounds = chartBounds((phone + watch).map { it.db }, limitDb)
        fun x(time: Long) = left + ((time - from) / window.seconds).toFloat() * (size.width - left)
        fun y(db: Double) = ((bounds.endInclusive - db) / (bounds.endInclusive - bounds.start)).toFloat() * (bottom - top) + top

        for (db in bounds.start.toInt()..bounds.endInclusive.toInt() step 20) {
            drawLine(Grid, Offset(left, y(db.toDouble())), Offset(size.width, y(db.toDouble())), 1.dp.toPx())
            val label = measurer.measure("$db", labelStyle)
            drawText(label, topLeft = Offset(0f, y(db.toDouble()) - label.size.height / 2))
        }
        val offset = zone.rules.getOffset(Instant.ofEpochSecond(from.toLong())).totalSeconds.toLong()
        val format = if (tickStep(window.seconds) < 60) Clock else ShortClock
        for (time in ticks(from, to, offset)) {
            drawLine(Grid, Offset(x(time), top), Offset(x(time), bottom), 1.dp.toPx())
            // At midnight the new day says more than 00:00.
            val text = clock(time, ShortClock).takeIf { it != "00:00" || window.seconds < 7_200 }
                ?.let { clock(time, format) } ?: clock(time, ShortDay)
            val label = measurer.measure(text, labelStyle)
            val at = x(time) - label.size.width / 2
            // No room at the edge: rather no label than one in the wrong place.
            if (at >= left - 8.dp.toPx() && at + label.size.width <= size.width) {
                drawText(label, topLeft = Offset(at, bottom + 4.dp.toPx()))
            }
        }

        val limitY = y(limitDb.toDouble())
        val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
        drawLine(Ink, Offset(left, limitY), Offset(size.width, limitY), 1.5.dp.toPx(), pathEffect = dash)
        val limit = measurer.measure("Limit $limitDb", labelStyle)

        // More was read than fits, for dragging.
        clipRect(left, 0f, size.width, bottom) {
            for ((lines, color) in listOf(chart.phone to PhoneLine, chart.watch to WatchLine)) {
                for (line in lines) {
                    // A single point has no length to draw, so show it as a dot.
                    if (line.size == 1) drawCircle(color, 2.dp.toPx(), Offset(x(line[0].time), y(line[0].db)))
                    val path = Path()
                    line.forEachIndexed { i, point ->
                        if (i == 0) path.moveTo(x(point.time), y(point.db)) else path.lineTo(x(point.time), y(point.db))
                    }
                    drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
        // Last and on a background, so that the lines do not run through the text.
        val limitAt = Offset(size.width - limit.size.width, limitY - limit.size.height - 2.dp.toPx())
        drawRect(background, limitAt, Size(limit.size.width.toFloat(), limit.size.height.toFloat()))
        drawText(limit, topLeft = limitAt)
        moment?.let { drawLine(Color.White, Offset(x(it.toLong()), 0f), Offset(x(it.toLong()), bottom), 1.dp.toPx()) }
    }
    // Always there, so that the graph does not change size with the window.
    val per = when {
        chart.bucket == 1L -> "second"
        chart.bucket < 60 -> "${chart.bucket} s"
        else -> "${chart.bucket / 60} min"
    }
    Text(
        "1 point per $per. Pinch to zoom, drag to go back in time.",
        color = Ink, style = MaterialTheme.typography.bodySmall,
    )
}

internal const val AXIS_WIDTH = 32

/** How much time is shown, and which. */
private fun span(window: GraphWindow, from: Double, to: Double): String {
    val length = length(window.seconds)
    if (window.end == null) return "Last $length"
    val format = if (window.seconds < 600) Clock else ShortClock
    val (first, last) = listOf(from, to).map { clock(it.toLong(), ShortDay) }
    if (listOf(from, to).all { clock(it.toLong(), Clock) == "00:00:00" }) return "$length\n${clock(from.toLong(), DayDate)}"
    val end = if (last == first) "" else "$last "
    return "$length\n$first ${clock(from.toLong(), format)} – $end${clock(to.toLong(), format)}"
}

/** [span] says what the graph shows now: between the buttons, no button is lit. */
@Composable
internal fun ViewChips(selected: GraphView?, span: String, onSelect: (GraphView) -> Unit) =
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        for (view in GraphView.entries) {
            FilterChip(view == selected, { onSelect(view) }, { Text(view.label, maxLines = 1) })
        }
        Text(
            span, Modifier.weight(1f), color = Ink, textAlign = TextAlign.End, maxLines = 2,
            style = MaterialTheme.typography.bodySmall,
        )
    }

/**
 * Two fingers zoom, one or two drag sideways. Up and down with one finger is left alone, because
 * that scrolls the page on a low screen.
 */
private suspend fun PointerInputScope.detectZoomAndDrag(onChange: (x: Float, dx: Float, factor: Float) -> Unit) =
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var started = false
        var moved = Offset.Zero
        do {
            val event = awaitPointerEvent()
            if (!started) {
                if (event.changes.any { it.isConsumed }) break
                moved += event.calculatePan()
                started = event.changes.count { it.pressed } > 1 ||
                    abs(moved.x) > viewConfiguration.touchSlop && abs(moved.x) > abs(moved.y)
                if (!started && abs(moved.y) > viewConfiguration.touchSlop) break
            }
            if (started) {
                val centre = event.calculateCentroid()
                if (centre != Offset.Unspecified) onChange(centre.x, event.calculatePan().x, event.calculateZoom())
                event.changes.forEach { if (it.positionChanged()) it.consume() }
            }
        } while (event.changes.any { it.pressed })
    }

private fun clock(seconds: Long, format: DateTimeFormatter): String =
    format.format(Instant.ofEpochSecond(seconds).atZone(ZoneId.systemDefault()))

@Composable
private fun Legend(color: Color, text: String) = Row(
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
) {
    Box(Modifier.size(10.dp).background(color, CircleShape))
    Text(text)
}
