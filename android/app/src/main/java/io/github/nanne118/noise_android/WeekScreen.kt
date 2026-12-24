package io.github.nanne118.noise_android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.nanne118.noise_android.data.DaySummary
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val LongDay = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)

// With less than this, a day says little about how loud it was.
private const val LITTLE_MEASURED = 3600

/** The last 7 days, with the details of one of them: today, or the day that was tapped. */
@Composable
fun WeekScreen(days: List<DaySummary>, limitDb: Int, onView: (GraphView) -> Unit, onDay: (LocalDate) -> Unit) = BoxWithConstraints {
    // Large text makes the details taller, which would squash the graph.
    val fits = maxHeight >= 560.dp * LocalDensity.current.fontScale
    var tapped by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    val selected = days.find { it.day == tapped } ?: days.lastOrNull()
    Page(scroll = !fits) {
        Column(
            if (fits) Modifier.weight(1f) else Modifier.height(340.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ViewChips(GraphView.WEEK, "Last 7 days", onView)
            WeekChart(days, selected?.day, limitDb, Modifier.weight(1f)) { tapped = it }
            Text(
                "Bar: lowest to highest second. White: average. %: safe amount used. Dim: less than 1 hour measured.",
                color = Ink, style = MaterialTheme.typography.bodySmall,
            )
        }
        if (selected != null) DayCard(selected, isToday = selected == days.last(), limitDb) { onDay(selected.day) }
    }
}

@Composable
private fun WeekChart(
    days: List<DaySummary>, selected: LocalDate?, limitDb: Int, modifier: Modifier, onSelect: (LocalDate) -> Unit,
) {
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(color = Ink, fontSize = 12.sp)
    val current by rememberUpdatedState(days)
    val description = "Phone levels of the last 7 days: " + days.joinToString { day ->
        ShortDay.format(day.day) + " " + (day.averageDb?.let { "${it.roundToInt()} decibels on average" } ?: "no data")
    }
    Canvas(
        modifier.fillMaxWidth()
            .semantics { contentDescription = description }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val left = AXIS_WIDTH.dp.toPx()
                    val index = ((offset.x - left) / (size.width - left) * current.size).toInt()
                    if (offset.x >= left) current.getOrNull(index)?.let { onSelect(it.day) }
                }
            },
    ) {
        if (days.isEmpty()) return@Canvas // still reading
        val left = AXIS_WIDTH.dp.toPx()
        val top = 8.dp.toPx() // room for the upper half of the top label
        val bottom = size.height - 40.dp.toPx() // two lines of text: the day and its dose
        val column = (size.width - left) / days.size
        val bounds = chartBounds(days.flatMap { listOfNotNull(it.lowestDb, it.highestDb) }, limitDb)
        fun y(db: Double) = ((bounds.endInclusive - db) / (bounds.endInclusive - bounds.start)).toFloat() * (bottom - top) + top

        val limitY = y(limitDb.toDouble())

        val selectedIndex = days.indexOfFirst { it.day == selected }
        if (selectedIndex >= 0) drawRoundRect(
            Card, Offset(left + selectedIndex * column, 0f), Size(column, size.height), CornerRadius(8.dp.toPx()),
        )
        for (db in bounds.start.toInt()..bounds.endInclusive.toInt() step 20) {
            drawLine(Grid, Offset(left, y(db.toDouble())), Offset(size.width, y(db.toDouble())), 1.dp.toPx())
            val label = measurer.measure("$db", labelStyle)
            // The label of the limit is on this side too, and goes first.
            if (abs(y(db.toDouble()) - limitY) >= label.size.height) {
                drawText(label, topLeft = Offset(0f, y(db.toDouble()) - label.size.height / 2))
            }
        }

        days.forEachIndexed { i, day ->
            val middle = left + (i + 0.5f) * column
            fun text(value: String, y: Float, color: Color) {
                val label = measurer.measure(value, labelStyle)
                drawText(label, color, Offset(middle - label.size.width / 2, y))
            }
            text(ShortDay.format(day.day), bottom + 4.dp.toPx(), if (i == selectedIndex) Color.White else Ink)
            if (day.lowestDb == null || day.highestDb == null || day.averageDb == null) {
                text("-", bottom + 20.dp.toPx(), Ink)
                return@forEachIndexed
            }
            text("${(day.dose * 100).toInt()}%", bottom + 20.dp.toPx(), if (day.dose >= 1) Loud else Ink)
            val alpha = if (day.seconds < LITTLE_MEASURED) 0.4f else 1f
            val width = minOf(column * 0.4f, 24.dp.toPx())
            // At least as high as it is wide, so that a day with one level still shows.
            val height = maxOf(y(day.lowestDb) - y(day.highestDb), width)
            val barTop = ((y(day.lowestDb) + y(day.highestDb) - height) / 2).coerceIn(top, bottom - height)
            drawRoundRect(PhoneLine, Offset(middle - width / 2, barTop), Size(width, height), CornerRadius(width / 2), alpha = alpha)
            val average = y(day.averageDb)
            drawLine(
                Color.White, Offset(middle - width * 0.75f, average), Offset(middle + width * 0.75f, average),
                3.dp.toPx(), alpha = alpha,
            )
        }

        val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
        drawLine(Ink, Offset(left, limitY), Offset(size.width, limitY), 1.5.dp.toPx(), pathEffect = dash)
        // On the axis side: at the right it would cover today.
        val limit = measurer.measure("$limitDb", labelStyle)
        drawText(limit, Color.White, Offset(0f, limitY - limit.size.height / 2))
    }
}

/** Tapping it opens the day in the graph. */
@Composable
private fun DayCard(day: DaySummary, isToday: Boolean, limitDb: Int, onOpen: () -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Card).clickable(onClick = onOpen).padding(20.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    Row {
        Text(
            if (isToday) "Today" else LongDay.format(day.day),
            Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
        )
        Text("Graph ›", color = Ok, style = MaterialTheme.typography.titleMedium)
    }
    val measured = day.averageDb != null && day.lowestDb != null && day.highestDb != null
    fun ifMeasured(text: () -> String) = if (measured) text() else "--"
    // Always the same rows, so that the graph does not change size with the day.
    Detail("Measured", if (measured) length(day.seconds.toDouble()) else "nothing")
    Detail("Average", ifMeasured { "${day.averageDb!!.roundToInt()} dBA" })
    Detail("Range", ifMeasured { "${day.lowestDb!!.roundToInt()} to ${day.highestDb!!.roundToInt()} dBA" })
    Detail("At or above $limitDb dBA", ifMeasured {
        if (day.secondsAboveLimit == 0L) "never" else length(day.secondsAboveLimit.toDouble())
    })
    Detail("Safe amount used", ifMeasured { "${(day.dose * 100).toInt()}%" }, if (day.dose >= 1) Loud else Color.White)
}

@Composable
private fun Detail(label: String, value: String, color: Color = Color.White) = Row(Modifier.fillMaxWidth()) {
    Text(label, Modifier.weight(1f), color = Ink)
    Text(value, color = color, fontWeight = FontWeight.Bold)
}
