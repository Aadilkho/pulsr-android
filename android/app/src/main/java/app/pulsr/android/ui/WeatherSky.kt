package app.pulsr.android.ui

import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.draw.blur
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import app.pulsr.android.data.Sky
import app.pulsr.android.data.Weather
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/*
 * The animated sky behind Home, in the spirit of Bevel's weather backgrounds. Everything is drawn
 * in one Canvas from a single clock, so only the draw phase runs per frame (no recomposition).
 *
 * Layers, back to front: sky tint → stars / sun rays / moon → back clouds → fog → front clouds
 * → snow or rain → lightning → drops on the glass.
 */

/** Seconds since this layer appeared, ticking every frame. Only the draw phase reads it. */
@Composable
private fun frameSeconds(): State<Float> = produceState(0f) {
    val start = withInfiniteAnimationFrameMillis { it }
    while (true) withInfiniteAnimationFrameMillis { value = (it - start) / 1000f }
}

/** Deterministic pseudo-random in [0, 1) for (i, salt), so every frame agrees on the same "random" choices. */
private fun hash(i: Int, salt: Int): Float {
    val v = sin(i * 12.9898f + salt * 78.233f) * 43758.547f
    return v - floor(v)
}

private fun Float.wrap(): Float = this - floor(this)

private class Particles(n: Int, seed: Long) {
    val x = FloatArray(n); val y = FloatArray(n); val s = FloatArray(n); val p = FloatArray(n)
    init { val r = java.util.Random(seed); for (i in 0 until n) { x[i] = r.nextFloat(); y[i] = r.nextFloat(); s[i] = r.nextFloat(); p[i] = r.nextFloat() * 6.283f } }
    val size get() = x.size
}

/** Sky colour washed over the top of the screen, and how strongly. */
private fun tint(w: Weather, light: Boolean): Pair<Color, Float> {
    val night = !w.isDay
    val (c, a) = when (w.sky) {
        Sky.CLEAR -> if (night) Color(0xFF1C2C78) to 0.55f else if (light) Color(0xFF7DB8FF) to 0.55f else Color(0xFF2F6BD6) to 0.42f
        Sky.PARTLY -> if (night) Color(0xFF1E2A5E) to 0.5f else if (light) Color(0xFF9CC4F0) to 0.55f else Color(0xFF3F6FB8) to 0.38f
        Sky.CLOUDY -> if (light) Color(0xFFAFB9C9) to 0.6f else Color(0xFF5C6880) to 0.42f
        Sky.FOG -> if (light) Color(0xFFC9CFD9) to 0.7f else Color(0xFF7A8396) to 0.38f
        Sky.RAIN -> if (light) Color(0xFF7F8FAD) to 0.6f else Color(0xFF283A60) to 0.6f
        Sky.STORM -> if (light) Color(0xFF5E5F82) to 0.62f else Color(0xFF241D45) to 0.7f
        Sky.SNOW -> if (light) Color(0xFFD5E4F7) to 0.7f else Color(0xFF8FAAD6) to 0.3f
    }
    // Overcast nights go darker rather than grey.
    return (if (night && w.sky !in setOf(Sky.CLEAR, Sky.PARTLY)) lerp(c, Color(0xFF0A0F2A), 0.45f) else c) to a
}

/** Should the static starfield behind the sky show? Only on a clear or partly cloudy night. */
fun starsVisible(w: Weather?): Boolean = w == null || (!w.isDay && (w.sky == Sky.CLEAR || w.sky == Sky.PARTLY))

@Composable
fun WeatherLayer(w: Weather, modifier: Modifier = Modifier) {
    val time = frameSeconds()
    val light = P.isLight
    val farRain = remember { Particles(150, 11) }
    val nearRain = remember { Particles(60, 12) }
    val snow = remember { Particles(130, 5) }
    val stars = remember { Particles(70, 9) }
    val glass = remember { Particles(9, 21) }
    val (tintColor, tintAlpha) = tint(w, light)

    val sky = w.sky
    val storm = sky == Sky.STORM
    val heavy = sky == Sky.RAIN || storm
    Box(modifier.fillMaxSize()) {
    Canvas(Modifier.fillMaxSize()) {
        val t = time.value
        val W = size.width; val H = size.height

        // 1. Sky tint, fading out by two thirds down.
        drawRect(Brush.verticalGradient(0f to tintColor.copy(alpha = tintAlpha), 0.35f to tintColor.copy(alpha = tintAlpha * 0.55f), 0.7f to Color.Transparent))

        // 2. Sun, moon and stars.
        val sunC = Offset(W * 0.80f, H * 0.075f)
        if ((sky == Sky.CLEAR || sky == Sky.PARTLY) && w.isDay) drawSun(sunC, t, light, if (sky == Sky.CLEAR) 1f else 0.7f)
        else if (sky == Sky.CLOUDY && w.isDay) {
            val r = W * 0.5f
            drawCircle(Brush.radialGradient(listOf(Color(0xFFFFE7B0).copy(alpha = if (light) 0.35f else 0.12f), Color.Transparent), sunC, r), r, sunC)
        }
        if (!w.isDay && (sky == Sky.CLEAR || sky == Sky.PARTLY)) {
            for (i in 0 until stars.size) {
                val tw = 0.5f + 0.5f * sin(t * (0.8f + stars.s[i] * 2.2f) + stars.p[i])
                drawCircle(Color.White.copy(alpha = 0.15f + 0.6f * tw * tw), (0.7f + stars.s[i] * 1.3f).dp.toPx(), Offset(stars.x[i] * W, stars.y[i] * H * 0.55f))
            }
            drawShootingStar(t, W, H)
            // Left of the status icons, where the header buttons can't hide it.
            drawMoon(Offset(W * 0.6f, H * 0.04f), t, W)
        }
    }

    // Clouds and fog on a blurred layer, so the puffs of each cloud melt into one soft shape.
    Canvas(Modifier.fillMaxSize().blur(14.dp)) {
        val t = time.value
        val W = size.width; val H = size.height
        val (flash, _, _) = lightning(t, storm)

        // 3. Clouds, back layer (slow, big, faint).
        val back = when (sky) { Sky.CLEAR -> 0; Sky.PARTLY -> 2; Sky.FOG -> 3; Sky.SNOW -> 4; else -> 4 }
        val front = when (sky) { Sky.CLEAR -> 0; Sky.PARTLY -> 1; Sky.FOG -> 1; Sky.CLOUDY -> 3; Sky.SNOW -> 2; else -> 3 }
        val cloudBase = when {
            storm -> if (light) Color(0xFF59607A) else Color(0xFF8C86B0)
            heavy -> if (light) Color(0xFF6E7A95) else Color(0xFFA4B2D0)
            else -> Color.White
        }
        val night = !w.isDay
        val backA = (if (light) 0.45f else if (heavy) 0.16f else 0.11f) * (if (night && !light) 0.7f else 1f)
        val frontA = (if (light) 0.7f else if (heavy) 0.26f else 0.18f) * (if (night && !light) 0.7f else 1f)
        val glow = 1f + flash * 2.2f
        for (i in 0 until back) {
            val x = ((hash(i, 3) + t * 0.0045f * (0.7f + hash(i, 4) * 0.6f)).wrap() * 1.6f - 0.3f) * W
            val y = H * (0.02f + 0.11f * i / maxOf(1, back - 1) * 1.4f) + 6.dp.toPx() * sin(t * 0.15f + i)
            drawCloud(Offset(x, y), W * (0.42f + 0.12f * hash(i, 5)), cloudBase, (backA * glow).coerceAtMost(0.9f), light)
        }
        // 4. Fog: soft bands drifting sideways.
        if (sky == Sky.FOG) {
            val fog = if (light) Color.White else Color(0xFFC8D0E0)
            for (i in 0 until 5) {
                val y = H * (0.06f + 0.1f * i)
                val x = ((hash(i, 6) + t * (0.012f + 0.008f * i) * (if (i % 2 == 0) 1 else -1)).wrap() * 1.8f - 0.4f) * W
                val rx = W * 0.9f; val ry = H * 0.05f
                drawOval(Brush.radialGradient(listOf(fog.copy(alpha = if (light) 0.55f else 0.13f), Color.Transparent), Offset(x, y), rx), Offset(x - rx, y - ry), Size(rx * 2, ry * 2))
            }
        }
        // 5. Clouds, front layer (faster, denser).
        for (i in 0 until front) {
            val x = ((hash(i, 7) + t * 0.011f * (0.8f + hash(i, 8) * 0.5f)).wrap() * 1.7f - 0.35f) * W
            val y = H * (0.05f + 0.09f * i) + 4.dp.toPx() * sin(t * 0.22f + i * 2)
            drawCloud(Offset(x, y), W * (0.32f + 0.1f * hash(i, 9)), cloudBase, (frontA * glow).coerceAtMost(0.95f), light)
        }
    }

    Canvas(Modifier.fillMaxSize()) {
        val t = time.value
        val W = size.width; val H = size.height
        val (flash, cycle, since) = lightning(t, storm)

        // 6. Snow in three depths: far flakes small and slow, near ones big and soft.
        if (sky == Sky.SNOW) {
            val flake = if (light) Color.White else Color(0xFFF2F6FF)
            val rim = Color(0xFF6F86B8)
            for (i in 0 until snow.size) {
                val depth = if (i < 70) 0 else if (i < 115) 1 else 2
                val speed = floatArrayOf(0.025f, 0.045f, 0.075f)[depth] * (0.8f + snow.s[i] * 0.4f)
                val y = (snow.y[i] + t * speed).wrap() * H * 0.85f
                val x = snow.x[i] * W + (10f + depth * 8f).dp.toPx() * sin(t * (0.4f + snow.s[i] * 0.5f) + snow.p[i])
                val r = floatArrayOf(1.8f, 2.8f, 4.6f)[depth].dp.toPx() * (0.8f + snow.s[i] * 0.4f)
                val a = floatArrayOf(0.55f, 0.75f, 0.65f)[depth] * (1 - 0.7f * y / (H * 0.85f)) * (if (light) 1f else 0.9f)
                val c = Offset(x, y)
                // On the light theme a soft blue rim behind each flake keeps it visible against the pale sky.
                if (light) drawCircle(Brush.radialGradient(listOf(rim.copy(alpha = a * 0.8f), rim.copy(alpha = 0f)), c, r * 2f), r * 2f, c)
                if (depth == 2) drawCircle(Brush.radialGradient(listOf(flake.copy(alpha = a), flake.copy(alpha = 0f)), c, r), r, c)
                else drawCircle(flake.copy(alpha = if (light) minOf(1f, a * 1.6f) else a), r, c)
            }
        }

        // 7. Rain: a far layer of short thin streaks and a near layer of long fast ones, slanted by wind.
        if (heavy) {
            val rain = if (light) Color(0xFF3F5280) else Color(0xFFC6D4FF)
            val wind = if (storm) 0.28f else 0.14f
            val fall = H * 0.8f
            fun layer(p: Particles, n: Int, speed: Float, len: Float, width: Float, alpha: Float) {
                for (i in 0 until n) {
                    val y = (p.y[i] + t * speed * (0.85f + p.s[i] * 0.3f)).wrap() * fall
                    val x = (p.x[i] * W * 1.2f + y * wind).let { it - floor(it / W) * W }
                    val a = alpha * (1 - (y / fall)) * (0.6f + 0.4f * p.s[i])
                    drawLine(rain.copy(alpha = a), Offset(x, y), Offset(x - len * wind, y - len), width, StrokeCap.Round)
                }
            }
            layer(farRain, if (storm) farRain.size else 110, 0.9f, 11.dp.toPx(), 1.dp.toPx(), if (light) 0.32f else 0.22f)
            layer(nearRain, if (storm) nearRain.size else 40, 1.7f, 28.dp.toPx(), 1.6.dp.toPx(), if (light) 0.42f else 0.32f)
        }

        // 8. Lightning: a bolt from the clouds and a flash over everything.
        if (flash > 0f) {
            drawRect(Color.White.copy(alpha = flash * if (light) 0.28f else 0.16f))
            if (since < 0.45f) drawBolt(cycle, W, H, flash)
        }

        // 9. Drops sliding down the glass when it rains.
        if (heavy) drawGlassDrops(glass, t, W, H, light)
    }
    }
}

/** Lightning: one strike per 7 s cycle at a random moment, with a double flicker. Returns (flash 0–1, cycle, seconds since strike). */
private fun lightning(t: Float, storm: Boolean): Triple<Float, Int, Float> {
    val cycleLen = 7f
    val cycle = floor(t / cycleLen).toInt()
    val since = t - cycle * cycleLen - (0.5f + hash(cycle, 1) * 4f)
    val flash = if (!storm || since < 0f) 0f else when {
        since < 0.08f -> 1f
        since < 0.14f -> 0.2f
        since < 0.24f -> 0.75f
        since < 0.7f -> 0.75f * (1 - (since - 0.24f) / 0.46f)
        else -> 0f
    }
    return Triple(flash, cycle, since)
}

private fun DrawScope.drawSun(c: Offset, t: Float, light: Boolean, strength: Float) {
    val sun = if (light) Color(0xFFFFC23D) else Color(0xFFFFD27A)
    val pulse = 1f + 0.05f * sin(t * 0.7f)
    val r = size.width * 0.62f * pulse
    drawCircle(Brush.radialGradient(listOf(sun.copy(alpha = 0.5f * strength), sun.copy(alpha = 0.12f * strength), Color.Transparent), c, r), r, c)
    // Slowly turning rays that breathe in and out of phase with each other.
    rotate(t * 3.5f, c) {
        val n = 14
        for (i in 0 until n) {
            val ang = (i * 2 * PI / n).toFloat()
            val len = size.width * (0.42f + 0.14f * sin(t * 0.9f + i * 1.7f))
            val half = 0.045f
            val tip = Offset(c.x + cos(ang) * len, c.y + sin(ang) * len)
            val p = Path().apply {
                moveTo(c.x, c.y)
                lineTo(c.x + cos(ang - half) * len, c.y + sin(ang - half) * len)
                lineTo(c.x + cos(ang + half) * len, c.y + sin(ang + half) * len)
                close()
            }
            drawPath(p, Brush.linearGradient(listOf(sun.copy(alpha = (if (light) 0.32f else 0.16f) * strength), Color.Transparent), c, tip))
        }
    }
    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.9f), sun.copy(alpha = 0.85f), sun.copy(alpha = 0f)), c, size.width * 0.085f), size.width * 0.085f, c)
    // Lens flare along the line from the sun toward the screen centre.
    val dir = Offset(size.width * 0.5f - c.x, size.height * 0.35f - c.y)
    listOf(0.35f to 0.022f, 0.6f to 0.04f, 0.85f to 0.014f).forEachIndexed { k, (f, rr) ->
        val wob = 1f + 0.08f * sin(t * 0.5f + k)
        val o = c + dir * (f * wob)
        drawCircle(sun.copy(alpha = 0.10f * strength), size.width * rr, o)
    }
}

private fun DrawScope.drawMoon(c: Offset, t: Float, W: Float) {
    val moon = Color(0xFFE4EBFF)
    val r = W * (0.4f + 0.02f * sin(t * 0.5f))
    drawCircle(Brush.radialGradient(listOf(moon.copy(alpha = 0.22f), Color.Transparent), c, r), r, c)
    val d = W * 0.045f
    drawCircle(moon.copy(alpha = 0.92f), d, c)
    // A few soft craters.
    drawCircle(Color(0xFFB9C3E0).copy(alpha = 0.45f), d * 0.22f, c + Offset(-d * 0.3f, -d * 0.2f))
    drawCircle(Color(0xFFB9C3E0).copy(alpha = 0.35f), d * 0.15f, c + Offset(d * 0.35f, d * 0.25f))
    drawCircle(Color(0xFFB9C3E0).copy(alpha = 0.3f), d * 0.1f, c + Offset(-d * 0.1f, d * 0.45f))
}

/** A meteor every 11 s, taking 0.9 s to cross. */
private fun DrawScope.drawShootingStar(t: Float, W: Float, H: Float) {
    val period = 11f
    val k = floor(t / period).toInt()
    val ph = (t - k * period) / 0.9f
    if (ph > 1f) return
    val start = Offset(W * (0.15f + 0.5f * hash(k, 2)), H * (0.04f + 0.15f * hash(k, 3)))
    val dir = Offset(W * 0.35f, H * 0.12f)
    val head = start + dir * ph
    val tail = start + dir * maxOf(0f, ph - 0.35f)
    val a = sin(ph * PI.toFloat())
    drawLine(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.85f * a)), tail, head), tail, head, 1.6.dp.toPx(), StrokeCap.Round)
}

/** One cloud: solid puffs composited at [alpha] in their own layer (so overlaps don't darken), a shaded base and a lit top. The blur on the layer softens it. */
private fun DrawScope.drawCloud(c: Offset, w: Float, color: Color, alpha: Float, light: Boolean) {
    val puffs = listOf(
        Triple(-0.32f, 0.06f, 0.24f), Triple(-0.1f, -0.06f, 0.3f), Triple(0.16f, -0.1f, 0.28f),
        Triple(0.36f, 0.04f, 0.22f), Triple(0.02f, 0.08f, 0.26f), Triple(-0.5f, 0.12f, 0.15f), Triple(0.54f, 0.12f, 0.14f),
    )
    val bounds = androidx.compose.ui.geometry.Rect(c.x - w, c.y - w * 0.6f, c.x + w, c.y + w * 0.6f)
    drawIntoCanvas { cv ->
        cv.saveLayer(bounds, Paint().apply { this.alpha = alpha.coerceIn(0f, 1f) })
        val shade = lerp(color, Color.Black, if (light) 0.12f else 0.25f)
        val lit = if (light) Color.White else lerp(color, Color.White, 0.35f)
        for ((ox, oy, r) in puffs) drawCircle(shade, r * w, Offset(c.x + ox * w, c.y + oy * w))
        for ((ox, oy, r) in puffs) drawCircle(color, r * w * 0.92f, Offset(c.x + ox * w, c.y + oy * w - r * w * 0.12f))
        for ((ox, oy, r) in puffs) drawCircle(lit, r * w * 0.6f, Offset(c.x + ox * w - r * w * 0.1f, c.y + oy * w - r * w * 0.35f))
        cv.restore()
    }
}

/** A jagged bolt from the clouds with one branch, different each strike. */
private fun DrawScope.drawBolt(cycle: Int, W: Float, H: Float, flash: Float) {
    var x = W * (0.2f + 0.6f * hash(cycle, 10))
    var y = H * 0.1f
    val path = Path().apply { moveTo(x, y) }
    val branch = Path()
    val steps = 9
    for (i in 1..steps) {
        x += (hash(cycle * 31 + i, 11) - 0.5f) * W * 0.09f
        y += H * 0.038f
        path.lineTo(x, y)
        if (i == 3) branch.moveTo(x, y)
        if (i in 4..6) branch.lineTo(x + W * 0.05f * (i - 3) * (if (hash(cycle, 12) > 0.5f) 1 else -1), y + H * 0.012f)
    }
    val a = flash.coerceIn(0f, 1f)
    drawPath(path, Color(0xFFB9C6FF).copy(alpha = 0.35f * a), style = Stroke(7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, Color.White.copy(alpha = 0.95f * a), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(branch, Color.White.copy(alpha = 0.6f * a), style = Stroke(1.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Drops that bead on the glass, sit a moment, then run down and fade. Each drop has its own 9 s life. */
private fun DrawScope.drawGlassDrops(p: Particles, t: Float, W: Float, H: Float, light: Boolean) {
    val life = 9f
    for (i in 0 until p.size) {
        val local = t + p.p[i] * 1.43f
        val gen = floor(local / life).toInt()
        val ph = (local - gen * life) / life
        val x = W * (0.06f + 0.88f * hash(gen * 13 + i, 14))
        val y0 = H * (0.05f + 0.5f * hash(gen * 17 + i, 15))
        val r = (2.5f + 3.5f * hash(gen + i * 7, 16)).dp.toPx()
        val slide = if (ph < 0.45f) 0f else ((ph - 0.45f) / 0.55f).let { it * it } * H * 0.25f
        val a = when { ph < 0.08f -> ph / 0.08f; ph > 0.85f -> (1 - ph) / 0.15f; else -> 1f }
        val c = Offset(x, y0 + slide)
        val edge = if (light) Color(0xFF3F5280) else Color.White
        if (slide > 0f) drawLine(edge.copy(alpha = 0.10f * a), Offset(x, y0), c, r * 0.5f, StrokeCap.Round)
        drawCircle(edge.copy(alpha = 0.07f * a), r, c)
        drawCircle(edge.copy(alpha = 0.28f * a), r, c, style = Stroke(0.8.dp.toPx()))
        drawCircle(Color.White.copy(alpha = 0.6f * a), r * 0.28f, c + Offset(-r * 0.35f, -r * 0.35f))
    }
}
