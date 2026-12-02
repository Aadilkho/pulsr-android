package app.pulsr.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pulsr.android.data.UiState
import app.pulsr.android.engine.*
import app.pulsr.android.model.*
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

/** (current page, page count) when a detail screen sits in a swipeable pager. */
val LocalPagerDots = androidx.compose.runtime.compositionLocalOf<Pair<Int, Int>?> { null }

@Composable
fun DetailScaffold(title: String, accent: Color, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onBack)
    AuroraBackground(accent) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = P.text) }
                Text(title.uppercase(), color = P.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(48.dp))
            }
            LocalPagerDots.current?.let { (page, count) ->
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.Center) {
                    repeat(count) { i ->
                        Box(Modifier.padding(horizontal = 3.dp).size(if (i == page) 16.dp else 6.dp, 6.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if (i == page) accent else P.tertiary))
                    }
                }
            }
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
    }
}

@Composable
fun InsightCallout(text: String) = GlassCard { Secondary(text, color = P.text.copy(alpha = 0.85f)) }

/** Big centred ring with the score and a caps status line under it. */
@Composable
private fun HeroRing(progress: Double, color: Color, value: String, unit: String?, status: String, sub: String? = null) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ScoreRing(progress, color, Modifier.size(190.dp), stroke = 13.dp) {
            Row(verticalAlignment = Alignment.Bottom) {
                Num(value, 64.sp)
                if (unit != null) Text(unit, color = P.text, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(status.uppercase(), color = color, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)
        if (sub != null) Secondary(sub, size = 12.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

private fun pct(v: Double?) = v?.let { "${(it * 100).roundToInt()}%" } ?: "–"
private val dateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM")

private fun vsAvg(value: Double?, avg: Double?, unit: String = "", absolute: Boolean = false, decimals: Int = 0): String? {
    if (value == null || avg == null) return null
    return if (absolute) "%+.${decimals}f%s vs 30d avg".format(value - avg, unit)
    else "%+d%% vs 30d avg".format(((value - avg) / avg * 100).roundToInt())
}

// MARK: Recovery

@Composable
fun RecoveryScreen(s: UiState, onBack: () -> Unit) {
    val d = s.selected ?: return
    val color = P.recovery(d.recovery)
    DetailScaffold("Recovery", color, onBack) {
        val (title, body) = Insights.headline(d)
        HeroRing((d.recovery ?: 0.0) / 100, color, d.recovery?.roundToInt()?.toString() ?: "–", if (d.recovery != null) "%" else null, title,
            if (d.isCalibrating) "Calibrating — scores settle after 3 nights" else d.date.format(dateFmt))
        InsightCallout(body)

        SectionHeader("Last 24 hours", "heart rate")
        GlassCard {
            val end = if (s.isToday) java.time.Instant.now() else d.date.plusDays(1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant()
            val pts = s.window(2).flatMap { it.raw.heartRate }
            Last24hChart(pts, end, d.raw.sleep, d.raw.restingHR, d.raw.hrv, Modifier.fillMaxWidth().height(170.dp))
            Spacer(Modifier.height(10.dp))
            val inRange = pts.filter { it.time.isAfter(end.minusSeconds(86400)) && !it.time.isAfter(end) }
            val sleepPts = d.raw.sleep?.let { sl -> inRange.filter { sl.contains(it.time) } }.orEmpty()
            Row {
                listOf(
                    "Lowest" to inRange.minOfOrNull { it.bpm },
                    "Avg asleep" to sleepPts.map { it.bpm }.average().takeIf { !it.isNaN() },
                    "Avg awake" to (inRange - sleepPts.toSet()).map { it.bpm }.average().takeIf { !it.isNaN() },
                    "Highest" to inRange.maxOfOrNull { it.bpm },
                ).forEach { (n, v) ->
                    Column(Modifier.weight(1f)) {
                        Num(v?.roundToInt()?.toString() ?: "–", 20.sp)
                        Text(n.uppercase(), color = P.secondary, fontSize = 10.sp, letterSpacing = 1.sp)
                    }
                }
            }
        }

        val parts = d.recoveryParts
        val v = d.vitals
        if (parts != null) {
            SectionHeader("What drove it")
            GlassCard {
                Secondary("Each bar is how far that input pushed today's score up or down.", size = 12.sp)
                Spacer(Modifier.height(4.dp))
                ContributionBar("Heart Rate Variability", v?.let { "${d.raw.hrv?.roundToInt()} ms · %+d%% vs %d".format(it.hrvPct.roundToInt(), it.baselineHrv.roundToInt()) } ?: "", parts.hrv, 1.0)
                ContributionBar("Resting Heart Rate", v?.let { "${d.raw.restingHR?.roundToInt() ?: "–"} bpm · %+.0f vs %.0f".format(it.rhr, it.baselineRhr) } ?: "", parts.rhr, 1.0)
                ContributionBar("Respiratory Rate", v?.resp?.let { "${d.raw.respiratoryRate?.oneDecimal()} rpm · %+.1f".format(it) } ?: "no data", parts.resp, 1.0)
                // Sleep is centred on an 85 % night so a typical night reads neutral.
                ContributionBar("Sleep Performance", d.sleepPerformance?.let { "${it.roundToInt()}%" } ?: "no sleep recorded", parts.sleep - ScoreEngine.Cal.R_SLEEP * 0.85, 1.0)
            }
        }

        SectionHeader("Vitals", "Last night")
        GlassCard(padding = 14.dp) {
            Metric.entries.filter { it in listOf(Metric.HRV, Metric.RHR, Metric.RESP, Metric.SPO2, Metric.SKIN_TEMP) }.forEach { m ->
                val c = m.compare(s)
                c.value?.let { StatRow(m.title, m.format(it) + (m.unit?.let { u -> " $u" } ?: ""), c.change?.let { ch -> (if (ch >= 0) "▲ " else "▼ ") + c.changeText + " vs 30d" }, c.change?.let { ch -> m.higherIsBetter?.let { (ch >= 0) == it } }) }
            }
        }

        SectionHeader("Last 7 days")
        GlassCard {
            val w = s.window(7)
            DayBars(w.map { it.date }, w.map { it.recovery }, 100.0, { P.recovery(it) }, Modifier.fillMaxWidth().height(170.dp), format = { "${it.roundToInt()}%" })
        }
        SectionHeader("HRV · 30 days", "dashed = baseline")
        GlassCard {
            val w = s.window(30)
            TrendLine(w.map { it.raw.hrv }, P.neutralBlue, Modifier.fillMaxWidth().height(150.dp), baseline = Insights.hrvBaselineValue(d), dates = w.map { it.date })
        }
        InsightCallout("Recovery compares last night's HRV, resting heart rate and respiratory rate with your own recent baseline (7-night half-life), plus how well you slept. Green 67–100 means primed, yellow 34–66 maintaining, red 0–33 prioritise rest.")
    }
}

// MARK: Sleep

@Composable
fun SleepScreen(s: UiState, onBack: () -> Unit) {
    val d = s.selected ?: return
    val sleep = d.raw.sleep
    DetailScaffold("Sleep", P.sleep, onBack) {
        val perf = d.sleepPerformance
        val band = when { perf == null -> "No sleep recorded"; perf >= 85 -> "Optimal"; perf >= 70 -> "Sufficient"; else -> "Poor" }
        HeroRing((perf ?: 0.0) / 100, P.sleep, perf?.roundToInt()?.toString() ?: "–", if (perf != null) "%" else null, band,
            sleep?.let { "${it.start.shortTime()} – ${it.end.shortTime()}" })

        GlassCard {
            Row {
                Column(Modifier.weight(1f)) {
                    Eyebrow("Hours of sleep")
                    Num(sleep?.asleep?.hoursMinutes() ?: "–", 30.sp)
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Eyebrow("Sleep needed", P.sleep)
                    Num(d.sleepNeed.hoursMinutes(), 30.sp, P.sleep)
                }
            }
        }
        InsightCallout(Insights.sleepSummary(d))

        if (sleep != null && sleep.hasStages) {
            SectionHeader("Sleep stages")
            GlassCard {
                Hypnogram(sleep, Modifier.fillMaxWidth().height(150.dp))
                Spacer(Modifier.height(14.dp))
                StageBreakdown(sleep)
            }
        }

        SectionHeader("Sleep performance")
        GlassCard(padding = 14.dp) {
            StatRow("Hours vs needed", pct(d.hoursVsNeeded), "45% of the score", d.hoursVsNeeded?.let { it >= 0.85 })
            StatRow("Sleep efficiency", pct(d.sleepEfficiency), "time asleep ÷ time in bed", d.sleepEfficiency?.let { it >= 0.85 })
            StatRow("Sleep consistency", pct(d.sleepConsistency), "same sleep/wake times over 4 days", d.sleepConsistency?.let { it >= 0.75 })
            StatRow("Restorative sleep", pct(sleep?.restorativeShare), "deep + REM", sleep?.restorativeShare?.let { it >= 0.4 })
            StatRow("Sleep debt", (d.sleepDebtMinutes * 60).hoursMinutes(), "carried from recent nights", d.sleepDebtMinutes < 30)
        }

        d.sleepNeedParts?.let { p ->
            SectionHeader("Why you needed ${d.sleepNeed.hoursMinutes()}")
            GlassCard(padding = 14.dp) {
                StatRow("Baseline", (p.baseline * 60).hoursMinutes(), "set in Settings")
                StatRow("Recent strain", "+" + (p.strain * 60).hoursMinutes(), "yesterday's strain")
                StatRow("Sleep debt", "+" + (p.debt * 60).hoursMinutes(), "unmet need, decayed over 5 nights")
                if (p.naps != 0.0) StatRow("Naps", (p.naps * 60).hoursMinutes())
            }
        }

        SectionHeader("Last 7 nights", "bar = slept · tick = needed")
        GlassCard { SleepBars(s.window(7), Modifier.fillMaxWidth().height(170.dp)) }

        SectionHeader("During sleep")
        GlassCard(padding = 14.dp) {
            d.raw.restingHR?.let { StatRow("Resting heart rate", "${it.roundToInt()} bpm", vsAvg(it, d.rhrBaseline?.mean, " bpm", true), d.rhrBaseline?.let { b -> it <= b.mean }) }
            d.raw.hrv?.let { StatRow("HRV", "${it.roundToInt()} ms", vsAvg(it, Insights.hrvBaselineValue(d)), Insights.hrvBaselineValue(d)?.let { b -> it >= b }) }
            d.raw.respiratoryRate?.let { StatRow("Respiratory rate", "${it.oneDecimal()} rpm", vsAvg(it, d.respBaseline?.mean, "", true, 1)) }
            d.raw.spo2?.let { StatRow("Blood oxygen", "${(it * 100).roundToInt()}%") }
        }
    }
}

// MARK: Strain

@Composable
fun StrainScreen(s: UiState, onBack: () -> Unit) {
    val d = s.selected ?: return
    DetailScaffold("Strain", P.strain, onBack) {
        val band = when { d.strain < 10 -> "Light"; d.strain < 14 -> "Moderate"; d.strain < 18 -> "High"; else -> "All out" }
        HeroRing(d.strain / 21, P.strain, d.strain.oneDecimal(), null, band,
            "${d.cycleStart?.shortTime() ?: ""} – ${if (s.isToday) "now" else d.cycleEnd?.shortTime() ?: ""} · sleep to sleep")

        val target = ScoreEngine.strainTarget(d.recovery)
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Eyebrow("Strain target", modifier = Modifier.weight(1f))
                Num("${target.start.oneDecimal()}–${target.endInclusive.oneDecimal()}", 18.sp, P.strain)
            }
            Spacer(Modifier.height(10.dp))
            TargetGauge(d.strain, 21.0, target, P.strain)
            Spacer(Modifier.height(6.dp))
            Secondary(
                when {
                    d.recovery == null -> "Target is based on your recovery; it uses a mid-range default until recovery is available."
                    d.strain < target.start -> "%.1f more strain reaches today's optimal range for a %d%% recovery.".format(target.start - d.strain, d.recovery.roundToInt())
                    d.strain <= target.endInclusive -> "You're in the optimal range for a ${d.recovery.roundToInt()}% recovery."
                    else -> "You're past today's optimal range — extra strain now costs more recovery than it builds."
                }, size = 12.sp,
            )
        }

        SectionHeader("Heart rate")
        GlassCard {
            CycleHeartRateChart(d, Modifier.fillMaxWidth().height(180.dp))
            Spacer(Modifier.height(8.dp))
            Row {
                val hr = d.cycleHeartRate
                listOf(
                    "Avg" to (hr.map { it.bpm }.average().takeIf { !it.isNaN() }),
                    "Max" to hr.maxOfOrNull { it.bpm },
                    "Resting" to d.strainRestingHR,
                    "Max HR" to d.maxHeartRate,
                ).forEach { (n, v) ->
                    Column(Modifier.weight(1f)) {
                        Num(v?.roundToInt()?.toString() ?: "–", 20.sp)
                        Text(n.uppercase(), color = P.secondary, fontSize = 10.sp, letterSpacing = 1.sp)
                    }
                }
            }
        }

        SectionHeader("Heart rate zones", "% of HR reserve")
        GlassCard {
            val max = d.zoneMinutes.drop(1).maxOrNull()?.coerceAtLeast(1.0) ?: 1.0
            for (z in 5 downTo 0) {
                val lo = d.strainRestingHR + (0.4 + 0.1 * z) * (d.maxHeartRate - d.strainRestingHR)
                val hi = d.strainRestingHR + (0.5 + 0.1 * z) * (d.maxHeartRate - d.strainRestingHR)
                val range = when (z) { 0 -> "< ${(d.strainRestingHR + 0.5 * (d.maxHeartRate - d.strainRestingHR)).roundToInt()} bpm"; 5 -> "${lo.roundToInt()}+ bpm"; else -> "${lo.roundToInt()}–${hi.roundToInt()} bpm" }
                ZoneBar(z, d.zoneMinutes[z], if (z == 0) d.zoneMinutes[0] else max, range)
            }
        }

        if (d.raw.workouts.isNotEmpty()) {
            SectionHeader("Activities")
            d.raw.workouts.forEach { w ->
                ActivityRow(if (w.isStrength) Icons.Default.FitnessCenter else Icons.AutoMirrored.Filled.DirectionsRun, P.strain, (d.workoutStrain[w.id] ?: 0.0).oneDecimal(), w.name,
                    "${w.start.shortTime()} – ${w.end.shortTime()} · ${(w.duration / 60).toInt()} min" + (w.energyKcal?.let { " · ${it.roundToInt()} kcal" } ?: ""))
            }
        }

        SectionHeader("Last 7 days")
        GlassCard {
            val w = s.window(7)
            DayBars(w.map { it.date }, w.map { it.strain }, 21.0, { P.strain }, Modifier.fillMaxWidth().height(170.dp), format = { it.oneDecimal() })
        }
        GlassCard(padding = 14.dp) {
            StatRow("Steps", "%,d".format(d.raw.steps.roundToInt()))
            if (d.raw.activeEnergy > 0) StatRow("Active calories", "${d.raw.activeEnergy.roundToInt()} kcal")
            StatRow("Cardio load", d.strainLoad.oneDecimal(), "zone-weighted minutes")
        }
        InsightCallout(Insights.strainSummary(d) + " Strain is logarithmic: going from 10 to 11 takes much less effort than going from 18 to 19.")
    }
}

// MARK: Stress

@Composable
fun StressScreen(s: UiState, onBack: () -> Unit) {
    val d = s.selected ?: return
    val level = d.latestStress
    DetailScaffold("Stress Monitor", level?.let { P.stress(it) } ?: P.stressLow, onBack) {
        HeroRing((level ?: 0.0) / 3, level?.let { P.stress(it) } ?: P.tertiary, level?.oneDecimal() ?: "–", null,
            level?.let { StressLevel.of(it).title } ?: "No data", "latest · 0 to 3 scale")
        SectionHeader("Today")
        GlassCard {
            StressChart(d.stress, d.raw.sleep, dayStartOf(d), Modifier.fillMaxWidth().height(170.dp))
        }
        val awake = d.stress.filter { p -> d.raw.sleep?.contains(p.time) != true }
        if (awake.isNotEmpty()) {
            GlassCard(padding = 14.dp) {
                listOf(StressLevel.LOW to P.stressLow, StressLevel.MEDIUM to P.stressMid, StressLevel.HIGH to P.stressHigh).forEach { (lv, c) ->
                    val mins = awake.count { StressLevel.of(it.level) == lv } * 15.0
                    StatRow("${lv.title} stress", (mins * 60).hoursMinutes(), "${(mins / (awake.size * 15) * 100).roundToInt()}% of awake time", dot = c)
                }
            }
        }
        InsightCallout(Insights.stressSummary(d))
        SectionHeader("Last 7 days", "avg awake stress")
        GlassCard {
            val w = s.window(7)
            DayBars(w.map { it.date }, w.map(Metric.STRESS.value), 3.0, { P.stress(it) }, Modifier.fillMaxWidth().height(160.dp), format = { it.oneDecimal() })
        }
        InsightCallout("Stress compares your heart rate with your own calm baseline from the last 14 days (1.0 is a typical calm moment). Workouts and moving minutes are left out — that's strain, not stress. Health Connect has no minute-by-minute HRV, so this is heart-rate based.")
    }
}

// MARK: Health Monitor

@Composable
fun HealthScreen(s: UiState, onBack: () -> Unit) {
    val d = s.selected ?: return
    DetailScaffold("Health Monitor", P.green, onBack) {
        val metrics = HealthMonitor.metrics(d)
        val ok = metrics.count { it.inRange }
        HeroRing(if (metrics.isEmpty()) 0.0 else ok.toDouble() / metrics.size, if (ok == metrics.size) P.green else P.yellow, "$ok/${metrics.size}", null,
            if (ok == metrics.size) "Within range" else "Out of range", "overnight vitals vs your normal")
        if (d.healthFlags.size >= 2) {
            GlassCard(tint = P.yellow) {
                Text("SEVERAL VITALS ARE OFF BASELINE", color = P.yellow, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Spacer(Modifier.height(4.dp))
                Secondary("${d.healthFlags.joinToString(", ")} moved together. This often shows up before illness or after heavy training, travel or alcohol. Not a diagnosis.")
            }
        }
        GlassCard(padding = 14.dp) {
            metrics.forEach { m ->
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (m.inRange) Icons.Default.CheckCircle else Icons.Default.Error, null, tint = if (m.inRange) P.green else P.yellow, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(m.name, color = P.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Secondary("Your range ${m.range}", size = 12.sp)
                    }
                    Num(m.value, 20.sp, if (m.inRange) P.text else P.yellow)
                }
                HorizontalDivider(color = P.divider)
            }
        }
        InsightCallout("Health Monitor checks last night's vitals against your own normal range (mean ± 2 SD over the last 30 days). One metric out of range is common; several at once is worth paying attention to.")
    }
}

// MARK: Body age

@Composable
fun BodyAgeScreen(s: UiState, onBack: () -> Unit) {
    DetailScaffold("Healthspan", P.green, onBack) {
        val age = s.bodyAge
        if (age == null) { InsightCallout("Body Age needs at least a week of data."); return@DetailScaffold }
        val younger = age.difference <= 0
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Eyebrow("Body age")
            Num(age.bodyAge.oneDecimal(), 72.sp, if (younger) P.green else P.hurts)
            Text(
                (if (younger) "${abs(age.difference).oneDecimal()} years younger" else "${age.difference.oneDecimal()} years older") + " than your ${age.chronological.toInt()}",
                color = P.secondary, fontSize = 14.sp,
            )
        }
        val pace = ScoreEngine.paceOfAging(s.bodyAgeHistory)
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Eyebrow("Pace of aging")
                    Num(pace?.let { "%.1f×".format(it) } ?: "–", 34.sp, pace?.let { if (it <= 1.0) P.green else P.hurts } ?: P.secondary)
                }
                Secondary(
                    when {
                        pace == null -> "Needs 6 months of history. Set History to 180+ days in Settings."
                        pace < 0.95 -> "You're aging slower than the calendar."
                        pace <= 1.05 -> "You're aging in step with the calendar."
                        else -> "You're aging faster than the calendar."
                    }, size = 13.sp, modifier = Modifier.weight(1.3f),
                )
            }
            if (s.bodyAgeHistory.size >= 2) {
                Spacer(Modifier.height(12.dp))
                TrendLine(s.bodyAgeHistory.map { it.second }, P.green, Modifier.fillMaxWidth().height(120.dp), format = { it.oneDecimal() }, baseline = age.chronological, dates = s.bodyAgeHistory.map { it.first })
                Secondary("Weekly body age · dashed line is your actual age", size = 11.sp)
            }
        }
        val projected = age.bodyAge + 20 * (pace ?: 1.0)
        SectionHeader("In 20 years")
        GlassCard {
            Row(verticalAlignment = Alignment.Bottom) {
                Num(projected.oneDecimal(), 40.sp, if (projected <= age.chronological + 20) P.green else P.hurts)
                Secondary("  body age at ${age.chronological.toInt() + 20}", size = 14.sp, modifier = Modifier.padding(bottom = 6.dp))
            }
            val diff = age.chronological + 20 - projected
            Secondary((if (diff >= 0) "%.1f years younger".format(diff) else "%.1f years older".format(-diff)) + " than your age then, if nothing changes.", size = 13.sp)
            Spacer(Modifier.height(12.dp))
            ProjectionChart(age.chronological, age.bodyAge, pace ?: 1.0, Modifier.fillMaxWidth().height(150.dp))
            Secondary("A projection from your current pace — shading is its likely range. Until there are 6 months of history it assumes a normal 1× pace. Habits change it.", size = 11.sp)
        }
        SectionHeader("What moves it", "years")
        GlassCard(padding = 14.dp) {
            age.factors.forEach { f ->
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.name, color = P.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Secondary(f.value, size = 12.sp)
                    }
                    Num("%+.1f".format(f.years), 20.sp, if (f.years <= 0) P.green else P.hurts)
                }
                HorizontalDivider(color = P.divider)
            }
        }
        InsightCallout("Body Age is an estimate built from published population norms for VO₂ max, resting heart rate, HRV, sleep and activity over the last 30 days. It is a motivational trend, not a medical measurement.")
    }
}

// MARK: Data sources

private val stampFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM HH:mm")

@Composable
fun DataScreen(s: UiState, onBack: () -> Unit, onOpenHealthConnect: () -> Unit, onReloadAll: () -> Unit) {
    DetailScaffold("Data Sources", P.strain, onBack) {
        GlassCard {
            Eyebrow("Health Connect · last 30 days")
            Spacer(Modifier.height(6.dp))
            if (s.diagnostics.isEmpty()) Secondary("Reading…")
            s.diagnostics.forEach { (name, count, latest) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, color = P.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Secondary(latest?.atZone(java.time.ZoneId.systemDefault())?.format(stampFmt) ?: "none", size = 12.sp, modifier = Modifier.padding(end = 12.dp))
                    Text("$count", color = if (count > 0) P.green else P.hurts, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        GlassCard(padding = 14.dp) {
            Eyebrow("Loaded history")
            StatRow("Days loaded", "${s.days.size}")
            StatRow("Nights with HRV", "${s.days.count { it.raw.hrv != null }}")
            StatRow("Nights with sleep", "${s.days.count { it.raw.sleep != null }}")
            StatRow("Days with heart rate", "${s.days.count { it.raw.heartRate.isNotEmpty() }}")
            StatRow("Full-history access", if (s.hasHistoryPermission) "Granted" else "30 days")
            StatRow("Load time", "${s.loadMillis / 1000.0}s")
        }
        GlassCard(onClick = onReloadAll) {
            Text(if (s.isLoading) "RELOADING…" else "RELOAD ALL HISTORY", color = P.strain, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Secondary("Pulsr caches older days and re-reads only the last 3 on refresh. Use this if Zepp back-filled older data.", size = 12.sp)
        }
        GlassCard(onClick = onOpenHealthConnect) {
            Text("OPEN HEALTH CONNECT", color = P.strain, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Secondary("Manage permissions, or check that Zepp is allowed to write data.", size = 12.sp)
        }
        InsightCallout("Pulsr reads what Zepp writes to Health Connect. Open Zepp regularly (or keep it running in the background) so new strap data syncs through.")
    }
}
