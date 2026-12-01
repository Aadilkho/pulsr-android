package app.pulsr.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pulsr.android.data.UiState
import app.pulsr.android.engine.HealthMonitor
import app.pulsr.android.engine.oneDecimal
import app.pulsr.android.model.StressLevel
import kotlin.math.abs
import kotlin.math.roundToInt

private val ranges = listOf("1W" to 7, "1M" to 30, "3M" to 90, "6M" to 180)

@Composable
private fun TabColumn(title: String, subtitle: String?, accent: androidx.compose.ui.graphics.Color, content: @Composable ColumnScope.() -> Unit) {
    AuroraBackground(accent) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.padding(top = 14.dp, bottom = 2.dp)) {
                Text(title.uppercase(), color = P.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)
                subtitle?.let { Secondary(it, size = 13.sp) }
            }
            content()
        }
    }
}

/** Chart + summary for one metric over a range. Shared by the Trends tab and the tile drill-down. */
@Composable
private fun MetricTrend(s: UiState, m: Metric, rangeIdx: Int, onRange: (Int) -> Unit) {
    val days = s.window(ranges[rangeIdx].second)
    val values = days.map(m.value)
    val present = values.filterNotNull()
    val latest = values.lastOrNull()
    Pills(ranges.map { it.first }, rangeIdx, onRange)
    GlassCard {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Eyebrow(m.title, m.color(latest))
                BigNumber(latest?.let(m.format) ?: "–", m.unit, 34.sp)
            }
            if (present.isNotEmpty()) Column(horizontalAlignment = Alignment.End) {
                Eyebrow("${ranges[rangeIdx].first} average")
                Num(m.format(present.average()) + (m.unit?.let { " $it" } ?: ""), 20.sp, P.secondary)
            }
        }
        Spacer(Modifier.height(14.dp))
        if (present.isEmpty()) Secondary("No ${m.title.lowercase()} data in this range.")
        else if (days.size <= 31 && m in listOf(Metric.RECOVERY, Metric.STRAIN, Metric.SLEEP_PERF, Metric.SLEEP_HOURS, Metric.STEPS, Metric.CALORIES, Metric.STRESS)) {
            val max = when (m) {
                Metric.RECOVERY, Metric.SLEEP_PERF -> 100.0
                Metric.STRAIN -> 21.0
                Metric.STRESS -> 3.0
                else -> present.max() * 1.15
            }
            DayBars(days.map { it.date }, values, max, { m.color(it) }, Modifier.fillMaxWidth().height(200.dp), format = m.format, average = present.average())
        } else {
            TrendLine(values, m.color(latest), Modifier.fillMaxWidth().height(200.dp), format = m.format, baseline = present.average(), dates = days.map { it.date })
        }
    }
    if (present.size >= 2) {
        GlassCard(padding = 14.dp) {
            val unit = m.unit?.let { " $it" } ?: ""
            StatRow("Average", m.format(present.average()) + unit)
            StatRow("Highest", m.format(present.max()) + unit, days[values.indexOf(present.max())].date.let { "${it.dayOfMonth} ${it.month.name.take(3).lowercase().replaceFirstChar { c -> c.uppercase() }}" })
            StatRow("Lowest", m.format(present.min()) + unit, days[values.indexOf(present.min())].date.let { "${it.dayOfMonth} ${it.month.name.take(3).lowercase().replaceFirstChar { c -> c.uppercase() }}" })
            val half = present.size / 2
            if (half >= 2) {
                val first = present.take(half).average(); val second = present.drop(half).average()
                val change = if (m.absoluteDelta) second - first else (second - first) / first * 100
                StatRow("Trend", (if (change >= 0) "▲ " else "▼ ") + if (m.absoluteDelta) "%.1f".format(abs(change)) else "${abs(change).roundToInt()}%",
                    "second half vs first half", m.higherIsBetter?.let { (change >= 0) == it })
            }
            StatRow("Days with data", "${present.size} / ${days.size}")
        }
    }
}

@Composable
fun TrendsScreen(s: UiState) {
    var metric by rememberSaveable { mutableStateOf(Metric.RECOVERY.key) }
    var range by rememberSaveable { mutableIntStateOf(1) }
    val m = Metric.of(metric)
    TabColumn("Trends", "How your numbers move over time", m.color(null)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Metric.entries.filter { e -> s.days.any { e.value(it) != null } }.forEach { e ->
                val sel = e == m
                Text(
                    e.title.uppercase(), color = if (sel) P.screen else P.secondary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(if (sel) e.color(null) else P.card).clickable { metric = e.key }.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
        MetricTrend(s, m, range) { range = it }
        if (m == Metric.RECOVERY || m == Metric.STRAIN) {
            SectionHeader("Strain vs Recovery")
            GlassCard { StrainRecoveryChart(s.window(minOf(ranges[range].second, 30)), Modifier.fillMaxWidth().height(170.dp)) }
        }
    }
}

/** Drill-down from a Key Statistics tile. */
@Composable
fun TrendDetailScreen(s: UiState, key: String, onBack: () -> Unit) {
    val m = Metric.of(key)
    var range by rememberSaveable { mutableIntStateOf(1) }
    DetailScaffold(m.title, m.color(null), onBack) { MetricTrend(s, m, range) { range = it } }
}

/** The Health tab: Health Monitor, Stress Monitor and Healthspan in one place. */
@Composable
fun HealthTabScreen(s: UiState, onOpen: (String) -> Unit) {
    val d = s.selected
    TabColumn("Health", "Vitals, stress and long-term healthspan", P.green) {
        if (d == null) { GlassCard { Secondary("No data yet.") }; return@TabColumn }
        val metrics = HealthMonitor.metrics(d)
        val ok = metrics.count { it.inRange }
        SectionHeader("Health Monitor", "$ok/${metrics.size} in range") { onOpen("health") }
        GlassCard(padding = 14.dp, onClick = { onOpen("health") }) {
            metrics.forEach { mm ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (mm.inRange) Icons.Default.CheckCircle else Icons.Default.Error, null, tint = if (mm.inRange) P.green else P.yellow, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(mm.name, color = P.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Num(mm.value, 18.sp, if (mm.inRange) P.text else P.yellow)
                }
            }
        }

        val stress = d.latestStress
        SectionHeader("Stress Monitor", stress?.let { "${it.oneDecimal()} · ${StressLevel.of(it).title}" }) { onOpen("stress") }
        GlassCard(onClick = { onOpen("stress") }) {
            StressChart(d.stress, d.raw.sleep, dayStartOf(d), Modifier.fillMaxWidth().height(120.dp))
        }

        s.bodyAge?.let { age ->
            SectionHeader("Healthspan") { onOpen("bodyAge") }
            GlassCard(onClick = { onOpen("bodyAge") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Eyebrow("Body age")
                        Num(age.bodyAge.oneDecimal(), 40.sp, if (age.difference <= 0) P.green else P.hurts)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Eyebrow("vs actual")
                        Num("%+.1f".format(age.difference), 24.sp, if (age.difference <= 0) P.green else P.hurts)
                    }
                }
                Spacer(Modifier.height(10.dp))
                age.factors.take(3).forEach { f ->
                    Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(if (f.years <= 0) P.green else P.hurts))
                        Spacer(Modifier.width(8.dp))
                        Text(f.name, color = P.secondary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Text("%+.1f y".format(f.years), color = P.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        SectionHeader("Vitals · 30 days")
        listOf(Metric.HRV, Metric.RHR, Metric.RESP).forEach { m ->
            val w = s.window(30)
            if (w.any { m.value(it) != null }) GlassCard(onClick = { onOpen("trend/${m.key}") }) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Eyebrow(m.title, modifier = Modifier.weight(1f))
                    m.value(d)?.let { Num(m.format(it) + (m.unit?.let { u -> " $u" } ?: ""), 18.sp) }
                }
                Spacer(Modifier.height(8.dp))
                TrendLine(w.map(m.value), m.color(null), Modifier.fillMaxWidth().height(90.dp), format = m.format)
            }
        }
    }
}
