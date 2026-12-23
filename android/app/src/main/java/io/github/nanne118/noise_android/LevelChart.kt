package io.github.nanne118.noise_android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.nanne118.noise_android.data.ChartData
import io.github.nanne118.noise_android.data.ChartRange
import io.github.nanne118.noise_android.data.Point
import io.github.nanne118.noise_android.data.levelAt
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

// Blue and orange stay apart for colour-blind eyes, and neither is used for OK or Loud.
internal val PhoneLine = Color(0xFF338CED)
internal val WatchLine = Color(0xFFE76624)
internal val Grid = Color(0xFF2A2D30)
internal val Ink = Color(0xFFB0B4B8)

private val Clock = DateTimeFormatter.ofPattern("HH:mm:ss")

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
fun LevelChart(chart: ChartData, limitDb: Int, modifier: Modifier, onRange: (ChartRange?) -> Unit) = Column(
    modifier,
    verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    val range = chart.range
    val phone = chart.phone.flatten()
    val watch = chart.watch.flatten()
    // Touch the graph to read a moment in the past.
    var touched by remember { mutableStateOf<Long?>(null) }
    val moment = touched?.takeIf { it >= chart.from }

    RangeChips(range) { touched = null; onRange(it) }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        // Without a touch, the newest level.
        fun value(points: List<Point>): String =
            levelAt(points, moment ?: (chart.from + range.seconds), range.bucket)?.roundToInt()?.toString() ?: "--"
        Legend(PhoneLine, "Phone ${value(phone)} dBA")
        Legend(WatchLine, "Watch ${value(watch)} dB")
        Text(moment?.let(::clock) ?: if (range.bucket > 1) "Latest" else "Now", color = Ink)
    }

    val measurer = rememberTextMeasurer()
    val background = MaterialTheme.colorScheme.background
    val labelStyle = TextStyle(color = Ink, fontSize = 12.sp)
    val current by rememberUpdatedState(chart)
    val description = "Graph of the last ${range.seconds / 60} minutes: " + listOf("phone" to phone, "watch" to watch)
        .joinToString { (name, points) ->
            if (points.isEmpty()) "$name no data"
            else "$name ${points.minOf { it.db }.roundToInt()} to ${points.maxOf { it.db }.roundToInt()} decibels"
        }
    Canvas(
        Modifier.fillMaxWidth().weight(1f)
            .semantics { contentDescription = description }
            .pointerInput(Unit) {
                fun select(x: Float) {
                    val left = AXIS_WIDTH.dp.toPx()
                    val part = ((x - left) / (size.width - left)).coerceIn(0f, 1f)
                    touched = current.from + (part * current.range.seconds).toLong()
                }
                // Only horizontal drags: up and down must still scroll the page.
                detectHorizontalDragGestures(onDragEnd = { touched = null }, onDragCancel = { touched = null }) { change, _ ->
                    select(change.position.x)
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val left = AXIS_WIDTH.dp.toPx()
                    val part = ((offset.x - left) / (size.width - left)).coerceIn(0f, 1f)
                    touched = if (touched == null) current.from + (part * current.range.seconds).toLong() else null
                }
            },
    ) {
        val left = AXIS_WIDTH.dp.toPx()
        val top = 8.dp.toPx() // room for the upper half of the top label
        val bottom = size.height - 20.dp.toPx()
        val bounds = chartBounds((phone + watch).map { it.db }, limitDb)
        fun x(time: Long) = left + (time - chart.from).toFloat() / range.seconds * (size.width - left)
        fun y(db: Double) = ((bounds.endInclusive - db) / (bounds.endInclusive - bounds.start)).toFloat() * (bottom - top) + top

        for (db in bounds.start.toInt()..bounds.endInclusive.toInt() step 20) {
            drawLine(Grid, Offset(left, y(db.toDouble())), Offset(size.width, y(db.toDouble())), 1.dp.toPx())
            val label = measurer.measure("$db", labelStyle)
            drawText(label, topLeft = Offset(0f, y(db.toDouble()) - label.size.height / 2))
        }
        for (part in 0..2) {
            val time = chart.from + range.seconds * part / 2
            val label = measurer.measure(clock(time), labelStyle)
            val start = (x(time) - label.size.width / 2).coerceIn(left, size.width - label.size.width)
            drawText(label, topLeft = Offset(start, bottom + 4.dp.toPx()))
        }

        val limitY = y(limitDb.toDouble())
        val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
        drawLine(Ink, Offset(left, limitY), Offset(size.width, limitY), 1.5.dp.toPx(), pathEffect = dash)
        val limit = measurer.measure("Limit $limitDb", labelStyle)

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
        // Last and on a background, so that the lines do not run through the text.
        val limitAt = Offset(size.width - limit.size.width, limitY - limit.size.height - 2.dp.toPx())
        drawRect(background, limitAt, Size(limit.size.width.toFloat(), limit.size.height.toFloat()))
        drawText(limit, topLeft = limitAt)
        moment?.let { drawLine(Color.White, Offset(x(it), 0f), Offset(x(it), bottom), 1.dp.toPx()) }
    }
    // Always there, so that the graph does not change size with the range.
    Text(
        if (range.bucket > 1) "Average per ${range.bucket} seconds" else "Average per second",
        color = Ink, style = MaterialTheme.typography.bodySmall,
    )
}

internal const val AXIS_WIDTH = 32

/** The ranges of the graph, and the week, which is null. Wraps on a narrow screen or with large text. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RangeChips(selected: ChartRange?, onSelect: (ChartRange?) -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (option in ChartRange.entries + null) {
            FilterChip(option == selected, { onSelect(option) }, { Text(option?.label ?: "Week") })
        }
    }

private fun clock(seconds: Long): String = Clock.format(Instant.ofEpochSecond(seconds).atZone(ZoneId.systemDefault()))

@Composable
private fun Legend(color: Color, text: String) = Row(
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
) {
    Box(Modifier.size(10.dp).background(color, CircleShape))
    Text(text)
}
