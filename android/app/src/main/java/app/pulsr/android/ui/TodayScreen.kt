package app.pulsr.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pulsr.android.data.UiState
import app.pulsr.android.engine.*
import app.pulsr.android.model.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

val dayLabelFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(
    s: UiState,
    onStep: (Int) -> Unit,
    onRefresh: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val d = s.selected
    AuroraBackground(accent = P.recovery(d?.recovery)) {
        PullToRefreshBox(isRefreshing = s.isLoading, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 16.dp).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Header(s, onStep, onOpen)
                when {
                    d != null -> {
                        Rings(d, onOpen)
                        InsightCard(d)
                        Monitors(d, onOpen)
                        Eyebrow("My Day")
                        Activities(d, onOpen)
                        if (s.isToday) Tonight(s, d)
                        GlassCard {
                            Eyebrow("Strain & Recovery · 7 days")
                            Spacer(Modifier.height(12.dp))
                            StrainRecoveryChart(s.window(7), Modifier.fillMaxWidth().height(170.dp))
                        }
                        s.bodyAge?.let { BodyAgeTeaser(it) { onOpen("bodyAge") } }
                    }
                    s.isLoading -> Box(Modifier.fillMaxWidth().padding(top = 120.dp), Alignment.Center) { CircularProgressIndicator(color = P.green) }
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
private fun Header(s: UiState, onStep: (Int) -> Unit, onOpen: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        CircleButton(onClick = { onOpen("settings") }) { Text(s.profile.initials, color = P.text, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.weight(1f))
        CircleButton(enabled = s.selectedIndex > 0, onClick = { onStep(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null, tint = P.text) }
        Text(
            if (s.isToday || s.days.isEmpty()) "TODAY" else s.selected!!.date.format(dayLabelFmt).uppercase(),
            color = P.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp, textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 6.dp).clip(RoundedCornerShape(50)).background(P.glass).padding(horizontal = 16.dp, vertical = 10.dp).widthIn(min = 96.dp),
        )
        CircleButton(enabled = !s.isToday, onClick = { onStep(1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = P.text) }
        Spacer(Modifier.weight(1f))
        CircleButton(onClick = { onOpen("data") }) { Icon(Icons.Default.MonitorHeart, "Data sources", tint = P.text) }
    }
}

@Composable
fun CircleButton(enabled: Boolean = true, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(42.dp).clip(CircleShape).background(P.glass).clickable(enabled = enabled, onClick = onClick)
            .then(if (enabled) Modifier else Modifier.background(Color.Black.copy(alpha = 0.3f))),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun Rings(d: DayScores, onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().clickable { onOpen("recovery") }, horizontalAlignment = Alignment.CenterHorizontally) {
        RecoveryOrb(P.recovery(d.recovery), Modifier.size(212.dp).padding(top = 12.dp), bpm = d.raw.restingHR ?: 60.0)
        Spacer(Modifier.height(16.dp))
        BigNumber(d.recovery?.let { "${it.toInt()}" } ?: "–", if (d.recovery == null) null else "%", 76.sp)
        Eyebrow(if (d.recovery == null) "Recovery · waiting for sleep" else "Recovery · ${Insights.headline(d).first}")
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        MetricCapsule((d.sleepPerformance ?: 0.0) / 100, P.sleep, d.sleepPerformance?.let { "${it.toInt()}%" } ?: "–", "Sleep", Modifier.weight(1f)) { onOpen("sleep") }
        MetricCapsule(d.strain / 21, P.strain, d.strain.oneDecimal(), "Strain", Modifier.weight(1f)) { onOpen("strain") }
    }
}

@Composable
private fun MetricCapsule(progress: Double, color: Color, value: String, title: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.clip(RoundedCornerShape(24.dp)).background(P.glass).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ScoreRing(progress, color, Modifier.size(36.dp), stroke = 4.dp)
        Spacer(Modifier.width(10.dp))
        Column {
            Text(value, color = P.text, fontSize = 19.sp, fontWeight = FontWeight.Medium)
            Eyebrow(title)
        }
    }
}

@Composable
private fun InsightCard(d: DayScores) {
    val (title, body) = Insights.headline(d)
    GlassCard(tint = P.recovery(d.recovery)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = P.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (d.isCalibrating) Chip("CALIBRATING", P.yellow)
        }
        Spacer(Modifier.height(8.dp))
        Secondary(body, size = 15.sp)
    }
}

@Composable
private fun Monitors(d: DayScores, onOpen: (String) -> Unit) {
    val health = HealthMonitor.metrics(d)
    val inRange = health.count { it.inRange }
    val ok = inRange == health.size
    val stress = d.latestStress
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassCard(Modifier.weight(1f), padding = 16.dp, onClick = { onOpen("health") }) {
            Eyebrow("Health Monitor")
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Badge(if (ok) "✓" else "!", if (ok) P.green else P.yellow)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(if (ok) "WITHIN RANGE" else "OUT OF RANGE", color = if (ok) P.green else P.yellow, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Secondary("$inRange/${health.size} metrics", size = 12.sp)
                }
            }
        }
        GlassCard(Modifier.weight(1f), padding = 16.dp, onClick = { onOpen("stress") }) {
            Eyebrow("Stress")
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Badge(stress?.oneDecimal() ?: "–", P.stress(stress ?: 0.0))
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(stress?.let { StressLevel.of(it).title.uppercase() } ?: "NO DATA", color = P.stress(stress ?: 0.0), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Secondary(d.stress.lastOrNull()?.time?.shortTime() ?: "—", size = 12.sp)
                }
            }
        }
    }
}

@Composable
fun Badge(text: String, color: Color) {
    Box(Modifier.size(width = 36.dp, height = 28.dp).clip(RoundedCornerShape(8.dp)).background(color.copy(alpha = 0.25f)), contentAlignment = Alignment.Center) {
        Text(text, color = P.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Activities(d: DayScores, onOpen: (String) -> Unit) {
    GlassCard {
        Eyebrow("Activities")
        Spacer(Modifier.height(10.dp))
        d.raw.sleep?.let { sl ->
            ActivityRow(Icons.Default.Bedtime, P.sleep, sl.asleep.hoursMinutes(), "Sleep", "${sl.start.shortTime()} – ${sl.end.shortTime()}") { onOpen("sleep") }
        }
        d.raw.workouts.forEach { w ->
            ActivityRow(Icons.AutoMirrored.Filled.DirectionsRun, P.strain, (d.workoutStrain[w.id] ?: 0.0).oneDecimal(), w.name, "${w.start.shortTime()} · ${(w.duration / 60).toInt()} min") { onOpen("strain") }
        }
        if (d.raw.sleep == null && d.raw.workouts.isEmpty()) Secondary("No activities recorded.")
    }
}

@Composable
fun ActivityRow(icon: ImageVector, tint: Color, badge: String, title: String, detail: String, onClick: () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.05f)).clickable(onClick = onClick).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.width(96.dp).height(40.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.35f)),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            Icon(icon, null, tint = P.text, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(badge, color = P.text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
        Spacer(Modifier.width(12.dp))
        Text(title.uppercase(), color = P.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, modifier = Modifier.weight(1f))
        Secondary(detail, size = 12.sp, modifier = Modifier.padding(end = 6.dp))
    }
}

@Composable
private fun Tonight(s: UiState, d: DayScores) {
    val need = ScoreEngine.sleepNeed(s.profile, d.strain, s.window(3))
    val bedtime = ScoreEngine.recommendedBedtime(s.days, need)
    GlassCard {
        Eyebrow("Tonight's Sleep")
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(bedtime?.shortTime() ?: "–", color = P.text, fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
                Eyebrow("Recommended bedtime")
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(need.hoursMinutes(), color = P.text, fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
                Eyebrow("Sleep needed", P.sleep)
            }
        }
    }
}

@Composable
private fun BodyAgeTeaser(age: BodyAgeResult, onClick: () -> Unit) {
    GlassCard(tint = P.green, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RecoveryOrb(P.green, Modifier.size(56.dp), bpm = 50.0)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Eyebrow("Body Age")
                BigNumber(age.bodyAge.oneDecimal(), size = 28.sp)
                Text(
                    if (age.difference <= 0) "${abs(age.difference).oneDecimal()} years younger" else "${age.difference.oneDecimal()} years older",
                    color = if (age.difference <= 0) P.green else P.hurts, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = P.secondary)
        }
    }
}
