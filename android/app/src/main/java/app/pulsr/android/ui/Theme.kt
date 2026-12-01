package app.pulsr.android.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.pulsr.android.model.RecoveryZone
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Dark palette from Shared/Theme.swift (Pulsr's dark values). */
object P {
    val screen = Color(0xFF020306)
    val bgTop = Color(0xFF0B1220)
    val sleep = Color(0xFFA9A0FF)
    val sleep2 = Color(0xFFB49BFF)
    val strain = Color(0xFF2FD4FF)
    val strain2 = Color(0xFF4F7BFF)
    val stressLow = Color(0xFF5AC8FA)
    val stressMid = Color(0xFF30E0A1)
    val stressHigh = Color(0xFFFFB340)
    val green = Color(0xFF2EF2A0)
    val yellow = Color(0xFFFFD84D)
    val red = Color(0xFFFF5A6E)
    val helps = Color(0xFF2EF2A0)
    val hurts = Color(0xFFFFA845)
    val track = Color.White.copy(alpha = 0.09f)
    val awake = Color(0xFFE2B98E)
    val rem = Color(0xFFC3C0FF)
    val light = Color(0xFF8A85FF)
    val deep = Color(0xFF5B54F0)
    val journal = Color(0xFF6E7BFF)
    val text = Color(0xFFF4F6FA)
    val secondary = Color(0xFF9AA3B2)
    val glass = Color.White.copy(alpha = 0.06f)
    val glassBorder = Color.White.copy(alpha = 0.10f)

    fun recovery(v: Double?): Color = when (v?.let { RecoveryZone.of(it) }) {
        RecoveryZone.GREEN -> green
        RecoveryZone.YELLOW -> yellow
        RecoveryZone.RED -> red
        null -> Color.Gray
    }

    fun stress(level: Double) = if (level < 1) stressLow else if (level < 2) stressMid else stressHigh
}

@Composable
fun PulsrTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = P.green, background = P.screen, surface = P.screen,
            onBackground = P.text, onSurface = P.text, secondary = P.strain,
        ),
        content = content,
    )
}

@Composable
fun AuroraBackground(accent: Color, secondary: Color = P.strain2, content: @Composable BoxScope.() -> Unit) {
    val t = rememberInfiniteTransition(label = "aurora")
    val drift by t.animateFloat(0f, 1f, infiniteRepeatable(tween(14000, easing = LinearEasing), RepeatMode.Reverse), label = "drift")
    Box(Modifier.fillMaxSize().background(P.screen)) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.verticalGradient(listOf(P.bgTop, P.screen)))
            drawCircle(
                Brush.radialGradient(listOf(accent.copy(alpha = 0.28f), Color.Transparent),
                    center = Offset(size.width * (0.2f + 0.3f * drift), size.height * 0.12f), radius = size.width * 0.9f),
                radius = size.width * 0.9f, center = Offset(size.width * (0.2f + 0.3f * drift), size.height * 0.12f),
            )
            drawCircle(
                Brush.radialGradient(listOf(secondary.copy(alpha = 0.16f), Color.Transparent),
                    center = Offset(size.width * (0.9f - 0.3f * drift), size.height * 0.45f), radius = size.width * 0.8f),
                radius = size.width * 0.8f, center = Offset(size.width * (0.9f - 0.3f * drift), size.height * 0.45f),
            )
        }
        content()
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    tint: Color? = null,
    padding: Dp = 18.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(26.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                if (tint != null) Brush.linearGradient(listOf(tint.copy(alpha = 0.16f), P.glass))
                else SolidColor(P.glass)
            )
            .border(1.dp, P.glassBorder, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding),
        content = content,
    )
}

@Composable
fun Eyebrow(text: String, color: Color = P.secondary) {
    Text(text.uppercase(), color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp)
}

@Composable
fun BigNumber(text: String, unit: String? = null, size: TextUnit = 40.sp, color: Color = P.text) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(text, color = color, style = TextStyle(fontSize = size, fontWeight = FontWeight.Medium, letterSpacing = (-1).sp))
        if (unit != null) Text(unit, color = P.secondary, fontSize = size * 0.4f, modifier = Modifier.padding(bottom = 6.dp, start = 2.dp))
    }
}

@Composable
fun Secondary(text: String, modifier: Modifier = Modifier, size: TextUnit = 14.sp) {
    Text(text, color = P.secondary, fontSize = size, lineHeight = size * 1.35f, modifier = modifier)
}

@Composable
fun ScoreRing(progress: Double, color: Color, modifier: Modifier = Modifier, stroke: Dp = 10.dp, marker: Double? = null, content: @Composable BoxScope.() -> Unit = {}) {
    val shown by animateFloatAsState(progress.toFloat().coerceIn(0f, 1f), spring(dampingRatio = 0.85f, stiffness = 60f), label = "ring")
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(stroke / 2)) {
            val w = stroke.toPx()
            drawArc(P.track, 0f, 360f, false, style = Stroke(w))
            drawArc(
                Brush.sweepGradient(listOf(color.copy(alpha = 0.55f), color, color.copy(alpha = 0.55f))),
                -90f, 360f * maxOf(shown, 0.002f), false, style = Stroke(w, cap = StrokeCap.Round),
            )
            if (marker != null) {
                val a = (marker * 2 * PI - PI / 2).toFloat()
                val r = size.minDimension / 2
                val c = center
                drawLine(Color.White, Offset(c.x + (r - w) * cos(a), c.y + (r - w) * sin(a)), Offset(c.x + (r + w) * cos(a), c.y + (r + w) * sin(a)), 2.5.dp.toPx(), StrokeCap.Round)
            }
        }
        content()
    }
}

/**
 * The recovery orb. Pulsr's Metal shader is a living volume; this Canvas version keeps the idea:
 * layered glow and light ribbons that beat at a resting heart rhythm in the recovery colour.
 */
@Composable
fun RecoveryOrb(color: Color, modifier: Modifier = Modifier, bpm: Double = 60.0) {
    val t = rememberInfiniteTransition(label = "orb")
    val beat by t.animateFloat(0f, 1f, infiniteRepeatable(tween((60000 / bpm).toInt().coerceIn(600, 1500), easing = LinearEasing)), label = "beat")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(24000, easing = LinearEasing)), label = "spin")
    Canvas(modifier) {
        // lub-dub: two quick peaks per cycle
        val pulse = (kotlin.math.exp(-((beat - 0.08f) * 18f).let { it * it }) + 0.6f * kotlin.math.exp(-((beat - 0.28f) * 18f).let { it * it })).toFloat()
        val r = size.minDimension / 2 * (0.78f + 0.04f * pulse)
        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.35f + 0.15f * pulse), Color.Transparent), center, size.minDimension / 2), size.minDimension / 2)
        drawCircle(
            Brush.radialGradient(listOf(Color.White.copy(alpha = 0.85f), color, color.copy(alpha = 0.25f)), center.copy(x = center.x - r * 0.25f, y = center.y - r * 0.3f), r * 1.3f),
            r,
        )
        for (i in 0 until 5) {
            val a = Math.toRadians((spin + i * 72).toDouble())
            val rx = r * (0.55f + 0.08f * i)
            rotateRibbon(this, center, rx, r * 0.22f, a.toFloat(), Color.White.copy(alpha = 0.10f + 0.06f * pulse))
        }
        drawCircle(Color.White.copy(alpha = 0.18f), r, style = Stroke(1.dp.toPx()))
    }
}

private fun rotateRibbon(scope: androidx.compose.ui.graphics.drawscope.DrawScope, c: Offset, rx: Float, ry: Float, angle: Float, color: Color) {
    val path = Path()
    val steps = 48
    for (s in 0..steps) {
        val th = (s.toFloat() / steps) * 2 * PI.toFloat()
        val x = rx * cos(th); val y = ry * sin(th)
        val px = c.x + x * cos(angle) - y * sin(angle)
        val py = c.y + x * sin(angle) + y * cos(angle)
        if (s == 0) path.moveTo(px, py) else path.lineTo(px, py)
    }
    scope.drawPath(path, color, style = Stroke(1.4f))
}

@Composable
fun Chip(text: String, color: Color) {
    Text(
        text, color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.18f)).padding(horizontal = 8.dp, vertical = 4.dp),
    )
}
