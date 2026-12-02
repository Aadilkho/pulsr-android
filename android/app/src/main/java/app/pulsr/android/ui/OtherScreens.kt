package app.pulsr.android.ui

import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pulsr.android.data.BEHAVIORS
import app.pulsr.android.data.JournalStore
import app.pulsr.android.data.UiState
import app.pulsr.android.engine.oneDecimal
import app.pulsr.android.model.Sex
import app.pulsr.android.model.UserProfile
import kotlin.math.abs
import kotlin.math.exp

@Composable
private fun ScreenColumn(accent: Color, secondary: Color = P.strain2, content: @Composable ColumnScope.() -> Unit) {
    AuroraBackground(accent, secondary) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
    }
}

@Composable
private fun Title(title: String, subtitle: String? = null) {
    Column(Modifier.padding(top = 12.dp)) {
        Text(title.uppercase(), color = P.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)
        subtitle?.let { Secondary(it) }
    }
}

@Composable
private fun Segmented(options: List<Pair<String, Int>>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(50)).background(P.glass).padding(3.dp)) {
        options.forEach { (label, v) ->
            Text(
                label, color = if (v == selected) P.screen else P.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (v == selected) P.text else Color.Transparent)
                    .clickable { onSelect(v) }.padding(horizontal = 14.dp, vertical = 7.dp),
            )
        }
    }
}

// MARK: Journal

@Composable
fun JournalScreen(s: UiState, onAnswer: (String, Boolean?) -> Unit, onInsights: () -> Unit) {
    val date = s.selected?.date ?: java.time.LocalDate.now()
    val answers = s.journal[date.toString()].orEmpty()
    ScreenColumn(P.journal, P.green) {
        Title("Journal", if (s.isToday) "What did you do today?" else "Entries for ${date.format(dayLabelFmt)}")
        GlassCard(tint = P.journal, onClick = onInsights) {
            Text("Recovery Impact", color = P.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Secondary("See which habits help or hurt your recovery", size = 12.sp)
        }
        BEHAVIORS.forEach { b ->
            val answer = answers[b.id]
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(P.glass).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(b.title, color = P.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Choice("No", answer == false, P.text) { onAnswer(b.id, if (answer == false) null else false) }
                Spacer(Modifier.width(8.dp))
                Choice("Yes", answer == true, P.green) { onAnswer(b.id, if (answer == true) null else true) }
            }
        }
    }
}

@Composable
private fun Choice(title: String, selected: Boolean, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(width = 50.dp, height = 32.dp).clip(RoundedCornerShape(50)).background(if (selected) color else P.ink.copy(alpha = 0.08f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(title, color = if (selected) P.screen else P.text, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
}

@Composable
fun JournalInsightsScreen(s: UiState, onBack: () -> Unit) {
    val impacts = JournalStore.impacts(s.journal, s.days.takeLast(90))
    DetailScaffold("Journal Insights", P.journal, onBack) {
        Text("Recovery Impact Analysis", color = P.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Secondary("How each behavior changed your next-day Recovery over the past 90 days.")
        if (impacts.isEmpty()) InsightCallout("Answer the journal for a few weeks — each behavior needs at least 3 “yes” and 3 “no” days to show its impact.")
        impacts.forEach { i ->
            val color = if (abs(i.percent) < 2) P.secondary else if (i.percent >= 0) P.helps else P.hurts
            GlassCard(padding = 16.dp) {
                Row {
                    Text(i.behavior.title.uppercase(), color = P.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text("%+.0f%%".format(i.percent), color = color, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(10.dp))
                BoxWithConstraints(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(P.ink.copy(alpha = 0.06f))) {
                    val half = maxWidth / 2
                    val w = half * (abs(i.percent) / 25).toFloat().coerceIn(0.03f, 1f)
                    Box(Modifier.offset(x = if (i.percent >= 0) half else half - w).width(w).fillMaxHeight().clip(RoundedCornerShape(50)).background(color))
                }
            }
        }
    }
}

// MARK: Settings

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(s: UiState, onBack: () -> Unit, onSave: (UserProfile) -> Unit, onHistory: (Int) -> Unit, onTheme: (ThemeMode) -> Unit, onWeather: (String) -> Unit, onWeatherMode: (app.pulsr.android.data.WeatherMode) -> Unit) {
    var p by remember(s.profile) { mutableStateOf(s.profile) }
    DetailScaffold("Settings", P.green, onBack = { onSave(p); onBack() }) {
        GlassCard {
            Eyebrow("Profile")
            Field("Name", p.name) { p = p.copy(name = it) }
            Field("Age", "${p.age}", KeyboardType.Number) { v -> v.toIntOrNull()?.let { p = p.copy(age = it.coerceIn(10, 100)) } }
            Spacer(Modifier.height(8.dp))
            Eyebrow("Sex (sets the strain formula)")
            Spacer(Modifier.height(6.dp))
            Segmented(Sex.entries.map { it.title to it.ordinal }, p.sex.ordinal) { p = p.copy(sex = Sex.entries[it]) }
            Field("Max heart rate (blank = ${(208 - 0.7 * p.age).toInt()})", p.maxHeartRateOverride?.toString() ?: "", KeyboardType.Number) {
                p = p.copy(maxHeartRateOverride = it.toIntOrNull()?.takeIf { v -> v in 120..230 })
            }
        }
        GlassCard {
            Eyebrow("Sleep goal: ${p.sleepGoalHours.oneDecimal()} h")
            Slider(p.sleepGoalHours.toFloat(), { p = p.copy(sleepGoalHours = (it * 4).toInt() / 4.0) }, valueRange = 6f..10f, steps = 15,
                colors = SliderDefaults.colors(thumbColor = P.sleep, activeTrackColor = P.sleep))
        }
        GlassCard {
            Eyebrow("Appearance")
            Spacer(Modifier.height(8.dp))
            Segmented(ThemeMode.entries.map { it.title to it.ordinal }, s.themeMode.ordinal) { onTheme(ThemeMode.entries[it]) }
        }
        GlassCard {
            Eyebrow("Weather background")
            Spacer(Modifier.height(4.dp))
            Secondary("Home shows the sky outside: sun, clouds, rain or snow. Pulsr sends only rounded coordinates (about 1 km) to Open-Meteo, a free weather service. No health data leaves the phone. Without location access it shows Cape Town.", size = 12.sp)
            Spacer(Modifier.height(8.dp))
            Segmented(app.pulsr.android.data.WeatherMode.entries.map { it.title to it.ordinal }, s.weatherMode.ordinal) { onWeatherMode(app.pulsr.android.data.WeatherMode.entries[it]) }
            if (s.weatherMode == app.pulsr.android.data.WeatherMode.CITY) {
                var city by remember(s.weatherPlace) { mutableStateOf(s.weatherPlace?.name ?: "") }
                OutlinedTextField(
                    city, { city = it }, label = { Text("City") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = P.green, unfocusedBorderColor = P.glassBorder, focusedLabelColor = P.green),
                )
                TextButton(onClick = { onWeather(city) }) { Text("SAVE CITY", color = P.green, fontWeight = FontWeight.Bold) }
            }
            if (s.weatherMode != app.pulsr.android.data.WeatherMode.OFF) Secondary(
                s.weatherError ?: s.weather?.let { "${it.place}: ${it.sky.title}, ${it.temperatureC.roundToInt()}°" } ?: "Fetching…",
                size = 12.sp, color = if (s.weatherError != null) P.hurts else P.secondary, modifier = Modifier.padding(top = 8.dp),
            )
        }
        GlassCard {
            Eyebrow("History to load")
            Spacer(Modifier.height(8.dp))
            Segmented(listOf("30d" to 30, "90d" to 90, "180d" to 180, "1y" to 365), s.historyDays, onHistory)
            Spacer(Modifier.height(6.dp))
            Secondary("Older days are scored too, so trends and baselines cover your whole history. Longer ranges take longer to load.", size = 12.sp)
        }
        Button(onClick = { onSave(p); onBack() }, colors = ButtonDefaults.buttonColors(containerColor = P.green, contentColor = P.screen), modifier = Modifier.fillMaxWidth()) {
            Text("Save", fontWeight = FontWeight.Bold)
        }
        InsightCallout("Pulsr is a wellness project, not a medical device. Everything is calculated on this phone; nothing is uploaded anywhere. Android port of the open-source Pulsr (MIT).")
    }
}

@Composable
private fun Field(label: String, value: String, keyboard: KeyboardType = KeyboardType.Text, onChange: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
    OutlinedTextField(
        text, { text = it; onChange(it) }, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = P.green, unfocusedBorderColor = P.glassBorder, focusedLabelColor = P.green),
    )
}

// MARK: Onboarding

@Composable
fun OnboardingScreen(s: UiState, onConnect: () -> Unit, onInstallHc: () -> Unit, onSave: (UserProfile) -> Unit, onDone: () -> Unit) {
    var p by remember(s.profile) { mutableStateOf(s.profile) }
    ScreenColumn(P.green) {
        Spacer(Modifier.height(24.dp))
        Box(Modifier.fillMaxWidth(), Alignment.Center) { RecoveryOrb(P.green, Modifier.size(170.dp)) }
        Text("Pulsr", color = P.text, fontSize = 40.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterHorizontally))
        Secondary("Recovery, Strain and Sleep from your Helio Strap. No subscription, nothing leaves your phone.", modifier = Modifier.align(Alignment.CenterHorizontally))
        GlassCard {
            Eyebrow("About you")
            Field("Age", "${p.age}", KeyboardType.Number) { v -> v.toIntOrNull()?.let { p = p.copy(age = it.coerceIn(10, 100)) } }
            Spacer(Modifier.height(10.dp))
            Segmented(Sex.entries.map { it.title to it.ordinal }, p.sex.ordinal) { p = p.copy(sex = Sex.entries[it]) }
        }
        GlassCard {
            Eyebrow("Step 1 · Zepp → Health Connect")
            Spacer(Modifier.height(6.dp))
            Secondary("In Zepp: Profile → Add accounts → Health Connect, and allow everything (heart rate, HRV, sleep, resting HR, respiratory rate, SpO₂, steps, exercise).", size = 13.sp)
        }
        GlassCard {
            Eyebrow("Step 2 · Health Connect → Pulsr")
            Spacer(Modifier.height(6.dp))
            Secondary("Pulsr only reads. Allow “access past data” too so your full history gets scored.", size = 13.sp)
            Spacer(Modifier.height(10.dp))
            when {
                s.sdkStatus != androidx.health.connect.client.HealthConnectClient.SDK_AVAILABLE ->
                    Button(onClick = onInstallHc, modifier = Modifier.fillMaxWidth()) { Text("Install / update Health Connect") }
                s.hasPermissions -> Text("✓ Connected", color = P.green, fontWeight = FontWeight.Bold)
                else -> Button(
                    onClick = { onSave(p); onConnect() }, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = P.green, contentColor = P.screen),
                ) { Text("Connect Health Connect", fontWeight = FontWeight.Bold) }
            }
        }
        Button(
            onClick = { onSave(p); onDone() }, enabled = s.hasPermissions, modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = P.text, contentColor = P.screen),
        ) { Text("Continue", fontWeight = FontWeight.Bold) }
    }
}
