package app.pulsr.android.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pulsr.android.data.HealthConnectSource
import app.pulsr.android.data.Reflection
import app.pulsr.android.data.Sky
import app.pulsr.android.data.UiState
import app.pulsr.android.data.Weather
import app.pulsr.android.engine.Coach
import app.pulsr.android.engine.Trends
import app.pulsr.android.engine.oneDecimal
import app.pulsr.android.engine.shortTime
import app.pulsr.android.model.DayScores
import app.pulsr.android.model.WorkoutSummary
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

// MARK: Trend alerts

fun alertColor(a: Trends.Alert): Color = when (a.good) { true -> P.green; false -> P.hurts; null -> P.neutralBlue }

/** "Worth a look": changes over the last two weeks that stand out against your usual. */
@Composable
fun TrendAlerts(alerts: List<Trends.Alert>, onOpen: (String) -> Unit) {
    if (alerts.isEmpty()) return
    SectionHeader("Worth a look", "last 2 weeks vs before")
    alerts.forEach { a ->
        val c = alertColor(a)
        GlassCard(tint = c, padding = 14.dp, onClick = { onOpen("trend/${a.spec.key}") }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(c))
                Spacer(Modifier.width(8.dp))
                Text(a.headline, color = P.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            TrendSpark(a.series, Trends.RECENT, a.prior, c, Modifier.fillMaxWidth().height(40.dp))
            Spacer(Modifier.height(8.dp))
            Secondary(a.advice, size = 13.sp, color = P.text.copy(alpha = 0.8f))
        }
    }
}

/** Mini line: the earlier weeks faint, the recent two weeks in colour, your earlier average dashed. */
@Composable
fun TrendSpark(series: List<Double?>, recent: Int, prior: Double, color: Color, modifier: Modifier = Modifier) {
    val faint = P.ink.copy(alpha = 0.25f)
    val dash = P.ink.copy(alpha = 0.35f)
    Canvas(modifier) {
        val present = series.filterNotNull()
        if (present.size < 2) return@Canvas
        val lo = minOf(present.min(), prior); val hi = maxOf(present.max(), prior)
        val span = (hi - lo).takeIf { it > 1e-9 } ?: 1.0
        fun x(i: Int) = size.width * i / (series.size - 1).coerceAtLeast(1)
        fun y(v: Double) = (size.height * (1 - (v - lo) / span) * 0.85f + size.height * 0.075f).toFloat()
        drawLine(dash, Offset(0f, y(prior)), Offset(size.width, y(prior)), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
        val split = series.size - recent
        var prev: Pair<Int, Double>? = null
        series.forEachIndexed { i, v ->
            if (v == null) return@forEachIndexed
            prev?.let { (pi, pv) ->
                drawLine(if (i > split) color else faint, Offset(x(pi), y(pv)), Offset(x(i), y(v)), (if (i > split) 2.dp else 1.2.dp).toPx(), StrokeCap.Round)
            }
            prev = i to v
        }
        prev?.let { (i, v) -> drawCircle(color, 3.5.dp.toPx(), Offset(x(i), y(v))) }
    }
}

// MARK: Coach archive

private val archiveDate: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM")

@Composable
fun CoachArchiveScreen(s: UiState, onBack: () -> Unit) {
    var shown by remember { mutableIntStateOf(21) }
    DetailScaffold("Coach History", P.green, onBack) {
        val scored = s.days.filter { it.recovery != null }
        val summary = remember(s.days) { Coach.summary(s.days) }
        val effort = remember(s.days, s.reflections) { Coach.effortImpact(s.days, s.reflections.mapNotNull { (k, v) -> v.rpe?.let { k to it } }.toMap()) }
        GlassCard {
            Eyebrow("What works for you")
            Spacer(Modifier.height(8.dp))
            if (summary == null && effort == null) Secondary("After a few weeks of notes, this shows how your next-morning Recovery responds when you stay under, hit or go over the strain target.")
            summary?.let { g ->
                listOf(
                    Triple(Coach.Followed.UNDER, "Stayed under target", P.neutralBlue),
                    Triple(Coach.Followed.IN, "Hit the target", P.green),
                    Triple(Coach.Followed.OVER, "Went over target", P.hurts),
                ).forEach { (f, label, c) -> g[f]?.let { StatRow(label, "${it.average.roundToInt()}%", "next-morning Recovery · ${it.count} days", dot = c) } }
                Spacer(Modifier.height(6.dp))
                val best = g.maxBy { it.value.average }
                val worst = g.minBy { it.value.average }
                val diff = best.value.average - worst.value.average
                Secondary(
                    if (diff < 3) "So far it makes little difference to your next morning how hard you go."
                    else when (best.key) {
                        Coach.Followed.IN -> "Hitting the target works best for you: about ${diff.roundToInt()} points more Recovery the next morning."
                        Coach.Followed.UNDER -> "You recover best after lighter days, about ${diff.roundToInt()} points more the next morning."
                        Coach.Followed.OVER -> "Going over the target hasn't hurt your next morning. You can likely train harder than the target suggests."
                    },
                    size = 13.sp,
                )
            }
            effort?.let {
                Spacer(Modifier.height(6.dp))
                StatRow("After sessions rated 7+", "${it.hard.roundToInt()}%", "${it.hardCount} days", dot = P.orange)
                StatRow("After easier sessions", "${it.easy.roundToInt()}%", "${it.easyCount} days", dot = P.strain)
            }
        }
        val list = scored.asReversed()
        list.take(shown).forEach { d ->
            val idx = s.days.indexOf(d)
            ArchiveEntry(d, s.days.getOrNull(idx + 1), inProgress = idx == s.days.size - 1)
        }
        if (list.size > shown) {
            TextButton(onClick = { shown += 21 }, modifier = Modifier.fillMaxWidth()) { Text("SHOW OLDER", color = P.green, fontWeight = FontWeight.Bold, letterSpacing = 1.sp) }
        }
    }
}

@Composable
private fun ArchiveEntry(d: DayScores, next: DayScores?, inProgress: Boolean) {
    val note = Coach.note(d)
    val c = P.recovery(d.recovery)
    GlassCard(padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(c))
            Spacer(Modifier.width(8.dp))
            Eyebrow(d.date.format(archiveDate), modifier = Modifier.weight(1f))
            Num("${d.recovery?.roundToInt()}%", 14.sp, c)
        }
        Spacer(Modifier.height(6.dp))
        Text(note.title, color = P.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Secondary(note.body, size = 13.sp)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (inProgress) Chip("Strain ${d.strain.oneDecimal()} so far", P.strain)
            else when (Coach.followed(d)) {
                Coach.Followed.IN -> Chip("Strain ${d.strain.oneDecimal()} · on target", P.green)
                Coach.Followed.OVER -> Chip("Strain ${d.strain.oneDecimal()} · over", P.hurts)
                Coach.Followed.UNDER -> Chip("Strain ${d.strain.oneDecimal()} · under", P.neutralBlue)
                null -> {}
            }
            next?.recovery?.let { r ->
                val delta = r - (d.recovery ?: r)
                Chip("Next day ${r.roundToInt()}% ${if (delta >= 0) "▲" else "▼"}${abs(delta).roundToInt()}", P.recovery(r))
            }
        }
    }
}

// MARK: Workout reflections

/** Workout rows for the Strain page, each with its reflection and an edit button. */
@Composable
fun WorkoutsWithReflections(d: DayScores, reflections: Map<String, Reflection>, onReflect: (String, Reflection?) -> Unit) {
    var editing by remember { mutableStateOf<WorkoutSummary?>(null) }
    d.raw.workouts.forEach { w ->
        val r = reflections[w.id]
        ActivityRow(
            if (w.isStrength) Icons.Default.FitnessCenter else Icons.AutoMirrored.Filled.DirectionsRun,
            P.strain, (d.workoutStrain[w.id] ?: 0.0).oneDecimal(), w.name,
            "${w.start.shortTime()} – ${w.end.shortTime()} · ${(w.duration / 60).toInt()} min" + (w.energyKcal?.let { " · ${it.roundToInt()} kcal" } ?: ""),
        ) { editing = w }
        if (r != null) GlassCard(padding = 12.dp, onClick = { editing = w }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Eyebrow("Reflection", modifier = Modifier.weight(1f))
                r.rpe?.let { Chip("Effort $it/10", rpeColor(it)) }
            }
            if (r.note.isNotBlank()) { Spacer(Modifier.height(4.dp)); Secondary(r.note, size = 13.sp, color = P.text.copy(alpha = 0.85f)) }
        } else TextButton(onClick = { editing = w }) { Text("+ ADD REFLECTION", color = P.strain, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp) }
    }
    editing?.let { w ->
        ReflectionDialog(w, reflections[w.id], onDismiss = { editing = null }) { onReflect(w.id, it); editing = null }
    }
}

fun rpeColor(rpe: Int): Color = when { rpe <= 3 -> P.strain; rpe <= 6 -> P.green; rpe <= 8 -> P.orange; else -> P.red }

private val rpeWords = listOf("", "Very easy", "Easy", "Light", "Moderate", "Somewhat hard", "Hard", "Very hard", "Very, very hard", "Near max", "All out")

@Composable
fun ReflectionDialog(w: WorkoutSummary, existing: Reflection?, onDismiss: () -> Unit, onSave: (Reflection?) -> Unit) {
    var rpe by remember { mutableIntStateOf(existing?.rpe ?: 0) }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = P.cardHi,
        title = { Text("How did ${w.name.lowercase()} feel?", color = P.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                Row(verticalAlignment = Alignment.Bottom) {
                    Eyebrow("Effort (RPE)", modifier = Modifier.weight(1f))
                    Text(if (rpe == 0) "Not rated" else "$rpe · ${rpeWords[rpe]}", color = if (rpe == 0) P.tertiary else rpeColor(rpe), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Slider(rpe.toFloat(), { rpe = it.roundToInt() }, valueRange = 0f..10f, steps = 9,
                    colors = SliderDefaults.colors(thumbColor = if (rpe == 0) P.tertiary else rpeColor(rpe), activeTrackColor = if (rpe == 0) P.tertiary else rpeColor(rpe)))
                OutlinedTextField(
                    note, { note = it }, label = { Text("Note: how it went, niggles, cues") }, minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = P.strain, unfocusedBorderColor = P.glassBorder, focusedLabelColor = P.strain, focusedTextColor = P.text, unfocusedTextColor = P.text),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(Reflection(rpe.takeIf { it > 0 }, note)) }) { Text("SAVE", color = P.strain, fontWeight = FontWeight.Bold) } },
        dismissButton = {
            Row {
                if (existing != null) TextButton(onClick = { onSave(null) }) { Text("DELETE", color = P.hurts) }
                TextButton(onClick = onDismiss) { Text("CANCEL", color = P.secondary) }
            }
        },
    )
}

// MARK: Data sources

private val knownApps = mapOf(
    "com.huami.watch.hmwatchmanager" to "Zepp",
    "com.xiaomi.hm.health" to "Zepp Life",
    "com.sec.android.app.shealth" to "Samsung Health",
    "com.google.android.apps.fitness" to "Google Fit",
    "com.google.android.apps.healthdata" to "Health Connect",
    "com.android.healthconnect.controller" to "Health Connect",
    "com.fitbit.FitbitMobile" to "Fitbit",
    "com.garmin.android.apps.connectmobile" to "Garmin Connect",
    "com.ouraring.oura" to "Oura",
    "com.whoop.android" to "WHOOP",
    "com.strava" to "Strava",
)

/** Known name, else the installed app's label, else the package name itself. */
fun appName(pkg: String, pm: android.content.pm.PackageManager? = null): String = knownApps[pkg]
    ?: pm?.let { runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrNull() }
    ?: pkg

private val typeNames = mapOf(
    "HeartRate" to "Heart rate", "HeartRateVariabilityRmssd" to "HRV", "RestingHeartRate" to "Resting heart rate",
    "RespiratoryRate" to "Respiratory rate", "OxygenSaturation" to "Blood oxygen", "SleepSession" to "Sleep",
    "Steps" to "Steps", "ActiveCaloriesBurned" to "Active calories", "ExerciseSession" to "Workouts", "Vo2Max" to "VO₂ max",
)

private val stamp: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM HH:mm")

@Composable
fun DataScreen(s: UiState, onBack: () -> Unit, onOpenHealthConnect: () -> Unit, onReloadAll: () -> Unit, onPick: (String, String) -> Unit) {
    val pm = androidx.compose.ui.platform.LocalContext.current.packageManager
    DetailScaffold("Data Sources", P.strain, onBack) {
        Secondary("Every app that writes to Health Connect, over the last 30 days. When two apps record the same thing, choose which one Pulsr uses. Auto merges heart rate, keeps the best sleep record and removes duplicate workouts.", size = 13.sp)
        if (s.diagnostics.isEmpty()) GlassCard { Secondary("Reading…") }
        s.diagnostics.groupBy { it.type }.forEach { (type, stats) ->
            val apps = stats.filter { it.origin.isNotEmpty() }
            GlassCard(padding = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(typeNames[type] ?: type, color = P.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (apps.isEmpty()) Text("no data", color = P.hurts, fontSize = 12.sp)
                }
                apps.forEach { st ->
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(appName(st.origin, pm), color = P.secondary, fontSize = 13.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Secondary(st.latest?.atZone(ZoneId.systemDefault())?.format(stamp) ?: "", size = 11.sp, modifier = Modifier.padding(end = 10.dp))
                        Text("${st.count}", color = P.green, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (type in HealthConnectSource.choosable && apps.size > 1) {
                    Spacer(Modifier.height(10.dp))
                    val options = listOf("" to "Auto") + apps.map { it.origin to appName(it.origin, pm) }
                    val current = options.indexOfFirst { it.first == (s.sourcePrefs[type] ?: "") }.coerceAtLeast(0)
                    Pills(options.map { it.second }, current, { i -> onPick(type, options[i].first) })
                } else if (type in setOf("Steps", "ActiveCaloriesBurned") && apps.size > 1) {
                    Spacer(Modifier.height(6.dp))
                    Secondary("Health Connect removes double counting using its own app priority. Change it under Open Health Connect → Data and access.", size = 11.sp)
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
            Secondary("Manage permissions and app priority, or check that Zepp is allowed to write data.", size = 12.sp)
        }
    }
}

// MARK: Weather background

/** A short line under the Home header, e.g. "Cape Town · Rain · 14°". */
@Composable
fun WeatherLine(w: Weather?) {
    w ?: return
    Text("${w.place} · ${w.sky.title} · ${w.temperatureC.roundToInt()}°".uppercase(), color = P.secondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.2.sp, modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
}

/** Seconds since this layer appeared, ticking every frame. Only the draw phase reads it. */
@Composable
private fun frameSeconds(): State<Float> = produceState(0f) {
    val start = withInfiniteAnimationFrameMillis { it }
    while (true) withInfiniteAnimationFrameMillis { value = (it - start) / 1000f }
}

/** Animated sky drawn behind the content: sun or moon glow, drifting clouds, rain, snow or lightning. */
@Composable
fun WeatherLayer(w: Weather, modifier: Modifier = Modifier) {
    val time = frameSeconds()
    val light = P.isLight
    val drops = remember { val r = java.util.Random(11); List(140) { floatArrayOf(r.nextFloat(), r.nextFloat(), 0.6f + r.nextFloat() * 0.8f) } }
    val flakes = remember { val r = java.util.Random(5); List(90) { floatArrayOf(r.nextFloat(), r.nextFloat(), 0.5f + r.nextFloat(), r.nextFloat() * 6.28f) } }
    Canvas(modifier.fillMaxSize()) {
        val t = time.value
        val sky = w.sky
        // Sun or moon.
        if (sky == Sky.CLEAR || sky == Sky.PARTLY) {
            val c = Offset(size.width * 0.82f, size.height * 0.08f)
            if (w.isDay) {
                val pulse = 1f + 0.04f * sin(t * 0.8f)
                val sun = if (light) Color(0xFFFFC94D) else Color(0xFFFFD27A)
                val r = size.width * 0.55f * pulse
                drawCircle(Brush.radialGradient(listOf(sun.copy(alpha = if (sky == Sky.CLEAR) 0.45f else 0.28f), Color.Transparent), c, r), r, c)
                drawCircle(sun.copy(alpha = 0.55f), size.width * 0.05f, c)
            } else {
                val moon = Color(0xFFDDE6FF)
                drawCircle(Brush.radialGradient(listOf(moon.copy(alpha = 0.22f), Color.Transparent), c, size.width * 0.35f), size.width * 0.35f, c)
                drawCircle(moon.copy(alpha = 0.8f), size.width * 0.035f, c)
            }
        }
        // Clouds.
        val clouds = when (sky) { Sky.PARTLY -> 2; Sky.CLOUDY, Sky.FOG -> 4; Sky.RAIN, Sky.SNOW -> 4; Sky.STORM -> 5; else -> 0 }
        val cloudColor = when {
            sky == Sky.STORM -> if (light) Color(0xFF6B7590) else Color(0xFF9AA3C0)
            light -> Color(0xFF9BA6C2)
            else -> Color.White
        }
        val cloudAlpha = if (light) 0.22f else if (sky == Sky.STORM) 0.10f else 0.07f
        for (i in 0 until clouds) {
            val speed = 0.006f + 0.003f * i
            val x = ((i * 0.37f + t * speed) % 1.4f - 0.2f) * size.width
            val y = size.height * (0.05f + 0.07f * i)
            cloud(Offset(x, y), size.width * (0.22f + 0.05f * (i % 2)), cloudColor.copy(alpha = cloudAlpha))
        }
        // Fog bands.
        if (sky == Sky.FOG) for (i in 0 until 5) {
            val y = size.height * (0.12f + 0.12f * i) + 10f * sin(t * 0.3f + i)
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, cloudColor.copy(alpha = if (light) 0.18f else 0.06f), Color.Transparent), y - 60f, y + 60f), Offset(0f, y - 60f), Size(size.width, 120f))
        }
        // Rain.
        if (sky == Sky.RAIN || sky == Sky.STORM) {
            val rain = if (light) Color(0xFF4A5A80) else Color(0xFFBFD0FF)
            val n = if (sky == Sky.STORM) drops.size else drops.size * 2 / 3
            val len = 16.dp.toPx()
            for (k in 0 until n) {
                val (dx, dy, sp) = drops[k].let { Triple(it[0], it[1], it[2]) }
                val y = ((dy + t * 0.55f * sp) % 1f) * size.height * 0.75f
                val x = (dx * size.width + y * 0.12f) % size.width
                drawLine(rain.copy(alpha = (if (light) 0.22f else 0.16f) * (1 - y / (size.height * 0.75f))), Offset(x, y), Offset(x - len * 0.12f, y - len * sp), 1.2.dp.toPx(), StrokeCap.Round)
            }
        }
        // Snow.
        if (sky == Sky.SNOW) {
            val snow = if (light) Color(0xFF8D9AC0) else Color.White
            for (f in flakes) {
                val y = ((f[1] + t * 0.04f * f[2]) % 1f) * size.height * 0.8f
                val x = f[0] * size.width + 14.dp.toPx() * sin(t * 0.6f + f[3])
                drawCircle(snow.copy(alpha = 0.5f * (1 - y / (size.height * 0.8f))), (1.2f + f[2]) .dp.toPx(), Offset(x, y))
            }
        }
        // Lightning: a soft flash every ~7 s.
        if (sky == Sky.STORM) {
            val phase = t % 7f
            if (phase < 0.25f) drawRect(Color.White.copy(alpha = (if (light) 0.25f else 0.12f) * (1 - phase / 0.25f)))
        }
    }
}

private fun DrawScope.cloud(c: Offset, w: Float, color: Color) {
    listOf(Triple(0f, 0f, 0.5f), Triple(-0.45f, 0.12f, 0.36f), Triple(0.45f, 0.1f, 0.38f), Triple(0.15f, -0.18f, 0.4f)).forEach { (ox, oy, r) ->
        val center = Offset(c.x + ox * w, c.y + oy * w)
        drawCircle(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)), center, r * w), r * w, center)
    }
}
