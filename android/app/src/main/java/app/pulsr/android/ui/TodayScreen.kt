package app.pulsr.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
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

internal val dayLabelFmt = DateTimeFormatter.ofPattern("EEE, d MMM")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(
    s: UiState,
    onStep: (Int) -> Unit,
    onRefresh: () -> Unit,
    onOpen: (String) -> Unit,
    onToggleRings: () -> Unit = {},
) {
    val d = s.selected
    AuroraBackground(accent = P.recovery(d?.recovery)) {
        PullToRefreshBox(isRefreshing = s.isLoading, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 16.dp).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Header(s, onStep, onOpen, onToggleRings)
                when {
                    d != null -> {
                        // Swipe across the rings to move between days (right = earlier).
                        Box(Modifier.daySwipe(s, onStep)) { if (s.ringStack) Stack(d, onOpen) else Dials(d, onOpen) }
                        CoachNote(s, d) { onOpen("recovery") }
                        Monitors(d, onOpen)
                        SectionHeader("My Day")
                        StrainCoach(d) { onOpen("strain") }
                        Activities(d, onOpen)
                        if (s.isToday) Tonight(s, d) { onOpen("sleep") }
                        SectionHeader("Key Statistics", "vs 30-day avg")
                        KeyStatistics(s, onOpen)
                        SectionHeader("This Week", "Strain · Recovery")
                        GlassCard {
                            StrainRecoveryChart(s.window(7), Modifier.fillMaxWidth().height(160.dp))
                        }
                        s.bodyAge?.let { BodyAgeTeaser(it) { onOpen("bodyAge") } }
                    }
                    s.isLoading -> Box(Modifier.fillMaxWidth().padding(top = 120.dp), Alignment.Center) { CircularProgressIndicator(color = P.accent) }
                    else -> GlassCard(Modifier.padding(top = 60.dp)) {
                        Text("No data yet", color = P.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Secondary(s.error ?: "Wear your Helio Strap through the day and to bed, open Zepp so it syncs to Health Connect, then pull to refresh.")
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(s: UiState, onStep: (Int) -> Unit, onOpen: (String) -> Unit, onToggleRings: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        CircleButton(onClick = { onOpen("settings") }) { Text(s.profile.initials, color = P.text, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.weight(1f))
        IconButton(enabled = s.selectedIndex > 0, onClick = { onStep(-1) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous day", tint = if (s.selectedIndex > 0) P.text else P.tertiary)
        }
        Text(
            if (s.isToday || s.days.isEmpty()) "TODAY" else s.selected!!.date.format(dayLabelFmt).uppercase(),
            color = P.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 110.dp),
        )
        IconButton(enabled = !s.isToday, onClick = { onStep(1) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next day", tint = if (!s.isToday) P.text else P.tertiary)
        }
        Spacer(Modifier.weight(1f))
        CircleButton(onClick = onToggleRings) { Icon(if (s.ringStack) Icons.Default.ViewWeek else Icons.Default.DonutLarge, "Ring style", tint = P.text, modifier = Modifier.size(19.dp)) }
        Spacer(Modifier.width(8.dp))
        CircleButton(onClick = { onOpen("data") }) { Icon(Icons.Default.Sync, "Data sources", tint = P.text, modifier = Modifier.size(19.dp)) }
    }
}

@Composable
fun CircleButton(enabled: Boolean = true, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(P.glass).border(1.dp, P.glassBorder, CircleShape).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun Dials(d: DayScores, onOpen: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        Dial(
            (d.sleepPerformance ?: 0.0) / 100, P.sleep, d.sleepPerformance?.roundToInt()?.toString() ?: "–", if (d.sleepPerformance != null) "%" else null,
            "Sleep", Modifier.weight(1f),
        ) { onOpen("sleep") }
        Dial(
            (d.recovery ?: 0.0) / 100, P.recovery(d.recovery), d.recovery?.roundToInt()?.toString() ?: "–", if (d.recovery != null) "%" else null,
            "Recovery", Modifier.weight(1f),
        ) { onOpen("recovery") }
        Dial(d.strain / 21, P.strain, d.strain.oneDecimal(), null, "Strain", Modifier.weight(1f)) { onOpen("strain") }
    }
}

/** Concentric rings with the recovery score in the middle and a legend underneath. */
@Composable
private fun Stack(d: DayScores, onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        NestedRings(d.recovery, d.strain, d.sleepPerformance, Modifier.size(230.dp).clip(CircleShape).clickable { onOpen("recovery") }) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Num(d.recovery?.roundToInt()?.toString() ?: "–", 46.sp)
                Eyebrow("Recovery")
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf(
                Triple("Recovery", d.recovery?.let { "${it.roundToInt()}%" } ?: "–", P.recovery(d.recovery) to "recovery"),
                Triple("Strain", d.strain.oneDecimal(), P.orange to "strain"),
                Triple("Sleep", d.sleepPerformance?.let { "${it.roundToInt()}%" } ?: "–", P.sleep to "sleep"),
            ).forEach { (name, v, cr) ->
                Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable { onOpen(cr.second) }.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(cr.first))
                        Spacer(Modifier.width(5.dp))
                        Eyebrow(name)
                    }
                    Num(v, 22.sp)
                }
            }
        }
    }
}

/** A short, personal note for the day: what the numbers mean and one concrete plan. */
@Composable
private fun CoachNote(s: UiState, d: DayScores, onClick: () -> Unit) {
    val rec = d.recovery
    val target = ScoreEngine.strainTarget(rec)
    val title = when (rec?.let { RecoveryZone.of(it) }) {
        RecoveryZone.GREEN -> "You're primed today"
        RecoveryZone.YELLOW -> "A steady day"
        RecoveryZone.RED -> "Take it easy today"
        null -> "Waiting for tonight"
    }
    val sleepText = d.raw.sleep?.let { "a ${it.asleep.hoursMinutes()} night" }
    val hrvText = Insights.hrvChange(d)?.let { c -> if (c >= 0) "HRV ${(c * 100).roundToInt()}% above normal" else "HRV ${(-c * 100).roundToInt()}% below normal" }
    val bedtime = if (s.isToday) ScoreEngine.recommendedBedtime(s.days, ScoreEngine.tonightNeed(s.days, s.profile).total * 60)?.shortTime() else null
    val body = if (rec == null) Insights.headline(d).second else buildString {
        append("Recovery is ${rec.roundToInt()}%")
        listOfNotNull(sleepText, hrvText).takeIf { it.isNotEmpty() }?.let { append(" after ${it.joinToString(" and ")}") }
        append(". ")
        append(
            when (RecoveryZone.of(rec)) {
                RecoveryZone.GREEN -> "A hard session fits — aim for strain ${target.start.oneDecimal()}–${target.endInclusive.oneDecimal()}."
                RecoveryZone.YELLOW -> "Train moderately, around ${target.start.oneDecimal()}–${target.endInclusive.oneDecimal()} strain."
                RecoveryZone.RED -> "A walk or easy mobility fits; keep strain under ${target.endInclusive.oneDecimal()}."
            }
        )
        bedtime?.let { append(" Bed by $it gets you a full night.") }
    }
    val color = P.recovery(rec)
    GlassCard(tint = color, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(22.dp).clip(CircleShape).background(Brush.radialGradient(listOf(Color.White, color, color.copy(alpha = 0.4f)))))
            Spacer(Modifier.width(10.dp))
            Text(title, color = P.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (d.isCalibrating) Chip("Calibrating", P.neutralBlue)
        }
        Spacer(Modifier.height(8.dp))
        Secondary(body, color = P.text.copy(alpha = 0.82f), size = 15.sp)
        d.raw.sleep?.end?.let { Text(it.shortTime(), color = P.tertiary, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
    }
}

@Composable
private fun Monitors(d: DayScores, onOpen: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val metrics = HealthMonitor.metrics(d)
        val ok = metrics.count { it.inRange }
        val allOk = metrics.isNotEmpty() && ok == metrics.size
        GlassCard(Modifier.weight(1f), onClick = { onOpen("health") }) {
            Eyebrow("Health Monitor")
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (allOk) Icons.Default.CheckCircle else Icons.Default.Error, null, tint = if (allOk) P.green else P.yellow, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(8.dp))
                Column {
                    Num("$ok/${metrics.size}", 22.sp)
                    Text(if (allOk) "WITHIN RANGE" else "OUT OF RANGE", color = if (allOk) P.green else P.yellow, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                }
            }
        }
        val stress = d.latestStress
        GlassCard(Modifier.weight(1f), onClick = { onOpen("stress") }) {
            Eyebrow("Stress Monitor")
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(26.dp).clip(CircleShape).background((stress?.let { P.stress(it) } ?: P.tertiary).copy(alpha = 0.25f)), Alignment.Center) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(stress?.let { P.stress(it) } ?: P.tertiary))
                }
                Spacer(Modifier.width(8.dp))
                Column {
                    Num(stress?.oneDecimal() ?: "–", 22.sp)
                    Text(stress?.let { StressLevel.of(it).title.uppercase() } ?: "NO DATA", color = stress?.let { P.stress(it) } ?: P.secondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                }
            }
        }
    }
}

@Composable
private fun StrainCoach(d: DayScores, onClick: () -> Unit) {
    val target = ScoreEngine.strainTarget(d.recovery)
    GlassCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Eyebrow("Strain Coach")
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Num(d.strain.oneDecimal(), 30.sp, P.strain)
                    Text("  / target ${target.start.oneDecimal()}–${target.endInclusive.oneDecimal()}", color = P.secondary, fontSize = 13.sp, modifier = Modifier.padding(bottom = 4.dp))
                }
            }
            val status = when {
                d.strain < target.start -> "BUILD" to P.neutralBlue
                d.strain <= target.endInclusive -> "ON TARGET" to P.green
                else -> "OVERREACHING" to P.hurts
            }
            Chip(status.first, status.second)
        }
        Spacer(Modifier.height(10.dp))
        TargetGauge(d.strain, 21.0, target, P.strain)
        Row(Modifier.fillMaxWidth()) {
            listOf("0", "LIGHT", "MODERATE", "HIGH", "21").forEach {
                Text(it, color = P.tertiary, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp, modifier = Modifier.weight(1f),
                    textAlign = when (it) { "0" -> TextAlign.Start; "21" -> TextAlign.End; else -> TextAlign.Center })
            }
        }
    }
}

@Composable
private fun Activities(d: DayScores, onOpen: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        d.raw.sleep?.let { sl ->
            ActivityRow(Icons.Default.Bedtime, P.sleep, d.sleepPerformance?.let { "${it.roundToInt()}%" } ?: sl.asleep.hoursMinutes(), "Sleep",
                "${sl.start.shortTime()} – ${sl.end.shortTime()} · ${sl.asleep.hoursMinutes()}") { onOpen("sleep") }
        }
        d.raw.workouts.forEach { w ->
            ActivityRow(if (w.isStrength) Icons.Default.FitnessCenter else Icons.AutoMirrored.Filled.DirectionsRun, P.strain, (d.workoutStrain[w.id] ?: 0.0).oneDecimal(), w.name,
                "${w.start.shortTime()} – ${w.end.shortTime()} · ${(w.duration / 60).toInt()} min") { onOpen("strain") }
        }
        if (d.raw.steps > 0) {
            ActivityRow(Icons.AutoMirrored.Filled.DirectionsWalk, Color(0xFF3E4D57), "%,d".format(d.raw.steps.roundToInt()), "Steps",
                if (d.raw.activeEnergy > 0) "${d.raw.activeEnergy.roundToInt()} active kcal" else "") { onOpen("trend/steps") }
        }
        if (d.raw.sleep == null && d.raw.workouts.isEmpty() && d.raw.steps <= 0) GlassCard { Secondary("No activities recorded.") }
    }
}

/** A bold coloured score block on the left, name and time on the right. */
@Composable
fun ActivityRow(icon: ImageVector, tint: Color, badge: String, title: String, detail: String, onClick: () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(P.glass).border(1.dp, P.glassBorder, RoundedCornerShape(20.dp)).clickable(onClick = onClick).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier.width(78.dp).clip(RoundedCornerShape(14.dp)).background(Brush.verticalGradient(listOf(tint, tint.copy(alpha = 0.7f)))).padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val ink = if (tint.luminance() > 0.35f) P.screen else P.text
            Icon(icon, null, tint = ink.copy(alpha = 0.85f), modifier = Modifier.size(16.dp))
            Num(badge, 18.sp, ink)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title.uppercase(), color = P.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            if (detail.isNotEmpty()) Secondary(detail, size = 12.sp)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = P.tertiary)
    }
}

@Composable
private fun Tonight(s: UiState, d: DayScores, onClick: () -> Unit) {
    val parts = ScoreEngine.tonightNeed(s.days, s.profile)
    val need = parts.total * 60
    val bedtime = ScoreEngine.recommendedBedtime(s.days, need)
    GlassCard(onClick = onClick) {
        Eyebrow("Sleep Planner · Tonight")
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Num(bedtime?.shortTime() ?: "–", 30.sp)
                Eyebrow("Bedtime for 100%")
            }
            Column(horizontalAlignment = Alignment.End) {
                Num(need.hoursMinutes(), 30.sp, P.sleep)
                Eyebrow("Sleep needed", P.sleep)
            }
        }
        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = P.divider)
        Spacer(Modifier.height(8.dp))
        Row {
            listOf("Baseline" to parts.baseline, "Strain" to parts.strain, "Debt" to parts.debt).forEach { (n, m) ->
                Column(Modifier.weight(1f)) {
                    Text((if (n == "Baseline") "" else "+") + (m * 60).hoursMinutes(), color = P.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text(n.uppercase(), color = P.secondary, fontSize = 10.sp, letterSpacing = 1.sp)
                }
            }
        }
    }
}

@Composable
private fun KeyStatistics(s: UiState, onOpen: (String) -> Unit) {
    val tiles = Metric.dashboard.map { it to it.compare(s) }.filter { it.second.value != null }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        tiles.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (m, c) ->
                    StatTile(m.title, m.format(c.value!!), m.unit, c.change, c.changeText, m.higherIsBetter, m.color(c.value), Modifier.weight(1f)) { onOpen("trend/${m.key}") }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun BodyAgeTeaser(age: BodyAgeResult, onClick: () -> Unit) {
    GlassCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Eyebrow("Healthspan · Body Age")
                Spacer(Modifier.height(4.dp))
                Num(age.bodyAge.oneDecimal(), 30.sp)
                Text(
                    if (age.difference <= 0) "${abs(age.difference).oneDecimal()} YEARS YOUNGER" else "${age.difference.oneDecimal()} YEARS OLDER",
                    color = if (age.difference <= 0) P.green else P.hurts, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                )
            }
            Text("${age.chronological.toInt()}", color = P.secondary, fontSize = 13.sp)
            Text(" actual", color = P.tertiary, fontSize = 12.sp)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = P.secondary)
        }
    }
}

/** Horizontal drag on this element changes the selected day instead of the tab. */
private fun Modifier.daySwipe(s: UiState, onStep: (Int) -> Unit): Modifier = pointerInput(s.selectedIndex, s.days.size) {
    var total = 0f
    detectHorizontalDragGestures(
        onDragStart = { total = 0f },
        onDragEnd = {
            val threshold = 60.dp.toPx()
            if (total > threshold && s.selectedIndex > 0) onStep(-1)
            else if (total < -threshold && !s.isToday) onStep(1)
        },
    ) { change, dx -> change.consume(); total += dx }
}
