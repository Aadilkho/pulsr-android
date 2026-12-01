package app.pulsr.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pulsr.android.data.UiState
import app.pulsr.android.engine.*
import app.pulsr.android.model.*
import java.time.format.DateTimeFormatter
import kotlin.math.exp
import kotlin.math.roundToInt

@Composable
fun DetailScaffold(title: String, accent: Color, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onBack)
    AuroraBackground(accent) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 16.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                CircleButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = P.text) }
                Spacer(Modifier.width(14.dp))
                Text(title, color = P.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            }
            content()
        }
    }
}

@Composable
fun InsightCallout(text: String) = GlassCard { Secondary(text) }

@Composable
private fun StatRow(name: String, value: String, compare: String? = null, good: Boolean? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name.uppercase(), color = P.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, modifier = Modifier.weight(1f))
        if (compare != null) Text(compare, color = when (good) { true -> P.green; false -> P.hurts; null -> P.secondary }, fontSize = 12.sp, modifier = Modifier.padding(end = 10.dp))
        Text(value, color = P.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}

// MARK: Recovery

@Composable
fun RecoveryScreen(s: UiState, onBack: () -> Unit) {
    val d = s.selected ?: return
    DetailScaffold("Recovery", P.recovery(d.recovery), onBack) {
        Box(Modifier.fillMaxWidth(), Alignment.Center) {
            ScoreRing((d.recovery ?: 0.0) / 100, P.recovery(d.recovery), Modifier.size(190.dp), stroke = 14.dp) {
                BigNumber(d.recovery?.let { "${it.toInt()}" } ?: "–", "%", 56.sp)
            }
        }
        val (title, body) = Insights.headline(d)
        GlassCard(tint = P.recovery(d.recovery)) {
            Text(title, color = P.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp)); Secondary(body)
        }
        GlassCard {
            Eyebrow("Today vs. prior 30 days")
            val hrvBase = Insights.hrvBaselineValue(d)
            d.raw.hrv?.let { StatRow("HRV", "${it.toInt()} ms", hrvBase?.let { b -> "baseline ${b.toInt()}" }, hrvBase?.let { b -> it >= b }) }
            d.raw.restingHR?.let { StatRow("Resting HR", "${it.roundToInt()} bpm", d.rhrBaseline?.let { b -> "baseline ${b.mean.roundToInt()}" }, d.rhrBaseline?.let { b -> it <= b.mean }) }
            d.raw.respiratoryRate?.let { StatRow("Respiratory rate", it.oneDecimal(), d.respBaseline?.let { b -> "baseline ${b.mean.oneDecimal()}" }) }
            d.sleepPerformance?.let { StatRow("Sleep performance", "${it.toInt()}%") }
            val target = ScoreEngine.strainTarget(d.recovery)
            StatRow("Strain target", "${target.start.toInt()}–${target.endInclusive.toInt()}")
        }
        GlassCard {
            Eyebrow("Recovery · 14 days")
            Spacer(Modifier.height(10.dp))
            TrendLine(s.window(14).map { it.recovery }, P.green, Modifier.fillMaxWidth().height(140.dp))
        }
        GlassCard {
            Eyebrow("HRV · 30 days (dashed = baseline)")
            Spacer(Modifier.height(10.dp))
            TrendLine(s.window(30).map { it.raw.hrv }, P.strain, Modifier.fillMaxWidth().height(140.dp), baseline = Insights.hrvBaselineValue(d))
        }
        InsightCallout("Recovery compares last night's HRV (55%), resting heart rate (25%), sleep performance (15%) and respiratory rate (5%) with your own 30-day baseline. Zepp exports HRV as RMSSD; since every score is relative to your own history, that works just like Apple's SDNN.")
    }
}

// MARK: Sleep

@Composable
fun SleepScreen(s: UiState, onBack: () -> Unit) {
    val d = s.selected ?: return
    DetailScaffold("Sleep", P.sleep, onBack) {
        Box(Modifier.fillMaxWidth(), Alignment.Center) {
            ScoreRing((d.sleepPerformance ?: 0.0) / 100, P.sleep, Modifier.size(190.dp), stroke = 14.dp) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    BigNumber(d.sleepPerformance?.let { "${it.toInt()}" } ?: "–", "%", 52.sp)
                    Eyebrow("Performance")
                }
            }
        }
        InsightCallout(Insights.sleepSummary(d))
        d.raw.sleep?.let { sl ->
            GlassCard {
                Row { Eyebrow("Sleep stages"); Spacer(Modifier.weight(1f)); Secondary("${sl.start.shortTime()} – ${sl.end.shortTime()}", size = 12.sp) }
                Spacer(Modifier.height(12.dp))
                if (sl.hasStages) {
                    Hypnogram(sl, Modifier.fillMaxWidth().height(120.dp))
                    Spacer(Modifier.height(10.dp))
                    listOf(SleepStage.AWAKE to P.awake, SleepStage.REM to P.rem, SleepStage.CORE to P.light, SleepStage.DEEP to P.deep).forEach { (st, c) ->
                        Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(c))
                            Spacer(Modifier.width(8.dp))
                            Text(st.title, color = P.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                            Text(sl.duration(st).hoursMinutes(), color = P.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("  ${((sl.duration(st) / sl.inBed) * 100).roundToInt()}%", color = P.secondary, fontSize = 12.sp, modifier = Modifier.width(48.dp))
                        }
                    }
                } else Secondary("This night has no stage data — only total time asleep.")
            }
        }
        GlassCard {
            Eyebrow("Breakdown")
            StatRow("Hours vs needed", d.hoursVsNeeded?.let { "${(it * 100).toInt()}%" } ?: "–")
            StatRow("Consistency", d.sleepConsistency?.let { "${(it * 100).toInt()}%" } ?: "–")
            StatRow("Efficiency", d.sleepEfficiency?.let { "${(it * 100).toInt()}%" } ?: "–")
            StatRow("Restorative (deep + REM)", d.raw.sleep?.restorativeShare?.let { "${(it * 100).toInt()}%" } ?: "–")
            StatRow("Sleep need", d.sleepNeed.hoursMinutes())
        }
        GlassCard {
            Eyebrow("Hours slept vs. needed · 14 days")
            Spacer(Modifier.height(10.dp))
            SleepBars(s.window(14), Modifier.fillMaxWidth().height(140.dp))
        }
    }
}

// MARK: Strain

@Composable
fun StrainScreen(s: UiState, onBack: () -> Unit) {
    val d = s.selected ?: return
    val target = ScoreEngine.strainTarget(d.recovery)
    DetailScaffold("Strain", P.strain, onBack) {
        Box(Modifier.fillMaxWidth(), Alignment.Center) {
            ScoreRing(d.strain / 21, P.strain, Modifier.size(190.dp), stroke = 14.dp, marker = target.endInclusive / 21) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    BigNumber(d.strain.oneDecimal(), size = 52.sp)
                    Eyebrow("of 21")
                }
            }
        }
        Secondary("Target ${target.start.toInt()}–${target.endInclusive.toInt()} based on your recovery", modifier = Modifier.align(Alignment.CenterHorizontally))
        InsightCallout(Insights.strainSummary(d))
        GlassCard {
            Eyebrow("Heart rate")
            Spacer(Modifier.height(10.dp))
            if (d.raw.heartRate.isEmpty()) Secondary("No heart rate for this day.")
            else HeartRateChart(d.raw.heartRate, d.raw.sleep, dayStartOf(d), Modifier.fillMaxWidth().height(150.dp))
        }
        GlassCard {
            Eyebrow("Time in zones (% of max HR ${s.profile.maxHeartRate.toInt()})")
            Spacer(Modifier.height(8.dp))
            val mx = d.zoneMinutes.drop(1).maxOrNull() ?: 1.0
            for (z in 1..5) ZoneBar(z, d.zoneMinutes[z], mx)
        }
        GlassCard {
            Eyebrow("Activities")
            Spacer(Modifier.height(6.dp))
            if (d.raw.workouts.isEmpty()) Secondary("No workouts recorded.")
            d.raw.workouts.forEach { w ->
                ActivityRow(Icons.AutoMirrored.Filled.DirectionsRun, P.strain,
                    (d.workoutStrain[w.id] ?: 0.0).oneDecimal(), w.name, "${w.start.shortTime()} · ${(w.duration / 60).toInt()} min")
            }
            StatRow("Steps", "%,d".format(d.raw.steps.toInt()))
            StatRow("Active energy", "${d.raw.activeEnergy.toInt()} kcal")
        }
    }
}

// MARK: Stress

@Composable
fun StressScreen(s: UiState, onBack: () -> Unit) {
    val d = s.selected ?: return
    DetailScaffold("Stress Monitor", P.stressMid, onBack) {
        val latest = d.latestStress
        GlassCard {
            Eyebrow("Current")
            Row(verticalAlignment = Alignment.Bottom) {
                BigNumber(latest?.oneDecimal() ?: "–", size = 48.sp, color = P.stress(latest ?: 0.0))
                Spacer(Modifier.width(10.dp))
                Text(latest?.let { StressLevel.of(it).title } ?: "No data", color = P.stress(latest ?: 0.0), fontSize = 18.sp, modifier = Modifier.padding(bottom = 10.dp))
            }
            d.stress.lastOrNull()?.let { Secondary("Last updated ${it.time.shortTime()}", size = 12.sp) }
        }
        GlassCard {
            Eyebrow("Through the day")
            Spacer(Modifier.height(10.dp))
            StressChart(d.stress, d.raw.sleep, dayStartOf(d), Modifier.fillMaxWidth().height(140.dp))
        }
        val awake = d.stress.filter { p -> d.raw.sleep?.contains(p.time) != true }
        if (awake.isNotEmpty()) GlassCard {
            Eyebrow("Total day")
            val shares = listOf(awake.count { it.level < 1 }, awake.count { it.level >= 1 && it.level < 2 }, awake.count { it.level >= 2 }).map { it.toDouble() / awake.size }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                listOf("Low" to P.stressLow, "Medium" to P.stressMid, "High" to P.stressHigh).forEachIndexed { i, (n, c) ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${(shares[i] * 100).roundToInt()}%", color = c, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                        Eyebrow(n)
                    }
                }
            }
        }
        InsightCallout(Insights.stressSummary(d))
    }
}

// MARK: Health monitor

@Composable
fun HealthScreen(s: UiState, onBack: () -> Unit) {
    val d = s.selected ?: return
    DetailScaffold("Health Monitor", P.green, onBack) {
        val metrics = HealthMonitor.metrics(d)
        GlassCard {
            if (metrics.isEmpty()) Secondary("No overnight vitals for this day.")
            metrics.forEachIndexed { i, m ->
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(m.name.uppercase(), color = P.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
                        Secondary("Your range ${m.range}", size = 12.sp)
                    }
                    Text(m.value, color = P.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(10.dp))
                    Badge(if (m.inRange) "✓" else "!", if (m.inRange) P.green else P.yellow)
                }
                if (i < metrics.size - 1) HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
            }
        }
        InsightCallout("Ranges are your personal 30-day normal (±2 standard deviations). Several metrics out of range at once can be an early sign of illness, overtraining or poor sleep.")
    }
}

// MARK: Body age

@Composable
fun BodyAgeScreen(s: UiState, onBack: () -> Unit) {
    DetailScaffold("Body Age", P.green, onBack) {
        val age = s.bodyAge
        if (age == null) { InsightCallout("Body Age needs at least a week of data."); return@DetailScaffold }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            RecoveryOrb(P.green, Modifier.size(160.dp), bpm = 50.0)
            BigNumber(age.bodyAge.oneDecimal(), size = 56.sp)
            Text(
                if (age.difference <= 0) "${(-age.difference).oneDecimal()} years younger than ${age.chronological.toInt()}" else "${age.difference.oneDecimal()} years older than ${age.chronological.toInt()}",
                color = if (age.difference <= 0) P.green else P.hurts, fontWeight = FontWeight.SemiBold,
            )
        }
        GlassCard {
            Row { Eyebrow("What moves it"); Spacer(Modifier.weight(1f)); Eyebrow("Years") }
            age.factors.forEach { f ->
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.name, color = P.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Secondary(f.value, size = 12.sp)
                    }
                    Text("%+.1f".format(f.years), color = if (f.years <= 0) P.green else P.hurts, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        InsightCallout("Body Age is an estimate built from published population norms for VO₂ max, resting heart rate, HRV, sleep and activity. It is a motivational trend, not a medical measurement.")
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
        GlassCard {
            Eyebrow("Loaded history")
            StatRow("Days loaded", "${s.days.size}")
            StatRow("Nights with HRV", "${s.days.count { it.raw.hrv != null }}")
            StatRow("Nights with sleep", "${s.days.count { it.raw.sleep != null }}")
            StatRow("Days with heart rate", "${s.days.count { it.raw.heartRate.isNotEmpty() }}")
            StatRow("Full-history access", if (s.hasHistoryPermission) "Granted" else "Last 30 days only")
            StatRow("Load time", "${s.loadMillis / 1000.0}s")
        }
        GlassCard(onClick = onReloadAll) {
            Text(if (s.isLoading) "Reloading…" else "Reload all history", color = P.strain, fontWeight = FontWeight.SemiBold)
            Secondary("Pulsr caches older days and re-reads only the last 3 on refresh. Use this if Zepp back-filled older data.", size = 12.sp)
        }
        GlassCard(onClick = onOpenHealthConnect) {
            Text("Open Health Connect", color = P.strain, fontWeight = FontWeight.SemiBold)
            Secondary("Manage permissions, or check that Zepp is allowed to write data.", size = 12.sp)
        }
        InsightCallout("Pulsr reads what Zepp writes to Health Connect. Open Zepp regularly (or keep it running in the background) so new strap data syncs through.")
    }
}
