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
import app.pulsr.android.engine.ScoreEngine
import app.pulsr.android.engine.shortTime
import app.pulsr.android.model.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle as JTextStyle
import java.util.Locale

private val axisStyle = TextStyle(color = Color(0xFF8C9AA3), fontSize = 10.sp, fontFamily = Barlow, fontWeight = FontWeight.Medium)
private val valueStyle = TextStyle(color = Color.White, fontSize = 11.sp, fontFamily = BarlowCondensed, fontWeight = FontWeight.Bold)

private fun DrawScope.gridLines(h: Float, n: Int = 4) {
    for (i in 0..n) {
        val y = h * i / n
        drawLine(Color.White.copy(alpha = 0.06f), Offset(0f, y), Offset(size.width, y), 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
    }
}

private fun dayLabel(d: LocalDate, count: Int) =
    if (count <= 7) d.dayOfWeek.getDisplayName(JTextStyle.SHORT, Locale.getDefault()).take(3).uppercase() else "${d.dayOfMonth}"

/**
 * One bar per day with its value printed on top (≤ 14 days), colour per value, optional
 * per-day tick (e.g. sleep need) and a dashed average line.
 */
@Composable
fun DayBars(
    dates: List<LocalDate>,
    values: List<Double?>,
    max: Double,
    color: (Double) -> Color,
    modifier: Modifier = Modifier,
    format: (Double) -> String = { "%.0f".format(it) },
    ticks: List<Double?>? = null,
    average: Double? = null,
) {
    val tm = rememberTextMeasurer()
    Canvas(modifier) {
        if (dates.isEmpty()) return@Canvas
        val labelH = 18.dp.toPx()
        val topPad = if (dates.size <= 14) 16.dp.toPx() else 4.dp.toPx()
        val h = size.height - labelH - topPad
        val col = size.width / dates.size
        val barW = minOf(col * 0.56f, 26.dp.toPx())
        fun y(v: Double) = topPad + h - (v / max).toFloat().coerceIn(0f, 1f) * h
        drawLine(Color.White.copy(alpha = 0.10f), Offset(0f, topPad + h), Offset(size.width, topPad + h), 1f)
        average?.let {
            drawLine(Color.White.copy(alpha = 0.45f), Offset(0f, y(it)), Offset(size.width, y(it)), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
        }
        dates.forEachIndexed { i, d ->
            val cx = col * i + col / 2
            values.getOrNull(i)?.let { v ->
                val top = y(v)
                val c = color(v)
                drawRoundRect(c, Offset(cx - barW / 2, top), Size(barW, maxOf(topPad + h - top, 2f)), CornerRadius(4.dp.toPx()))
                if (dates.size <= 14) {
                    val m = tm.measure(format(v), valueStyle)
                    drawText(m, topLeft = Offset(cx - m.size.width / 2, top - m.size.height - 1.dp.toPx()))
                }
            }
            ticks?.getOrNull(i)?.let { t ->
                drawLine(Color.White, Offset(cx - barW / 2 - 3, y(t)), Offset(cx + barW / 2 + 3, y(t)), 2.dp.toPx(), StrokeCap.Round)
            }
            val every = maxOf(1, dates.size / 7)
            if (dates.size <= 14 || i % every == 0) {
                val m = tm.measure(dayLabel(d, dates.size), axisStyle)
                drawText(m, topLeft = Offset(cx - m.size.width / 2, size.height - labelH + 4.dp.toPx()))
            }
        }
    }
}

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
            drawRoundRect(P.strain, Offset(cx - barW / 2, h - bh), Size(barW, maxOf(bh, 2f)), CornerRadius(3.dp.toPx()))
            d.recovery?.let { pts += Offset(cx, h - (it / 100).toFloat() * h) to P.recovery(it) }
            if (days.size <= 14 || i % (days.size / 7) == 0) {
                val m = tm.measure(dayLabel(d.date, days.size), axisStyle)
                drawText(m, topLeft = Offset(cx - m.size.width / 2, h + 4.dp.toPx()))
            }
        }
        if (pts.size > 1) {
            val path = Path().apply { pts.forEachIndexed { i, (o, _) -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
            drawPath(path, Color.White.copy(alpha = 0.35f), style = Stroke(1.5.dp.toPx()))
        }
        pts.forEach { (o, c) -> drawCircle(c, if (days.size > 14) 3.dp.toPx() else 4.5.dp.toPx(), o) }
    }
}

/** A line over days with min/max on the right, an optional dashed baseline and gaps for missing values. */
@Composable
fun TrendLine(values: List<Double?>, color: Color, modifier: Modifier = Modifier, format: (Double) -> String = { "%.0f".format(it) }, baseline: Double? = null, dates: List<LocalDate>? = null) {
    val tm = rememberTextMeasurer()
    Canvas(modifier) {
        val present = values.filterNotNull()
        if (present.isEmpty()) return@Canvas
        val labelH = if (dates != null) 18.dp.toPx() else 0f
        val ch = size.height - labelH
        val lo = minOf(present.min(), baseline ?: Double.MAX_VALUE)
        val hi = maxOf(present.max(), baseline ?: -Double.MAX_VALUE)
        val pad = maxOf((hi - lo) * 0.15, 1.0)
        val min = lo - pad; val max = hi + pad
        val labelW = 34.dp.toPx()
        val w = size.width - labelW
        fun y(v: Double) = (ch * (1 - (v - min) / (max - min))).toFloat()
        fun x(i: Int) = if (values.size == 1) w / 2 else w * i / (values.size - 1)
        gridLines(ch)
        baseline?.let {
            drawLine(Color.White.copy(alpha = 0.40f), Offset(0f, y(it)), Offset(w, y(it)), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
        }
        val path = Path(); val fill = Path(); var started = false; var firstX = 0f; var lastX = 0f
        values.forEachIndexed { i, v ->
            if (v == null) { started = false; return@forEachIndexed }
            if (!started) { path.moveTo(x(i), y(v)); if (fill.isEmpty) { fill.moveTo(x(i), ch); firstX = x(i) }; started = true } else path.lineTo(x(i), y(v))
            fill.lineTo(x(i), y(v)); lastX = x(i)
        }
        fill.lineTo(lastX, ch); fill.lineTo(firstX, ch); fill.close()
        drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.22f), Color.Transparent), 0f, ch))
        drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        values.indexOfLast { it != null }.takeIf { it >= 0 }?.let { i ->
            drawCircle(Color.White, 5.dp.toPx(), Offset(x(i), y(values[i]!!)))
            drawCircle(color, 3.dp.toPx(), Offset(x(i), y(values[i]!!)))
        }
        listOf(hi, lo).forEach { v ->
            val m = tm.measure(format(v), axisStyle)
            drawText(m, topLeft = Offset(size.width - m.size.width, (y(v) - m.size.height / 2).coerceIn(0f, ch - m.size.height)))
        }
        if (dates != null && dates.isNotEmpty()) {
            val n = minOf(5, dates.size)
            for (k in 0 until n) {
                val i = if (n == 1) 0 else (dates.size - 1) * k / (n - 1)
                val d = dates[i]
                val m = tm.measure("${d.dayOfMonth} ${d.month.getDisplayName(JTextStyle.SHORT, Locale.getDefault())}", axisStyle)
                drawText(m, topLeft = Offset((x(i) - m.size.width / 2).coerceIn(0f, w - m.size.width), ch + 4.dp.toPx()))
            }
        }
    }
}

/**
 * Heart rate across the physiological cycle, each segment coloured by heart-rate-reserve zone.
 * Sleep is shaded, workouts get a band along the top.
 */
@Composable
fun CycleHeartRateChart(d: DayScores, modifier: Modifier = Modifier, zone: ZoneId = ZoneId.systemDefault()) {
    val tm = rememberTextMeasurer()
    val points = d.cycleHeartRate
    val start = d.cycleStart ?: dayStartOf(d)
    val end = d.cycleEnd ?: start.plusSeconds(86400)
    Canvas(modifier) {
        if (points.size < 2) return@Canvas
        val labelH = 16.dp.toPx()
        val h = size.height - labelH
        val span = maxOf(3600f, (end.epochSecond - start.epochSecond).toFloat())
        fun x(t: Instant) = ((t.epochSecond - start.epochSecond) / span * size.width).coerceIn(0f, size.width)
        val lo = minOf(points.minOf { it.bpm }, d.strainRestingHR) - 5
        val hi = maxOf(points.maxOf { it.bpm }, d.strainRestingHR + 0.6 * (d.maxHeartRate - d.strainRestingHR)) + 5
        fun y(b: Double) = (h * (1 - (b - lo) / (hi - lo))).toFloat()
        d.raw.sleep?.let { s -> drawRect(P.sleep.copy(alpha = 0.10f), Offset(x(s.start), 0f), Size(x(s.end) - x(s.start), h)) }
        for (w in d.raw.workouts) drawRect(P.strain.copy(alpha = 0.14f), Offset(x(w.start), 0f), Size(maxOf(2f, x(w.end) - x(w.start)), h))
        // zone thresholds
        for (z in 1..5) {
            val bpm = d.strainRestingHR + (0.4 + 0.1 * z) * (d.maxHeartRate - d.strainRestingHR)
            if (bpm in lo..hi) drawLine(P.zones[z].copy(alpha = 0.25f), Offset(0f, y(bpm)), Offset(size.width, y(bpm)), 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 6f)))
        }
        for (i in 1 until points.size) {
            val a = points[i - 1]; val b = points[i]
            if (b.time.epochSecond - a.time.epochSecond > 15 * 60) continue
            val zoneIdx = ScoreEngine.zoneOf(ScoreEngine.hrrFraction((a.bpm + b.bpm) / 2, d.strainRestingHR, d.maxHeartRate))
            drawLine(P.zones[zoneIdx].let { if (zoneIdx == 0) Color(0xFF8C9AA3) else it }, Offset(x(a.time), y(a.bpm)), Offset(x(b.time), y(b.bpm)), 1.6.dp.toPx(), StrokeCap.Round)
        }
        // hour labels every 6 h
        var t = start.atZone(zone).withMinute(0).withSecond(0).withNano(0).plusHours(1)
        while (t.hour % 6 != 0) t = t.plusHours(1)
        while (t.toInstant().isBefore(end)) {
            val m = tm.measure("%02d:00".format(t.hour), axisStyle)
            drawText(m, topLeft = Offset((x(t.toInstant()) - m.size.width / 2).coerceIn(0f, size.width - m.size.width), h + 2.dp.toPx()))
            t = t.plusHours(6)
        }
        listOf(points.maxOf { it.bpm }, points.minOf { it.bpm }).forEach { b ->
            val m = tm.measure("${b.toInt()}", axisStyle)
            drawText(m, topLeft = Offset(size.width - m.size.width, (y(b) - m.size.height / 2).coerceIn(0f, h - m.size.height)))
        }
    }
}

/** Stage timeline with stage names on the left and clock times underneath. */
@Composable
fun Hypnogram(session: SleepSession, modifier: Modifier = Modifier, zone: ZoneId = ZoneId.systemDefault()) {
    val tm = rememberTextMeasurer()
    Canvas(modifier) {
        val labelW = 46.dp.toPx()
        val labelH = 16.dp.toPx()
        val w = size.width - labelW
        val h = size.height - labelH
        val total = (session.end.epochSecond - session.start.epochSecond).toFloat().coerceAtLeast(1f)
        val rowH = h / 4
        listOf("AWAKE" to P.awake, "REM" to P.rem, "LIGHT" to P.light, "DEEP" to P.deep).forEachIndexed { i, (name, c) ->
            val m = tm.measure(name, axisStyle.copy(color = c))
            drawText(m, topLeft = Offset(0f, rowH * i + rowH / 2 - m.size.height / 2))
            drawLine(Color.White.copy(alpha = 0.05f), Offset(labelW, rowH * i + rowH / 2), Offset(size.width, rowH * i + rowH / 2), 1f)
        }
        var prev: Pair<Float, Float>? = null
        for (s in session.segments.sortedBy { it.start }) {
            val x0 = labelW + (s.start.epochSecond - session.start.epochSecond) / total * w
            val x1 = labelW + (s.end.epochSecond - session.start.epochSecond) / total * w
            val color = when (s.stage) {
                SleepStage.AWAKE -> P.awake
                SleepStage.REM -> P.rem
                SleepStage.CORE, SleepStage.ASLEEP -> P.light
                SleepStage.DEEP -> P.deep
            }
            val cy = rowH * s.stage.depth + rowH / 2
            prev?.let { (px, py) -> drawLine(Color.White.copy(alpha = 0.18f), Offset(px, py), Offset(x0, cy), 1f) }
            drawRoundRect(color, Offset(x0, cy - rowH * 0.32f), Size(maxOf(x1 - x0, 1.5f), rowH * 0.64f), CornerRadius(3.dp.toPx()))
            prev = x1 to cy
        }
        listOf(session.start, session.end).forEachIndexed { i, t ->
            val m = tm.measure(t.shortTime(zone), axisStyle)
            drawText(m, topLeft = Offset(if (i == 0) labelW else size.width - m.size.width, h + 2.dp.toPx()))
        }
    }
}

/** Stress 0–3 across the day: banded background, smoothed line coloured by level. */
@Composable
fun StressChart(points: List<StressPoint>, sleep: SleepSession?, dayStart: Instant, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer()
    Canvas(modifier) {
        val labelH = 16.dp.toPx()
        val h = size.height - labelH
        val span = 24 * 3600f
        fun x(t: Instant) = ((t.epochSecond - dayStart.epochSecond) / span * size.width).coerceIn(0f, size.width)
        fun y(v: Double) = h * (1 - (v / 3).toFloat())
        listOf(P.stressLow, P.stressMid, P.stressHigh).forEachIndexed { i, c -> drawRect(c.copy(alpha = 0.06f), Offset(0f, y(i + 1.0)), Size(size.width, h / 3)) }
        sleep?.let { drawRect(P.sleep.copy(alpha = 0.10f), Offset(x(it.start), 0f), Size(x(it.end) - x(it.start), h)) }
        for (i in 1 until points.size) {
            val a = points[i - 1]; val b = points[i]
            if (b.time.epochSecond - a.time.epochSecond > 3600) continue
            drawLine(P.stress((a.level + b.level) / 2), Offset(x(a.time), y(a.level)), Offset(x(b.time), y(b.level)), 2.5.dp.toPx(), StrokeCap.Round)
        }
        points.lastOrNull()?.let { drawCircle(P.stress(it.level), 4.dp.toPx(), Offset(x(it.time), y(it.level))) }
        for (hr in listOf(0, 6, 12, 18)) {
            val m = tm.measure("%02d".format(hr), axisStyle)
            drawText(m, topLeft = Offset(size.width * hr / 24f, h + 2.dp.toPx()))
        }
        listOf(3.0, 2.0, 1.0).forEach { v ->
            val m = tm.measure("%.0f".format(v), axisStyle)
            drawText(m, topLeft = Offset(size.width - m.size.width, y(v)))
        }
    }
}

/** Hours slept vs hours needed, per night. */
@Composable
fun SleepBars(days: List<DayScores>, modifier: Modifier = Modifier) {
    val maxH = maxOf(10.0, days.maxOfOrNull { maxOf(it.sleepNeed, it.raw.sleep?.asleep ?: 0.0) / 3600 } ?: 10.0)
    DayBars(
        days.map { it.date }, days.map { it.raw.sleep?.asleep?.div(3600) }, maxH, { P.sleep }, modifier,
        format = { "%d:%02d".format(it.toInt(), ((it % 1) * 60).toInt()) }, ticks = days.map { it.sleepNeed / 3600 },
    )
}

/** Minutes in one heart-rate-reserve zone, with its bpm range. */
@Composable
fun ZoneBar(zone: Int, minutes: Double, max: Double, bpmRange: String = "") {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.width(74.dp)) {
            Text(if (zone == 0) "ZONE 0" else "ZONE $zone", color = P.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            if (bpmRange.isNotEmpty()) Text(bpmRange, color = P.secondary, fontSize = 10.sp)
        }
        Box(Modifier.weight(1f).height(12.dp).clip(RoundedCornerShape(3.dp)).background(P.track)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth((minutes / maxOf(max, 1.0)).toFloat().coerceIn(0.01f, 1f)).clip(RoundedCornerShape(3.dp)).background(P.zones[zone]))
        }
        Text(minutes.toInt().let { if (it >= 60) "%d:%02d".format(it / 60, it % 60) else "$it min" }, color = P.secondary, fontSize = 12.sp, modifier = Modifier.width(64.dp).padding(start = 8.dp))
    }
}

/** Horizontal stacked bar of sleep stages with a legend. */
@Composable
fun StageBreakdown(session: SleepSession) {
    val stages = listOf(SleepStage.AWAKE to P.awake, SleepStage.REM to P.rem, SleepStage.CORE to P.light, SleepStage.DEEP to P.deep)
    val total = session.inBed.coerceAtLeast(1.0)
    Row(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(3.dp))) {
        stages.forEach { (s, c) ->
            val f = (session.duration(s) / total).toFloat()
            if (f > 0f) Box(Modifier.weight(f).fillMaxHeight().background(c))
        }
    }
    Spacer(Modifier.height(10.dp))
    stages.forEach { (s, c) ->
        val dur = session.duration(s)
        StatRow(s.title, dur.hoursMinutesText(), "${(dur / total * 100).toInt()}% of time in bed", dot = c)
    }
}

fun dayStartOf(d: DayScores, zone: ZoneId = ZoneId.systemDefault()): Instant = d.date.atStartOfDay(zone).toInstant()

fun Double.hoursMinutesText(): String { val m = (this / 60).toInt(); return "%d:%02d".format(m / 60, m % 60) }

/** Body age vs actual age over the next 20 years at the given pace, with a widening likely-range band. */
@Composable
fun ProjectionChart(actual: Double, body: Double, pace: Double, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer()
    Canvas(modifier) {
        val labelH = 16.dp.toPx(); val labelW = 30.dp.toPx()
        val h = size.height - labelH; val w = size.width - labelW
        val lo = minOf(actual, body, body + 20 * pace - 2.4) - 3; val hi = maxOf(actual + 20, body + 20 * pace + 2.4) + 3
        fun x(yr: Double) = (yr / 20 * w).toFloat()
        fun y(v: Double) = (h * (1 - (v - lo) / (hi - lo))).toFloat()
        gridLines(h)
        val band = Path().apply {
            moveTo(x(0.0), y(body))
            for (yr in 0..20) lineTo(x(yr.toDouble()), y(body + yr * pace + 0.12 * yr))
            for (yr in 20 downTo 0) lineTo(x(yr.toDouble()), y(body + yr * pace - 0.12 * yr))
            close()
        }
        drawPath(band, P.green.copy(alpha = 0.15f))
        drawLine(Color.White.copy(alpha = 0.5f), Offset(x(0.0), y(actual)), Offset(x(20.0), y(actual + 20)), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
        drawLine(P.green, Offset(x(0.0), y(body)), Offset(x(20.0), y(body + 20 * pace)), 2.5.dp.toPx(), StrokeCap.Round)
        drawCircle(P.green, 4.dp.toPx(), Offset(x(20.0), y(body + 20 * pace)))
        listOf("Now" to 0.0, "+10 yr" to 10.0, "+20 yr" to 20.0).forEach { (t, yr) ->
            val m = tm.measure(t, axisStyle)
            drawText(m, topLeft = Offset((x(yr) - m.size.width / 2).coerceIn(0f, w - m.size.width), h + 2.dp.toPx()))
        }
        listOf(lo + 3, hi - 3).forEach { v ->
            val m = tm.measure("%.0f".format(v), axisStyle)
            drawText(m, topLeft = Offset(size.width - m.size.width, (y(v) - m.size.height / 2).coerceIn(0f, h - m.size.height)))
        }
    }
}

/**
 * Heart rate over the 24 hours ending at [end]: sleep shaded, resting heart rate dashed, and the
 * overnight HRV called out on the sleep band.
 */
@Composable
fun Last24hChart(points: List<HeartRatePoint>, end: Instant, sleep: SleepSession?, restingHR: Double?, hrv: Double?, modifier: Modifier = Modifier, zone: ZoneId = ZoneId.systemDefault()) {
    val tm = rememberTextMeasurer()
    val start = end.minusSeconds(24 * 3600)
    val pts = points.filter { !it.time.isBefore(start) && !it.time.isAfter(end) }.sortedBy { it.time }
    Canvas(modifier) {
        val labelH = 16.dp.toPx(); val labelW = 30.dp.toPx()
        val h = size.height - labelH; val w = size.width - labelW
        fun x(t: Instant) = ((t.epochSecond - start.epochSecond) / 86400f * w).coerceIn(0f, w)
        if (pts.size < 2) return@Canvas
        val lo = minOf(pts.minOf { it.bpm }, restingHR ?: 999.0) - 4
        val hi = pts.maxOf { it.bpm } + 4
        fun y(b: Double) = (h * (1 - (b - lo) / (hi - lo))).toFloat()
        gridLines(h)
        sleep?.let { sl ->
            if (sl.end.isAfter(start)) {
                drawRect(Brush.verticalGradient(listOf(P.sleep.copy(alpha = 0.22f), P.sleep.copy(alpha = 0.05f))), Offset(x(sl.start), 0f), Size(x(sl.end) - x(sl.start), h))
                hrv?.let {
                    val m = tm.measure("HRV ${it.toInt()} ms", valueStyle.copy(color = P.sleep, fontSize = 10.sp))
                    drawText(m, topLeft = Offset((x(sl.start) + 4.dp.toPx()).coerceAtMost(w - m.size.width), 2.dp.toPx()))
                }
            }
        }
        restingHR?.let {
            drawLine(P.green.copy(alpha = 0.6f), Offset(0f, y(it)), Offset(w, y(it)), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
            val m = tm.measure("RHR ${it.toInt()}", axisStyle.copy(color = P.green))
            drawText(m, topLeft = Offset(w + 2.dp.toPx(), (y(it) - m.size.height / 2).coerceIn(0f, h - m.size.height)))
        }
        val line = Path(); val fill = Path()
        var started = false
        pts.forEachIndexed { i, p ->
            val gap = i > 0 && p.time.epochSecond - pts[i - 1].time.epochSecond > 15 * 60
            if (!started || gap) { line.moveTo(x(p.time), y(p.bpm)); started = true } else line.lineTo(x(p.time), y(p.bpm))
        }
        fill.addPath(line)
        drawPath(line, Brush.verticalGradient(listOf(P.red, P.orange, P.neutralBlue), 0f, h), style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round))
        val peak = pts.maxBy { it.bpm }
        drawCircle(P.red, 3.5.dp.toPx(), Offset(x(peak.time), y(peak.bpm)))
        val pm = tm.measure("${peak.bpm.toInt()}", axisStyle.copy(color = P.red))
        drawText(pm, topLeft = Offset((x(peak.time) - pm.size.width / 2).coerceIn(0f, w - pm.size.width), (y(peak.bpm) - pm.size.height - 2.dp.toPx()).coerceAtLeast(0f)))
        var t = start.atZone(zone).withMinute(0).withSecond(0).withNano(0).plusHours(1)
        while (t.hour % 6 != 0) t = t.plusHours(1)
        while (t.toInstant().isBefore(end)) {
            val m = tm.measure("%02d:00".format(t.hour), axisStyle)
            drawText(m, topLeft = Offset((x(t.toInstant()) - m.size.width / 2).coerceIn(0f, w - m.size.width), h + 2.dp.toPx()))
            t = t.plusHours(6)
        }
    }
}
