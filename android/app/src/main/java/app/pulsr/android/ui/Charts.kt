package app.pulsr.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pulsr.android.model.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle as JTextStyle
import java.util.Locale

private val axisStyle = TextStyle(color = Color(0xFF9AA3B2), fontSize = 10.sp)

/** Strain bars (0–21) with recovery dots (0–100 %) on top, one column per day. */
@Composable
fun StrainRecoveryChart(days: List<DayScores>, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer()
    Canvas(modifier) {
        if (days.isEmpty()) return@Canvas
        val labelH = 18.dp.toPx()
        val h = size.height - labelH
        val col = size.width / days.size
        val barW = minOf(col * 0.45f, 18.dp.toPx())
        gridLines(h)
        val pts = mutableListOf<Pair<Offset, Color>>()
        days.forEachIndexed { i, d ->
            val cx = col * i + col / 2
            val bh = (d.strain / 21).toFloat() * h
            drawRoundRect(
                Brush.verticalGradient(listOf(P.strain, P.strain2), startY = h - bh, endY = h),
                Offset(cx - barW / 2, h - bh), Size(barW, maxOf(bh, 2f)), CornerRadius(barW / 2),
            )
            d.recovery?.let { pts += Offset(cx, h - (it / 100).toFloat() * h) to P.recovery(it) }
            if (days.size <= 14 || i % (days.size / 7) == 0) {
                val label = if (days.size <= 7) d.date.dayOfWeek.getDisplayName(JTextStyle.SHORT, Locale.getDefault()).take(2) else "${d.date.dayOfMonth}"
                val m = tm.measure(label, axisStyle)
                drawText(m, topLeft = Offset(cx - m.size.width / 2, h + 4.dp.toPx()))
            }
        }
        if (pts.size > 1) {
            val path = Path().apply { pts.forEachIndexed { i, (o, _) -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
            drawPath(path, Color.White.copy(alpha = 0.35f), style = Stroke(1.5.dp.toPx()))
        }
        pts.forEach { (o, c) ->
            drawCircle(c, if (days.size > 14) 3.dp.toPx() else 4.5.dp.toPx(), o)
        }
    }
}

private fun DrawScope.gridLines(h: Float, n: Int = 4) {
    for (i in 0..n) {
        val y = h * i / n
        drawLine(Color.White.copy(alpha = 0.06f), Offset(0f, y), Offset(size.width, y), 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
    }
}

/** A simple line over days, with min/max printed on the right. Gaps where values are missing. */
@Composable
fun TrendLine(values: List<Double?>, color: Color, modifier: Modifier = Modifier, format: (Double) -> String = { "%.0f".format(it) }, baseline: Double? = null) {
    val tm = rememberTextMeasurer()
    Canvas(modifier) {
        val present = values.filterNotNull()
        if (present.isEmpty()) return@Canvas
        val lo = minOf(present.min(), baseline ?: Double.MAX_VALUE)
        val hi = maxOf(present.max(), baseline ?: -Double.MAX_VALUE)
        val pad = maxOf((hi - lo) * 0.15, 1.0)
        val min = lo - pad; val max = hi + pad
        val labelW = 34.dp.toPx()
        val w = size.width - labelW
        fun y(v: Double) = (size.height * (1 - (v - min) / (max - min))).toFloat()
        fun x(i: Int) = if (values.size == 1) w / 2 else w * i / (values.size - 1)
        gridLines(size.height)
        baseline?.let {
            drawLine(Color.White.copy(alpha = 0.35f), Offset(0f, y(it)), Offset(w, y(it)), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
        }
        val path = Path(); var started = false
        values.forEachIndexed { i, v ->
            if (v == null) { started = false; return@forEachIndexed }
            if (!started) { path.moveTo(x(i), y(v)); started = true } else path.lineTo(x(i), y(v))
        }
        drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        values.lastOrNull()?.let { drawCircle(color, 4.dp.toPx(), Offset(x(values.size - 1), y(it))) }
        listOf(hi, lo).forEach { v ->
            val m = tm.measure(format(v), axisStyle)
            drawText(m, topLeft = Offset(size.width - m.size.width, (y(v) - m.size.height / 2).coerceIn(0f, size.height - m.size.height)))
        }
    }
}

/** Minute heart rate across the day; sleep shaded in purple. */
@Composable
fun HeartRateChart(points: List<HeartRatePoint>, sleep: SleepSession?, dayStart: Instant, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer()
    Canvas(modifier) {
        if (points.isEmpty()) return@Canvas
        val labelH = 16.dp.toPx()
        val h = size.height - labelH
        val span = 24 * 3600f
        fun x(t: Instant) = ((t.epochSecond - dayStart.epochSecond) / span * size.width).coerceIn(0f, size.width)
        val lo = points.minOf { it.bpm } - 5
        val hi = points.maxOf { it.bpm } + 5
        fun y(b: Double) = (h * (1 - (b - lo) / (hi - lo))).toFloat()
        sleep?.let { drawRect(P.sleep.copy(alpha = 0.10f), Offset(x(it.start), 0f), Size(x(it.end) - x(it.start), h)) }
        gridLines(h)
        val path = Path()
        points.forEachIndexed { i, p ->
            val gap = i > 0 && p.time.epochSecond - points[i - 1].time.epochSecond > 15 * 60
            if (i == 0 || gap) path.moveTo(x(p.time), y(p.bpm)) else path.lineTo(x(p.time), y(p.bpm))
        }
        drawPath(path, Brush.verticalGradient(listOf(P.red, P.strain), 0f, h), style = Stroke(1.5.dp.toPx()))
        for (hr in listOf(0, 6, 12, 18)) {
            val m = tm.measure("%02d".format(hr), axisStyle)
            drawText(m, topLeft = Offset(size.width * hr / 24f, h + 2.dp.toPx()))
        }
        listOf(hi - 5, lo + 5).forEach { b ->
            val m = tm.measure("${b.toInt()}", axisStyle)
            drawText(m, topLeft = Offset(size.width - m.size.width, y(b) - m.size.height / 2))
        }
    }
}

@Composable
fun Hypnogram(session: SleepSession, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val total = (session.end.epochSecond - session.start.epochSecond).toFloat().coerceAtLeast(1f)
        val rowH = size.height / 4
        for (s in session.segments) {
            val x0 = (s.start.epochSecond - session.start.epochSecond) / total * size.width
            val x1 = (s.end.epochSecond - session.start.epochSecond) / total * size.width
            val color = when (s.stage) {
                SleepStage.AWAKE -> P.awake
                SleepStage.REM -> P.rem
                SleepStage.CORE, SleepStage.ASLEEP -> P.light
                SleepStage.DEEP -> P.deep
            }
            drawRoundRect(color, Offset(x0, rowH * s.stage.depth + rowH * 0.15f), Size(maxOf(x1 - x0, 1.5f), rowH * 0.7f), CornerRadius(3.dp.toPx()))
        }
    }
}

@Composable
fun StressChart(points: List<StressPoint>, sleep: SleepSession?, dayStart: Instant, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer()
    Canvas(modifier) {
        val labelH = 16.dp.toPx()
        val h = size.height - labelH
        val span = 24 * 3600f
        fun x(t: Instant) = ((t.epochSecond - dayStart.epochSecond) / span * size.width).coerceIn(0f, size.width)
        sleep?.let { drawRect(P.sleep.copy(alpha = 0.10f), Offset(x(it.start), 0f), Size(x(it.end) - x(it.start), h)) }
        gridLines(h, 3)
        val w = maxOf(size.width / 96 - 1.5f, 1.5f)
        for (p in points) {
            val bh = (p.level / 3).toFloat() * h
            drawRoundRect(P.stress(p.level), Offset(x(p.time), h - maxOf(bh, 2f)), Size(w, maxOf(bh, 2f)), CornerRadius(w / 2))
        }
        for (hr in listOf(0, 6, 12, 18)) {
            val m = tm.measure("%02d".format(hr), axisStyle)
            drawText(m, topLeft = Offset(size.width * hr / 24f, h + 2.dp.toPx()))
        }
    }
}

/** Hours slept vs hours needed, per night. */
@Composable
fun SleepBars(days: List<DayScores>, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        if (days.isEmpty()) return@Canvas
        val maxH = maxOf(10.0, days.maxOf { maxOf(it.sleepNeed, it.raw.sleep?.asleep ?: 0.0) / 3600 })
        val col = size.width / days.size
        val barW = minOf(col * 0.5f, 16.dp.toPx())
        gridLines(size.height)
        days.forEachIndexed { i, d ->
            val cx = col * i + col / 2
            val slept = (d.raw.sleep?.asleep ?: 0.0) / 3600
            val bh = (slept / maxH).toFloat() * size.height
            drawRoundRect(Brush.verticalGradient(listOf(P.sleep2, P.sleep.copy(alpha = 0.6f))), Offset(cx - barW / 2, size.height - bh), Size(barW, maxOf(bh, 2f)), CornerRadius(barW / 2))
            val ny = size.height - (d.sleepNeed / 3600 / maxH).toFloat() * size.height
            drawLine(Color.White.copy(alpha = 0.8f), Offset(cx - barW / 2 - 2, ny), Offset(cx + barW / 2 + 2, ny), 2.dp.toPx(), StrokeCap.Round)
        }
    }
}

@Composable
fun ZoneBar(zone: Int, minutes: Double, max: Double) {
    val colors = listOf(P.secondary, P.stressLow, P.green, P.yellow, P.hurts, P.red)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text("Z$zone", color = P.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(28.dp))
        Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(50)).background(P.track)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth((minutes / maxOf(max, 1.0)).toFloat().coerceIn(0.01f, 1f)).clip(RoundedCornerShape(50)).background(colors[zone]))
        }
        Text("${minutes.toInt()} min", color = P.secondary, fontSize = 12.sp, modifier = Modifier.width(64.dp).padding(start = 8.dp))
    }
}

fun dayStartOf(d: DayScores, zone: ZoneId = ZoneId.systemDefault()): Instant = d.date.atStartOfDay(zone).toInstant()
