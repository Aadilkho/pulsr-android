package app.pulsr.android.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowDropUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pulsr.android.R
import app.pulsr.android.model.RecoveryZone
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Typeface: Inter (OFL, see third_party/Inter-OFL.txt), variable weight.
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun inter(w: FontWeight) = Font(R.font.inter_variable, w, variationSettings = androidx.compose.ui.text.font.FontVariation.Settings(androidx.compose.ui.text.font.FontVariation.weight(w.weight)))
val AppFont = FontFamily(inter(FontWeight.Normal), inter(FontWeight.Medium), inter(FontWeight.SemiBold), inter(FontWeight.Bold))
val Barlow = AppFont
val BarlowCondensed = AppFont

/** Palette: dark slate, with green/yellow/red recovery, blue strain and a muted sleep blue. */
object P {
    /** Light ("white") theme. Every colour below is a getter, so flipping this recomposes the app. */
    var isLight by mutableStateOf(false)
    private fun c(dark: Long, light: Long) = Color(if (isLight) light else dark)

    val screen get() = c(0xFF060918, 0xFFF3F5FB)
    val bgTop get() = c(0xFF151B3D, 0xFFE3E8F8)
    val bgMid get() = c(0xFF0B0F27, 0xFFEEF1FA)
    val card get() = c(0xFF121733, 0xFFFFFFFF)
    val cardHi get() = c(0xFF1A2046, 0xFFF0F2FA)
    val navBar get() = c(0xFF0A0E24, 0xFFFFFFFF)
    /** Foreground for hairlines, grid lines, markers and glass highlights: white on dark, deep navy on light. */
    val ink get() = c(0xFFFFFFFF, 0xFF141A3A)
    val divider get() = ink.copy(alpha = 0.07f)

    // Accents are deepened on light so they keep contrast against white.
    val green get() = c(0xFF3EE58C, 0xFF14B866)
    val yellow get() = c(0xFFFFD43B, 0xFFE0A100)
    val red get() = c(0xFFFF4D6A, 0xFFE8304F)
    val strain get() = c(0xFF4DA3FF, 0xFF1F7AE0)
    val strain2 get() = c(0xFF2B6FE0, 0xFF1858B8)
    val sleep get() = c(0xFF8F9BFF, 0xFF5B66E0)
    val sleep2 get() = c(0xFF6672E8, 0xFF7C86F0)
    val accent get() = c(0xFF7CE7C9, 0xFF14A88A)
    val neutralBlue get() = c(0xFF7FB2FF, 0xFF3D7FE0)
    val orange get() = c(0xFFFFA24D, 0xFFF07F1A)

    val stressLow get() = c(0xFF7FB2FF, 0xFF3D7FE0)
    val stressMid get() = c(0xFFFFB547, 0xFFE89512)
    val stressHigh get() = c(0xFFFF6B4D, 0xFFE8502E)
    val helps get() = green
    val hurts get() = c(0xFFFF8F5A, 0xFFE8682E)
    val track get() = ink.copy(alpha = 0.07f)

    val awake get() = c(0xFFF1E6D0, 0xFFE0B860)
    val rem get() = c(0xFFB7A8FF, 0xFF9B87FF)
    val light get() = c(0xFF7F8CFF, 0xFF6F7CF5)
    val deep get() = c(0xFF4B47C9, 0xFF3A36B0)
    val journal get() = c(0xFFB08CFF, 0xFF8A5CF0)

    val text get() = c(0xFFF5F6FF, 0xFF111633)
    val secondary get() = c(0xFF9AA0C3, 0xFF5A6185)
    val tertiary get() = c(0xFF5F6690, 0xFF9399B8)
    val axis get() = c(0xFF8C9AA3, 0xFF7A8099)
    val glass get() = if (isLight) Color.White.copy(alpha = 0.8f) else Color.White.copy(alpha = 0.055f)
    val glassBorder get() = ink.copy(alpha = if (isLight) 0.08f else 0.09f)

    /** Heart-rate-reserve zones 0–5. */
    val zones get() = listOf(c(0xFF3B4170, 0xFFC5CAE0), neutralBlue, strain, green, orange, red)

    fun recovery(v: Double?): Color = when (v?.let { RecoveryZone.of(it) }) {
        RecoveryZone.GREEN -> green
        RecoveryZone.YELLOW -> yellow
        RecoveryZone.RED -> red
        null -> neutralBlue
    }

    fun stress(level: Double) = if (level < 1) stressLow else if (level < 2) stressMid else stressHigh
}

/** 0 = follow the phone, 1 = dark, 2 = light. */
enum class ThemeMode(val title: String) { SYSTEM("System"), DARK("Dark"), LIGHT("Light") }

@Composable
fun PulsrTheme(mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val system = androidx.compose.foundation.isSystemInDarkTheme()
    P.isLight = when (mode) { ThemeMode.SYSTEM -> !system; ThemeMode.DARK -> false; ThemeMode.LIGHT -> true }
    val base = Typography()
    fun TextStyle.b() = copy(fontFamily = Barlow)
    MaterialTheme(
        colorScheme = if (P.isLight) lightColorScheme(
            primary = P.accent, background = P.screen, surface = P.screen,
            onBackground = P.text, onSurface = P.text, secondary = P.strain, surfaceVariant = P.cardHi,
        ) else darkColorScheme(
            primary = P.accent, background = P.screen, surface = P.screen,
            onBackground = P.text, onSurface = P.text, secondary = P.strain, surfaceVariant = P.card,
        ),
        typography = Typography(
            displayLarge = base.displayLarge.b(), displayMedium = base.displayMedium.b(), displaySmall = base.displaySmall.b(),
            headlineLarge = base.headlineLarge.b(), headlineMedium = base.headlineMedium.b(), headlineSmall = base.headlineSmall.b(),
            titleLarge = base.titleLarge.b(), titleMedium = base.titleMedium.b(), titleSmall = base.titleSmall.b(),
            bodyLarge = base.bodyLarge.b(), bodyMedium = base.bodyMedium.b(), bodySmall = base.bodySmall.b(),
            labelLarge = base.labelLarge.b(), labelMedium = base.labelMedium.b(), labelSmall = base.labelSmall.b(),
        ),
    ) {
        CompositionLocalProvider(LocalTextStyle provides TextStyle(fontFamily = Barlow), content = content)
    }
}

/** Screen background: deep indigo night sky with a faint starfield and a soft glow in [accent]. */
@Composable
fun AuroraBackground(accent: Color, secondary: Color = P.sleep2, weather: app.pulsr.android.data.Weather? = null, content: @Composable BoxScope.() -> Unit) {
    val stars = remember {
        val r = java.util.Random(7)
        List(90) { Triple(r.nextFloat(), r.nextFloat(), 0.4f + r.nextFloat() * 1.2f) }
    }
    Box(Modifier.fillMaxSize().background(P.screen)) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.verticalGradient(0f to P.bgTop, 0.5f to P.bgMid, 1f to P.screen))
            if (!P.isLight && starsVisible(weather)) for ((x, y, r) in stars) drawCircle(Color.White.copy(alpha = 0.10f + 0.25f * (r - 0.4f) / 1.2f), r.dp.toPx() * 0.8f, Offset(x * size.width, y * size.height * 0.7f))
            drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.16f), Color.Transparent), Offset(size.width * 0.5f, size.height * 0.12f), size.width * 0.75f), size.width * 0.75f, Offset(size.width * 0.5f, size.height * 0.12f))
            drawCircle(Brush.radialGradient(listOf(secondary.copy(alpha = 0.10f), Color.Transparent), Offset(size.width * 0.9f, size.height * 0.55f), size.width * 0.6f), size.width * 0.6f, Offset(size.width * 0.9f, size.height * 0.55f))
        }
        weather?.let { WeatherLayer(it) }
        content()
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    tint: Color? = null,
    padding: Dp = 16.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                if (P.isLight) Brush.verticalGradient(listOf(tint?.copy(alpha = 0.10f)?.compositeOver(Color.White) ?: Color.White.copy(alpha = 0.92f), Color.White.copy(alpha = 0.72f)))
                else Brush.verticalGradient(listOf((tint ?: Color.White).copy(alpha = if (tint != null) 0.13f else 0.075f), Color.White.copy(alpha = 0.035f)))
            )
            .border(1.dp, Brush.verticalGradient(
                if (P.isLight) listOf(P.ink.copy(alpha = 0.06f), P.ink.copy(alpha = 0.10f))
                else listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.04f))
            ), shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding),
        content = content,
    )
}

/** Small caps label. */
@Composable
fun Eyebrow(text: String, color: Color = P.secondary, modifier: Modifier = Modifier) {
    Text(text.uppercase(), color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.3.sp, modifier = modifier)
}

/** Section header with optional trailing action, like "KEY STATISTICS ›". */
@Composable
fun SectionHeader(title: String, trailing: String? = null, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title.uppercase(), color = P.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, modifier = Modifier.weight(1f))
        if (trailing != null) Text(trailing.uppercase(), color = P.secondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
        if (onClick != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = P.secondary, modifier = Modifier.size(18.dp))
    }
}

/** Condensed bold numerals. */
@Composable
fun Num(text: String, size: TextUnit = 32.sp, color: Color = P.text, modifier: Modifier = Modifier, weight: FontWeight = FontWeight.Bold) {
    Text(text, color = color, fontFamily = AppFont, fontWeight = if (weight == FontWeight.Bold) FontWeight.SemiBold else weight, fontSize = size, letterSpacing = (-0.03 * size.value).sp, modifier = modifier, lineHeight = size)
}

@Composable
fun BigNumber(text: String, unit: String? = null, size: TextUnit = 40.sp, color: Color = P.text) {
    Row(verticalAlignment = Alignment.Bottom) {
        Num(text, size, color)
        if (unit != null) Text(unit, color = P.secondary, fontSize = size * 0.38f, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 4.dp, start = 3.dp))
    }
}

@Composable
fun Secondary(text: String, modifier: Modifier = Modifier, size: TextUnit = 14.sp, color: Color = P.secondary) {
    Text(text, color = color, fontSize = size, lineHeight = size * 1.35f, modifier = modifier)
}

/** A thick progress ring with a rounded cap. */
@Composable
fun ScoreRing(progress: Double, color: Color, modifier: Modifier = Modifier, stroke: Dp = 10.dp, marker: Double? = null, content: @Composable BoxScope.() -> Unit = {}) {
    val shown by animateFloatAsState(progress.toFloat().coerceIn(0f, 1f), tween(900, easing = FastOutSlowInEasing), label = "ring")
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(stroke / 2)) {
            val w = stroke.toPx()
            drawArc(P.track, 0f, 360f, false, style = Stroke(w))
            if (shown > 0.001f) {
                rotate(-90f) {
                    drawArc(color.copy(alpha = 0.18f), 0f, 360f * shown, false, style = Stroke(w * 2.2f, cap = StrokeCap.Round))
                    drawArc(
                        Brush.sweepGradient(0f to color.copy(alpha = 0.55f), shown to color, 1f to color, center = center),
                        0f, 360f * shown, false, style = Stroke(w, cap = StrokeCap.Round),
                    )
                }
            }
            if (marker != null) {
                val a = (marker * 2 * PI - PI / 2).toFloat()
                val r = size.minDimension / 2
                drawLine(Color.White, Offset(center.x + (r - w) * cos(a), center.y + (r - w) * sin(a)), Offset(center.x + (r + w) * cos(a), center.y + (r + w) * sin(a)), 2.5.dp.toPx(), StrokeCap.Round)
            }
        }
        content()
    }
}

/** Home-screen dial: ring, big number inside, caps label under. */
@Composable
fun Dial(progress: Double, color: Color, value: String, unit: String?, label: String, modifier: Modifier = Modifier, size: Dp = 104.dp, onClick: () -> Unit = {}) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ScoreRing(progress, color, Modifier.size(size), stroke = 8.dp) {
            Row(verticalAlignment = Alignment.Bottom) {
                Num(value, (size.value * 0.3).sp)
                if (unit != null) Text(unit, color = P.text, fontSize = (size.value * 0.13).sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 3.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Eyebrow(label, P.text)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = P.secondary, modifier = Modifier.size(14.dp))
        }
    }
}

/** "▲ 4% vs 30d" comparison. [higherIsBetter] null = neutral colouring. */
@Composable
fun Delta(change: Double?, text: String, higherIsBetter: Boolean?, modifier: Modifier = Modifier) {
    if (change == null) { Text("—", color = P.tertiary, fontSize = 12.sp, modifier = modifier); return }
    val up = change >= 0
    val color = when {
        higherIsBetter == null || kotlin.math.abs(change) < 1e-9 -> P.secondary
        up == higherIsBetter -> P.green
        else -> P.hurts
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(if (up) Icons.Default.ArrowDropUp else Icons.Default.ArrowDropDown, null, tint = color, modifier = Modifier.size(18.dp))
        Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Key-statistics tile: label, value with unit, comparison against the 30-day average. */
@Composable
fun StatTile(label: String, value: String, unit: String?, change: Double?, changeText: String, higherIsBetter: Boolean?, color: Color, modifier: Modifier = Modifier, onClick: () -> Unit = {}) {
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).background(Brush.verticalGradient(if (P.isLight) listOf(Color.White, Color.White.copy(alpha = 0.8f)) else listOf(Color.White.copy(alpha = 0.075f), Color.White.copy(alpha = 0.035f))))
            .border(1.dp, P.ink.copy(alpha = 0.08f), RoundedCornerShape(20.dp)).clickable(onClick = onClick).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(6.dp))
            Eyebrow(label, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        BigNumber(value, unit, 28.sp)
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Delta(change, changeText, higherIsBetter)
            Spacer(Modifier.width(4.dp))
            Text("vs 30d", color = P.tertiary, fontSize = 11.sp)
        }
    }
}

/** A row in a deep-dive statistics list: name, value, and a 30-day comparison. */
@Composable
fun StatRow(name: String, value: String, compare: String? = null, good: Boolean? = null, dot: Color? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (dot != null) { Box(Modifier.size(8.dp).clip(CircleShape).background(dot)); Spacer(Modifier.width(10.dp)) }
        Text(name, color = P.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            Num(value, 20.sp)
            if (compare != null) Text(compare, color = when (good) { true -> P.green; false -> P.hurts; null -> P.secondary }, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
    HorizontalDivider(color = P.divider)
}

/** Linear 0..max gauge with a highlighted target band and a value marker (Strain Coach). */
@Composable
fun TargetGauge(value: Double, max: Double, target: ClosedFloatingPointRange<Double>, color: Color, modifier: Modifier = Modifier) {
    val shown by animateFloatAsState((value / max).toFloat().coerceIn(0f, 1f), tween(900), label = "gauge")
    Canvas(modifier.fillMaxWidth().height(22.dp)) {
        val y = size.height / 2
        val h = 8.dp.toPx()
        drawRoundRect(P.track, Offset(0f, y - h / 2), androidx.compose.ui.geometry.Size(size.width, h), androidx.compose.ui.geometry.CornerRadius(h / 2))
        val x0 = (target.start / max).toFloat() * size.width
        val x1 = (target.endInclusive / max).toFloat() * size.width
        drawRoundRect(color.copy(alpha = 0.30f), Offset(x0, y - h / 2), androidx.compose.ui.geometry.Size(x1 - x0, h), androidx.compose.ui.geometry.CornerRadius(h / 2))
        drawRoundRect(color, Offset(0f, y - h / 2), androidx.compose.ui.geometry.Size(shown * size.width, h), androidx.compose.ui.geometry.CornerRadius(h / 2))
        drawCircle(P.ink, 7.dp.toPx(), Offset(shown * size.width, y))
        drawCircle(color, 4.dp.toPx(), Offset(shown * size.width, y))
    }
}

/** Centred two-sided bar for a signed contribution (recovery "why" view). */
@Composable
fun ContributionBar(name: String, detail: String, value: Double, scale: Double = 1.0) {
    val frac = (value / scale).coerceIn(-1.0, 1.0).toFloat()
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, color = P.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(detail, color = P.secondary, fontSize = 12.sp)
        }
        Spacer(Modifier.height(6.dp))
        Canvas(Modifier.fillMaxWidth().height(8.dp)) {
            val mid = size.width / 2
            drawRoundRect(P.track, cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
            val w = kotlin.math.abs(frac) * mid
            val x = if (frac >= 0) mid else mid - w
            drawRoundRect(if (frac >= 0) P.green else P.hurts, Offset(x, 0f), androidx.compose.ui.geometry.Size(w, size.height), androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
            drawLine(P.ink.copy(alpha = 0.5f), Offset(mid, -2f), Offset(mid, size.height + 2f), 1.dp.toPx())
        }
    }
}

/** Kept for onboarding: a soft glowing orb in the recovery colour. */
@Composable
fun RecoveryOrb(color: Color, modifier: Modifier = Modifier, bpm: Double = 60.0) {
    val t = rememberInfiniteTransition(label = "orb")
    val beat by t.animateFloat(0f, 1f, infiniteRepeatable(tween((60000 / bpm).toInt().coerceIn(600, 1500), easing = LinearEasing)), label = "beat")
    Canvas(modifier) {
        val pulse = (kotlin.math.exp(-((beat - 0.08f) * 18f).let { it * it }) + 0.6f * kotlin.math.exp(-((beat - 0.28f) * 18f).let { it * it })).toFloat()
        val r = size.minDimension / 2 * (0.62f + 0.03f * pulse)
        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.30f + 0.15f * pulse), Color.Transparent), center, size.minDimension / 2), size.minDimension / 2)
        drawCircle(color, r, style = Stroke(10.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
fun Chip(text: String, color: Color) {
    Text(
        text.uppercase(), color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
        modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(color.copy(alpha = 0.16f)).padding(horizontal = 7.dp, vertical = 3.dp),
    )
}

/** Selectable pill row (1W / 1M / 6M, metric pickers). */
@Composable
fun Pills(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.clip(RoundedCornerShape(14.dp)).background(P.glass).padding(3.dp)) {
        options.forEachIndexed { i, o ->
            Text(
                o, color = if (i == selected) P.screen else P.secondary, fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(11.dp)).background(if (i == selected) P.text else Color.Transparent)
                    .clickable { onSelect(i) }.padding(vertical = 7.dp),
            )
        }
    }
}

/** Three concentric gradient rings (outer → inner): recovery, strain, sleep — the "stack" view. */
@Composable
fun NestedRings(recovery: Double?, strain: Double, sleep: Double?, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit = {}) {
    val r by animateFloatAsState(((recovery ?: 0.0) / 100).toFloat(), tween(1000, easing = FastOutSlowInEasing), label = "r")
    val s by animateFloatAsState((strain / 21).toFloat().coerceIn(0f, 1f), tween(1100, easing = FastOutSlowInEasing), label = "s")
    val l by animateFloatAsState(((sleep ?: 0.0) / 100).toFloat(), tween(1200, easing = FastOutSlowInEasing), label = "l")
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.minDimension * 0.075f
            val gap = w * 1.35f
            listOf(Triple(r, P.recovery(recovery), Color(0xFF3EE5C0)), Triple(s, P.orange, Color(0xFFFFD06B)), Triple(l, P.sleep, Color(0xFF6E86FF))).forEachIndexed { i, (v, c, c2) ->
                val inset = w / 2 + i * gap
                val tl = Offset(inset, inset)
                val sz = androidx.compose.ui.geometry.Size(size.width - 2 * inset, size.height - 2 * inset)
                drawArc(c.copy(alpha = 0.10f), 0f, 360f, false, tl, sz, style = Stroke(w))
                if (v > 0.001f) rotate(-90f) {
                    drawArc(c.copy(alpha = 0.20f), 0f, 360f * v, false, tl, sz, style = Stroke(w * 1.9f, cap = StrokeCap.Round))
                    drawArc(Brush.sweepGradient(0f to c2, v to c, 1f to c, center = center), 0f, 360f * v, false, tl, sz, style = Stroke(w, cap = StrokeCap.Round))
                }
            }
        }
        content()
    }
}
