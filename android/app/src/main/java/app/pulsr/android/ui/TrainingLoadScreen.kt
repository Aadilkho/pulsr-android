package app.pulsr.android.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pulsr.android.data.UiState
import app.pulsr.android.engine.TrainingLoad
import java.time.LocalDate
import java.time.format.TextStyle as JTextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

val fatigueColor get() = P.red
val fitnessColor get() = c2(0xFF2EC4C6, 0xFF0E9AA0)
private fun c2(dark: Long, light: Long) = Color(if (P.isLight) light else dark)

fun statusColor(st: TrainingLoad.Status): Color = when (st) {
    TrainingLoad.Status.CALIBRATING -> P.secondary
    TrainingLoad.Status.DETRAINING -> P.hurts
    TrainingLoad.Status.RECOVERING -> P.neutralBlue
    TrainingLoad.Status.MAINTAINING -> P.yellow
    TrainingLoad.Status.PRODUCTIVE -> P.green
    TrainingLoad.Status.HIGH -> P.orange
    TrainingLoad.Status.OVERREACHING -> P.red
}

/** Series up to and including the selected day. */
@Composable
fun rememberLoad(s: UiState): List<TrainingLoad.Point> =
    remember(s.days, s.selectedIndex) { TrainingLoad.series(s.days.take(s.selectedIndex + 1)) }

/** Compact card for Home. */
@Composable
fun TrainingLoadCard(s: UiState, onClick: () -> Unit) {
    val series = rememberLoad(s)
    val p = series.lastOrNull() ?: return
    val st = TrainingLoad.status(series)
    GlassCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Eyebrow("Training load", modifier = Modifier.weight(1f))
            Chip(st.title.uppercase(), statusColor(st))
        }
        Spacer(Modifier.height(8.dp))
        Row {
            LoadNumber("Fatigue", p.fatigue, fatigueColor, Modifier.weight(1f))
            LoadNumber("Fitness", p.fitness, fitnessColor, Modifier.weight(1f))
            LoadNumber("Form", p.form, if (p.form >= 0) P.green else P.hurts, Modifier.weight(1f), signed = true)
        }
    }
}

@Composable
private fun LoadNumber(label: String, v: Double, color: Color, modifier: Modifier = Modifier, signed: Boolean = false) {
    Column(modifier) {
        Num((if (signed && v.roundToInt() > 0) "+" else "") + v.roundToInt(), 26.sp, color)
        Text(label.uppercase(), color = P.secondary, fontSize = 10.sp, letterSpacing = 1.sp)
    }
}

@Composable
fun TrainingLoadScreen(s: UiState, onBack: () -> Unit) {
    val series = rememberLoad(s)
    DetailScaffold("Training load", fitnessColor, onBack) {
        val p = series.lastOrNull()
        if (p == null) { Secondary("No data yet."); return@DetailScaffold }
        val st = TrainingLoad.status(series)
        var range by rememberSaveable { mutableIntStateOf(0) }
        val n = listOf(7, 30, 90)[range]
        val shown = series.takeLast(n)

        GlassCard {
            Eyebrow("Training status")
            Spacer(Modifier.height(4.dp))
            Text(st.title, color = statusColor(st), fontSize = 28.sp, fontWeight = FontWeight.Bold)
            if (st != TrainingLoad.Status.CALIBRATING) Secondary("Fatigue is ${"%.2f".format(p.ratio)}× your fitness", size = 13.sp)
            Spacer(Modifier.height(8.dp))
            Secondary(st.advice, color = P.text.copy(alpha = 0.85f))
            if (st != TrainingLoad.Status.CALIBRATING) {
                Spacer(Modifier.height(12.dp))
                RatioGauge(p.ratio, Modifier.fillMaxWidth().height(34.dp))
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val week = series.getOrNull(series.size - 8)
            LoadTile("Fatigue", p.fatigue, week?.fatigue, fatigueColor, "7-day load", Modifier.weight(1f))
            LoadTile("Fitness", p.fitness, week?.fitness, fitnessColor, "42-day load", Modifier.weight(1f))
        }

        Pills(listOf("7D", "30D", "90D"), range, { range = it }, Modifier.fillMaxWidth())

        SectionHeader("Fatigue level")
        GlassCard { LoadChart(shown.map { it.date }, shown.map { it.fatigue }, fatigueColor, Modifier.fillMaxWidth().height(190.dp)) }
        SectionHeader("Fitness level")
        GlassCard { LoadChart(shown.map { it.date }, shown.map { it.fitness }, fitnessColor, Modifier.fillMaxWidth().height(190.dp)) }
        SectionHeader("Form", "fitness − fatigue")
        GlassCard {
            FormBars(shown.map { it.date }, shown.map { it.form }, Modifier.fillMaxWidth().height(170.dp))
            Spacer(Modifier.height(6.dp))
            Secondary("Above zero you're fresh; below zero you're carrying fatigue. A few days around −10 to −30 builds fitness; much lower for long raises injury and illness risk.", size = 12.sp)
        }
        SectionHeader("Daily load")
        GlassCard {
            DayBars(shown.map { it.date }, shown.map { it.load }, (shown.mapNotNull { it.load }.maxOrNull() ?: 1.0) * 1.15, { P.strain }, Modifier.fillMaxWidth().height(150.dp), format = { "${it.roundToInt()}" })
        }
        InsightCallout(
            "Every day's cardio load (zone-weighted heart-rate minutes, the same load behind Strain) feeds two averages. " +
                "Fatigue reacts within days and fades in about a week. Fitness builds over about six weeks. " +
                "Training status compares the two: a little more fatigue than fitness is how you get fitter; far more is how you get hurt. " +
                "Days without heart-rate data count as rest."
        )
    }
}

@Composable
private fun LoadTile(label: String, v: Double, weekAgo: Double?, color: Color, sub: String, modifier: Modifier) {
    GlassCard(modifier) {
        Eyebrow(label)
        Spacer(Modifier.height(4.dp))
        Num("${v.roundToInt()}", 32.sp, color)
        val d = weekAgo?.let { v - it }
        Secondary(
            if (d == null) sub else "${if (d >= 0) "▲" else "▼"} ${abs(d).roundToInt()} vs last week",
            size = 12.sp,
        )
    }
}

/** Ratio bands on a 0.5–1.8 scale with a marker at [ratio]. */
@Composable
private fun RatioGauge(ratio: Double, modifier: Modifier) {
    val tm = rememberTextMeasurer()
    val bands = listOf(0.5 to P.neutralBlue, 0.85 to P.yellow, 1.05 to P.green, 1.3 to P.orange, 1.5 to P.red, 1.8 to P.red)
    Canvas(modifier) {
        val lo = 0.5; val hi = 1.8
        fun x(r: Double) = (size.width * ((r.coerceIn(lo, hi) - lo) / (hi - lo))).toFloat()
        val barH = 8.dp.toPx(); val y = 6.dp.toPx()
        for (i in 0 until bands.size - 1) {
            drawRect(bands[i].second.copy(alpha = 0.55f), Offset(x(bands[i].first) + 1, y), Size(x(bands[i + 1].first) - x(bands[i].first) - 2, barH))
        }
        val mx = x(ratio)
        drawCircle(P.ink, 7.dp.toPx(), Offset(mx, y + barH / 2))
        drawCircle(ratioColor(ratio), 5.dp.toPx(), Offset(mx, y + barH / 2))
        val style = TextStyle(color = P.axis, fontSize = 9.sp)
        listOf(0.85 to "0.85", 1.05 to "1.05", 1.3 to "1.3", 1.5 to "1.5").forEach { (r, t) ->
            val m = tm.measure(t, style)
            drawText(m, topLeft = Offset(x(r) - m.size.width / 2, y + barH + 4.dp.toPx()))
        }
    }
}

private fun ratioColor(r: Double) = when { r > 1.5 -> P.red; r > 1.3 -> P.orange; r >= 1.05 -> P.green; r >= 0.85 -> P.yellow; else -> P.neutralBlue }

/** Line with a value above each point (≤ 14 days, like Zepp) or min/max labels for longer ranges. */
@Composable
fun LoadChart(dates: List<LocalDate>, values: List<Double>, color: Color, modifier: Modifier = Modifier) {
    if (values.isEmpty()) return
    if (values.size > 14) { TrendLine(values, color, modifier, dates = dates); return }
    val tm = rememberTextMeasurer()
    Canvas(modifier) {
        val labelH = 20.dp.toPx(); val top = 22.dp.toPx(); val axisW = 28.dp.toPx(); val side = 14.dp.toPx()
        val ch = size.height - labelH
        val lo = values.min(); val hi = values.max()
        val pad = maxOf((hi - lo) * 0.25, 3.0)
        val min = lo - pad; val max = hi + pad
        val w = size.width - axisW - side * 2
        fun x(i: Int) = axisW + side + if (values.size == 1) w / 2 else w * i / (values.size - 1)
        fun y(v: Double) = (top + (ch - top) * (1 - (v - min) / (max - min))).toFloat()
        val axis = TextStyle(color = P.axis, fontSize = 10.sp)
        listOf(min, (min + max) / 2, max).forEach { v ->
            drawLine(P.ink.copy(alpha = 0.07f), Offset(axisW, y(v)), Offset(size.width, y(v)), 1f)
            val m = tm.measure("${v.roundToInt()}", axis)
            drawText(m, topLeft = Offset(0f, y(v) - m.size.height / 2))
        }
        // Highlight the last (selected) day like Zepp's column.
        val colW = minOf(w / values.size, 40.dp.toPx())
        drawRoundRect(P.ink.copy(alpha = 0.06f), Offset(x(values.size - 1) - colW / 2, top - 6.dp.toPx()), Size(colW, ch - top + 8.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()))
        val path = Path()
        values.forEachIndexed { i, v -> if (i == 0) path.moveTo(x(i), y(v)) else path.lineTo(x(i), y(v)) }
        drawPath(path, color.copy(alpha = 0.6f), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        val valueStyle = TextStyle(color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        values.forEachIndexed { i, v ->
            drawCircle(color, 5.dp.toPx(), Offset(x(i), y(v)), style = Stroke(2.dp.toPx()))
            val m = tm.measure("${v.roundToInt()}", valueStyle)
            drawText(m, topLeft = Offset(x(i) - m.size.width / 2, y(v) - m.size.height - 6.dp.toPx()))
            val d = tm.measure(dates[i].dayOfWeek.getDisplayName(JTextStyle.NARROW, Locale.getDefault()), axis)
            drawText(d, topLeft = Offset(x(i) - d.size.width / 2, ch + 4.dp.toPx()))
        }
    }
}

/** Bars up from or down from zero. */
@Composable
private fun FormBars(dates: List<LocalDate>, values: List<Double>, modifier: Modifier) {
    if (values.isEmpty()) return
    val tm = rememberTextMeasurer()
    val pos = P.green; val neg = P.hurts
    Canvas(modifier) {
        val labelH = if (values.size <= 14) 20.dp.toPx() else 18.dp.toPx()
        val top = 16.dp.toPx(); val axisW = 28.dp.toPx()
        val ch = size.height - labelH
        val m = maxOf(values.maxOf { abs(it) }, 5.0) * 1.4 // headroom so labels clear the axis
        fun y(v: Double) = (top + (ch - top) * (1 - (v + m) / (2 * m))).toFloat()
        val w = size.width - axisW
        val slot = w / values.size
        val axis = TextStyle(color = P.axis, fontSize = 10.sp)
        listOf(m, 0.0, -m).forEach { v ->
            drawLine(P.ink.copy(alpha = if (v == 0.0) 0.25f else 0.07f), Offset(axisW, y(v)), Offset(size.width, y(v)), 1f,
                pathEffect = if (v == 0.0) null else PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
            val t = tm.measure((if (v > 0) "+" else "") + v.roundToInt(), axis)
            drawText(t, topLeft = Offset(0f, y(v) - t.size.height / 2))
        }
        val valueStyle = TextStyle(color = P.text, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        values.forEachIndexed { i, v ->
            val cx = axisW + slot * (i + 0.5f)
            val bw = (slot * 0.55f).coerceAtMost(22.dp.toPx())
            val y0 = y(0.0); val y1 = y(v)
            drawRect(if (v >= 0) pos else neg, Offset(cx - bw / 2, minOf(y0, y1)), Size(bw, abs(y1 - y0).coerceAtLeast(1.5f)))
            if (values.size <= 14) {
                val t = tm.measure((if (v.roundToInt() > 0) "+" else "") + v.roundToInt(), valueStyle)
                val ty = if (v >= 0) y1 - t.size.height - 2.dp.toPx() else y1 + 2.dp.toPx()
                drawText(t, topLeft = Offset(cx - t.size.width / 2, ty))
                val d = tm.measure(dates[i].dayOfWeek.getDisplayName(JTextStyle.NARROW, Locale.getDefault()), axis)
                drawText(d, topLeft = Offset(cx - d.size.width / 2, ch + 4.dp.toPx()))
            }
        }
        if (values.size > 14) {
            listOf(0, values.size / 2, values.size - 1).forEach { i ->
                val d = dates[i]
                val t = tm.measure("${d.dayOfMonth} ${d.month.getDisplayName(JTextStyle.SHORT, Locale.getDefault())}", axis)
                drawText(t, topLeft = Offset((axisW + slot * (i + 0.5f) - t.size.width / 2).coerceIn(axisW, size.width - t.size.width), ch + 4.dp.toPx()))
            }
        }
    }
}
